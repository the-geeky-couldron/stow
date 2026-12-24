package dev.stow.backup.engine

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import dev.stow.backup.R
import dev.stow.backup.data.db.BackupIssueEntity
import dev.stow.backup.data.db.BackupRunEntity
import dev.stow.backup.data.db.RestoredFileEntity
import dev.stow.backup.data.db.StowDatabase
import dev.stow.backup.data.model.ActiveTransferState
import dev.stow.backup.data.model.BackupCategory
import dev.stow.backup.data.model.BackupDestination
import dev.stow.backup.data.model.BackupManifest
import dev.stow.backup.data.model.BackupMode
import dev.stow.backup.data.model.BackupPhase
import dev.stow.backup.data.model.DeleteRestoredResult
import dev.stow.backup.data.model.DestinationType
import dev.stow.backup.data.model.IntegrityAuditResult
import dev.stow.backup.data.model.ManifestEntry
import dev.stow.backup.data.model.ManifestIssue
import dev.stow.backup.data.model.RestoreConflictStrategy
import dev.stow.backup.data.model.RestoredFilesSummary
import dev.stow.backup.data.model.RunDirection
import dev.stow.backup.data.model.RunStatus
import dev.stow.backup.data.model.SnapshotSummary
import dev.stow.backup.data.model.StorageFormat
import dev.stow.backup.util.Formatters
import dev.stow.backup.util.tr
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

data class RestoreOutcome(
    val run: BackupRunEntity,
    val restoredApkFiles: List<File>,
    val contactsImported: Int,
    val callLogsImported: Int,
    val calendarEventsImported: Int
)

class RestoreEngine(
    private val context: Context,
    private val database: StowDatabase,
    private val exporter: StructuredDataExporter
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    private val _restoreState = MutableStateFlow(ActiveTransferState())
    val restoreState: StateFlow<ActiveTransferState> = _restoreState.asStateFlow()

    private val cancelRequested = AtomicBoolean(false)

    fun requestCancel() {
        cancelRequested.set(true)
    }

    suspend fun listSnapshots(destination: BackupDestination): Result<List<SnapshotSummary>> = withContext(Dispatchers.IO) {
        runCatching {
            BackupSinkFactory.open(context, destination).use { sink ->
                val manifestPaths = sink.listAllManifestPaths()
                val snapshots = mutableListOf<SnapshotSummary>()
                for (path in manifestPaths) {
                    val stream = sink.readFile(path) ?: continue
                    val raw = stream.use { it.readBytes().toString(Charsets.UTF_8) }
                    val manifest = runCatching { json.decodeFromString<BackupManifest>(raw) }.getOrNull() ?: continue
                    val basePath = path.removeSuffix("/manifest.json").removeSuffix("manifest.json")
                    snapshots += SnapshotSummary(
                        snapshotId = manifest.snapshotId,
                        deviceModel = manifest.deviceModel,
                        createdAtEpochMs = manifest.createdAtEpochMs,
                        encrypted = manifest.encrypted,
                        totalFiles = manifest.totalFiles,
                        totalBytes = manifest.totalBytes,
                        archivedBytes = manifest.archivedBytes,
                        archiveFileName = manifest.archiveFileName,
                        categories = manifest.categories.mapNotNull { BackupCategory.fromId(it) },
                        rootDigestSha256 = manifest.rootDigestSha256,
                        verifiedSha256 = manifest.verifiedSha256,
                        destinationId = destination.id,
                        destinationName = destination.name,
                        snapshotPath = basePath,
                        manifest = manifest
                    )
                }
                snapshots.sortedByDescending { it.createdAtEpochMs }
            }
        }
    }

    /** Checks that no other backup needs [snapshot], then deletes it from the drive or computer. */
    suspend fun deleteSnapshot(
        destination: BackupDestination,
        snapshot: SnapshotSummary
    ): Result<SnapshotCleanup.Check> = withContext(Dispatchers.IO) {
        runCatching {
            if (_restoreState.value.isActive || !SnapshotCleanup.destinationLock.tryLock()) {
                throw IOException(tr(R.string.err_busy))
            }
            try {
                BackupSinkFactory.open(context, destination).use { sink ->
                    val cleanup = SnapshotCleanup(sink)
                    val check = cleanup.check(snapshot.snapshotPath)
                    if (check == SnapshotCleanup.Check.Safe) {
                        // First, so that even an interrupted deletion makes the next backup copy these again.
                        database.indexedFileDao()
                            .clearForSnapshot(destination.id, snapshot.snapshotPath.substringAfterLast('/'))
                        cleanup.delete(snapshot.snapshotPath)
                    }
                    check
                }
            } finally {
                SnapshotCleanup.destinationLock.unlock()
            }
        }
    }

    suspend fun verifySnapshotIntegrity(
        destination: BackupDestination,
        snapshot: SnapshotSummary,
        passphrase: CharArray? = null
    ): Result<IntegrityAuditResult> = withContext(Dispatchers.IO) {
        runCatching {
            val manifest = snapshot.manifest ?: throw IllegalStateException(tr(R.string.err_manifest))
            var checked = 0
            var verified = 0
            var missing = 0
            var corrupted = 0
            val issues = mutableListOf<ManifestIssue>()

            BackupSinkFactory.open(context, destination).use { sink ->
                val archiveName = snapshot.archiveFileName
                if (!archiveName.isNullOrBlank()) {
                    // Streaming single-pass verification of compressed/encrypted archive (0 phone disk writes)
                    val archiveRel = if (snapshot.snapshotPath.isBlank()) archiveName else "${snapshot.snapshotPath}/$archiveName"
                    val expectedMap = manifest.entries.associateBy { it.relativePath }
                    val seen = mutableSetOf<String>()
                    val rawStream = sink.readFile(archiveRel)
                        ?: throw IllegalStateException(tr(R.string.err_archive_missing, archiveName))

                    rawStream.use { rawIn ->
                        val decoded = if (snapshot.encrypted) {
                            val pass = passphrase ?: throw IllegalArgumentException(tr(R.string.err_need_passphrase))
                            CryptoEngine.wrapDecryptingInputStream(rawIn, pass)
                        } else rawIn

                        ZipInputStream(decoded.buffered(64 * 1024)).use { zis ->
                            var entry = zis.nextEntry
                            while (entry != null) {
                                if (!entry.isDirectory) {
                                    val expected = expectedMap[entry.name]
                                    if (expected != null) {
                                        checked++
                                        seen += entry.name
                                        val actualSha = CryptoEngine.sha256(zis)
                                        if (actualSha.equals(expected.sha256, ignoreCase = true)) {
                                            verified++
                                        } else {
                                            corrupted++
                                            issues += ManifestIssue(expected.categoryId, expected.relativePath, "SHA-256 mismatch")
                                        }
                                    }
                                }
                                zis.closeEntry()
                                entry = zis.nextEntry
                            }
                        }
                    }
                    for (entry in manifest.entries) {
                        if (entry.relativePath !in seen) {
                            checked++
                            missing++
                            issues += ManifestIssue(entry.categoryId, entry.relativePath, tr(R.string.err_not_in_backup))
                        }
                    }
                } else {
                    for (entry in manifest.entries) {
                        checked++
                        val stream = openEntryStream(sink, snapshot, entry)
                        if (stream == null) {
                            missing++
                            issues += ManifestIssue(entry.categoryId, entry.relativePath, tr(R.string.err_not_in_backup))
                            continue
                        }
                        runCatching {
                            val sha = stream.use { input ->
                                if (entry.encrypted) {
                                    val pass = passphrase ?: throw IllegalArgumentException(tr(R.string.err_need_passphrase))
                                    CryptoEngine.decryptStreamAndHash(input, NullSinkStream, pass).second
                                } else {
                                    CryptoEngine.sha256(input)
                                }
                            }
                            if (sha.equals(entry.sha256, ignoreCase = true)) {
                                verified++
                            } else {
                                corrupted++
                                issues += ManifestIssue(entry.categoryId, entry.relativePath, "SHA-256 mismatch")
                            }
                        }.onFailure { err ->
                            corrupted++
                            issues += ManifestIssue(entry.categoryId, entry.relativePath, err.message ?: tr(R.string.err_file_failed))
                        }
                    }
                }
            }

            IntegrityAuditResult(
                snapshotId = snapshot.snapshotId,
                checkedFiles = checked,
                verifiedFiles = verified,
                missingFiles = missing,
                corruptedFiles = corrupted,
                issues = issues
            )
        }
    }

    suspend fun restoreSnapshot(
        destination: BackupDestination,
        snapshot: SnapshotSummary,
        selectedCategories: Set<BackupCategory>,
        conflictStrategy: RestoreConflictStrategy,
        passphrase: CharArray? = null,
        /** Manifest paths to restore; null restores everything in [selectedCategories]. */
        selectedPaths: Set<String>? = null
    ): RestoreOutcome = withContext(Dispatchers.IO) {
        val archiveName = snapshot.archiveFileName
        if (!archiveName.isNullOrBlank()) {
            // Stream compressed/encrypted archive straight from USB/SD/SMB/SFTP to restored targets (0 temp archive on phone)
            val archiveRel = if (snapshot.snapshotPath.isBlank()) archiveName else "${snapshot.snapshotPath}/$archiveName"
            val manifest = snapshot.manifest
            val expectedHashes = manifest?.entries?.associate { it.relativePath to it.sha256 }.orEmpty()
            val expectedBytes = snapshot.archivedBytes.takeIf { it > 0L } ?: snapshot.totalBytes
            return@withContext BackupSinkFactory.open(context, destination).use { sink ->
                val rawIn = sink.readFile(archiveRel)
                    ?: throw IllegalStateException(tr(R.string.err_archive_missing, archiveName))
                rawIn.use { stream ->
                    restoreFromArchiveStreamInternal(
                        rawStream = stream,
                        destinationId = destination.id,
                        destinationName = destination.name,
                        destinationType = destination.type,
                        snapshotId = snapshot.snapshotId,
                        selectedCategories = selectedCategories,
                        expectedShaByPath = expectedHashes,
                        expectedTotalBytes = expectedBytes,
                        conflictStrategy = conflictStrategy,
                        encrypted = snapshot.encrypted,
                        passphrase = passphrase,
                        selectedPaths = selectedPaths
                    )
                }
            }
        }

        cancelRequested.set(false)
        val manifest = snapshot.manifest ?: throw IllegalStateException(tr(R.string.err_manifest))
        val jobId = UUID.randomUUID().toString()
        val startedAt = System.currentTimeMillis()
        val selectedIds = selectedCategories.map { it.id }.toSet()
        val entries = manifest.entries.filter {
            it.categoryId in selectedIds && (selectedPaths == null || it.relativePath in selectedPaths)
        }
        val totalFiles = entries.size
        val totalBytes = entries.sumOf { it.sizeBytes }

        var processedFiles = 0
        var copiedFiles = 0
        var skippedFiles = 0
        var processedBytes = 0L
        var contactsImported = 0
        var callLogsImported = 0
        var calendarImported = 0
        val issues = mutableListOf<ManifestIssue>()
        val restoredPathsToScan = mutableListOf<String>()
        val restoredApks = mutableListOf<File>()
        val trackedRestoredFiles = mutableListOf<RestoredFileEntity>()
        val skipDupStructured = conflictStrategy == RestoreConflictStrategy.SKIP_EXISTING

        fun trackRestoredFile(file: File, categoryId: String) {
            val row = RestoredFileEntity(
                runId = jobId,
                snapshotId = snapshot.snapshotId,
                categoryId = categoryId,
                absolutePath = file.absolutePath,
                sizeBytes = file.length()
            )
            trackedRestoredFiles += row
        }

        val storageRoot = Environment.getExternalStorageDirectory()

        /** Keeps data that Android wouldn't take in as a file, so nothing is lost, and reports it. */
        fun saveCopy(data: File, savedAs: String, categoryId: String, path: String, @StringRes problem: Int) {
            val copy = File(storageRoot, "Documents/StowRestored/${snapshot.snapshotId}/$savedAs")
            copy.parentFile?.mkdirs()
            data.copyTo(copy, overwrite = true)
            restoredPathsToScan += copy.absolutePath
            trackRestoredFile(copy, categoryId)
            issues += ManifestIssue(categoryId, path, tr(problem))
        }

        _restoreState.value = ActiveTransferState(
            jobId = jobId,
            direction = RunDirection.RESTORE,
            destinationName = destination.name,
            phase = BackupPhase.TRANSFERRING,
            currentItemLabel = tr(R.string.run_preparing, snapshot.snapshotId),
            totalFiles = totalFiles,
            totalBytes = totalBytes,
            startedAtMs = startedAt
        )

        val tempDir = File(context.cacheDir, "stow_restore_$jobId").apply { mkdirs() }

        try {
            BackupSinkFactory.open(context, destination).use { sink ->
                for (entry in entries) {
                    if (cancelRequested.get() || !isActive) {
                        throw CancellationException(tr(R.string.err_cancelled))
                    }
                    val cat = BackupCategory.fromId(entry.categoryId)
                    val cleanRel = entry.relativePath.removeSuffix(".stowenc")

                    val elapsedSec = ((System.currentTimeMillis() - startedAt).coerceAtLeast(250L)) / 1000.0
                    val speed = if (processedBytes > 0L) (processedBytes / elapsedSec).toLong() else 0L
                    val eta = if (speed > 0L && totalBytes > 0L) ((totalBytes - processedBytes).coerceAtLeast(0L) / speed) else null

                    _restoreState.value = _restoreState.value.copy(
                        currentCategory = cat,
                        currentItemLabel = cleanRel.substringAfterLast('/'),
                        processedFiles = processedFiles,
                        processedBytes = processedBytes,
                        speedBytesPerSec = speed,
                        etaSeconds = eta,
                        failedFiles = issues.size
                    )

                    val input = openEntryStream(sink, snapshot, entry)
                    if (input == null) {
                        issues += ManifestIssue(entry.categoryId, entry.relativePath, tr(R.string.err_not_in_backup))
                        processedFiles++
                        continue
                    }

                    runCatching {
                        when (cat) {
                            BackupCategory.CONTACTS -> {
                                val vcf = File(tempDir, "restore_contacts.vcf")
                                writeAndVerifyEntry(input, vcf, entry.encrypted, entry.sha256, entry.lastModifiedMs, passphrase)
                                val problem = if (hasPerm(Manifest.permission.WRITE_CONTACTS)) {
                                    val result = exporter.importContactsVcf(vcf, skipDuplicates = skipDupStructured)
                                    contactsImported += result.imported
                                    if (result.failed > 0) R.string.err_import_partial else null
                                } else {
                                    R.string.err_saved_copy
                                }
                                if (problem == null) copiedFiles++ else saveCopy(vcf, "Contacts/contacts.vcf", cat.id, cleanRel, problem)
                            }
                            BackupCategory.CALENDAR -> {
                                val ics = File(tempDir, "restore_calendar.ics")
                                writeAndVerifyEntry(input, ics, entry.encrypted, entry.sha256, entry.lastModifiedMs, passphrase)
                                val problem = if (hasPerm(Manifest.permission.WRITE_CALENDAR)) {
                                    val result = exporter.importCalendarIcs(ics, skipDuplicates = skipDupStructured)
                                    calendarImported += result.imported
                                    if (result.failed > 0) R.string.err_import_partial else null
                                } else {
                                    R.string.err_saved_copy
                                }
                                if (problem == null) copiedFiles++ else saveCopy(ics, "Calendar/calendar.ics", cat.id, cleanRel, problem)
                            }
                            BackupCategory.CALL_LOGS -> {
                                if (cleanRel.endsWith(".json", ignoreCase = true) && hasPerm(Manifest.permission.WRITE_CALL_LOG)) {
                                    val jsonF = File(tempDir, "restore_call_logs.json")
                                    writeAndVerifyEntry(input, jsonF, entry.encrypted, entry.sha256, entry.lastModifiedMs, passphrase)
                                    val result = exporter.importCallLogsJson(jsonF, skipDuplicates = skipDupStructured)
                                    callLogsImported += result.imported
                                    if (result.failed == 0) copiedFiles++
                                    else saveCopy(jsonF, "CallLogs/call_logs.json", cat.id, cleanRel, R.string.err_import_partial)
                                } else {
                                    val dest = resolveTargetFile(
                                        File(storageRoot, "Documents/StowRestored/${snapshot.snapshotId}/$cleanRel"),
                                        conflictStrategy
                                    )
                                    if (dest == null) skippedFiles++ else {
                                        writeAndVerifyEntry(input, dest, entry.encrypted, entry.sha256, entry.lastModifiedMs, passphrase)
                                        restoredPathsToScan += dest.absolutePath
                                        trackRestoredFile(dest, cat.id)
                                        copiedFiles++
                                    }
                                }
                            }
                            BackupCategory.SMS -> {
                                val dest = resolveTargetFile(
                                    File(storageRoot, "Documents/StowRestored/${snapshot.snapshotId}/$cleanRel"),
                                    conflictStrategy
                                )
                                if (dest == null) skippedFiles++ else {
                                    writeAndVerifyEntry(input, dest, entry.encrypted, entry.sha256, entry.lastModifiedMs, passphrase)
                                    restoredPathsToScan += dest.absolutePath
                                    trackRestoredFile(dest, cat.id)
                                    copiedFiles++
                                }
                            }
                            BackupCategory.APPS -> {
                                val appRel = cleanRel.removePrefix("${BackupCategory.APPS.folderName}/").trimStart('/')
                                val dest = resolveTargetFile(
                                    File(storageRoot, "Download/StowRestoredApks/$appRel"),
                                    conflictStrategy
                                )
                                if (dest == null) skippedFiles++ else {
                                    writeAndVerifyEntry(input, dest, entry.encrypted, entry.sha256, entry.lastModifiedMs, passphrase)
                                    if (dest.extension.equals("apk", ignoreCase = true)) restoredApks += dest
                                    trackRestoredFile(dest, cat.id)
                                    copiedFiles++
                                }
                            }
                            else -> {
                                val targetBase = resolveRestoreFileDestination(storageRoot, cleanRel)
                                val dest = resolveTargetFile(targetBase, conflictStrategy)
                                if (dest == null) skippedFiles++ else {
                                    writeAndVerifyEntry(input, dest, entry.encrypted, entry.sha256, entry.lastModifiedMs, passphrase)
                                    restoredPathsToScan += dest.absolutePath
                                    trackRestoredFile(dest, entry.categoryId)
                                    copiedFiles++
                                }
                            }
                        }
                        processedBytes += entry.sizeBytes
                    }.onFailure { err ->
                        issues += ManifestIssue(entry.categoryId, entry.relativePath, err.message ?: tr(R.string.err_file_failed))
                    }
                    processedFiles++
                }
            }

            if (restoredPathsToScan.isNotEmpty()) {
                MediaScannerConnection.scanFile(context, restoredPathsToScan.toTypedArray(), null, null)
            }

            val finishedAt = System.currentTimeMillis()
            val status = if (issues.isEmpty()) RunStatus.VERIFIED else RunStatus.PARTIAL
            val elapsedSec = ((finishedAt - startedAt).coerceAtLeast(1000L)) / 1000L
            val summaryNote = buildRestoreNote(copiedFiles, skippedFiles, contactsImported, callLogsImported, calendarImported, restoredApks.size, issues.size)

            val run = BackupRunEntity(
                id = jobId,
                snapshotId = snapshot.snapshotId,
                direction = RunDirection.RESTORE.name,
                destinationId = destination.id,
                destinationName = destination.name,
                destinationType = destination.type.name,
                format = if (snapshot.encrypted) StorageFormat.ENCRYPTED_VAULT.name else StorageFormat.MIRROR.name,
                mode = BackupMode.FULL_SNAPSHOT.name,
                status = status.name,
                startedAtMs = startedAt,
                finishedAtMs = finishedAt,
                totalFiles = totalFiles,
                copiedFiles = copiedFiles,
                skippedUnchangedFiles = skippedFiles,
                failedFiles = issues.size,
                totalBytes = totalBytes,
                archivedBytes = snapshot.archivedBytes,
                transferredBytes = processedBytes,
                avgBytesPerSec = processedBytes / elapsedSec,
                verifiedSha256 = issues.isEmpty(),
                rootDigestSha256 = snapshot.rootDigestSha256,
                categoriesCsv = selectedCategories.joinToString(",") { it.id },
                notes = summaryNote
            )
            database.backupRunDao().insert(run)
            if (trackedRestoredFiles.isNotEmpty()) {
                database.restoredFileDao().upsertAll(trackedRestoredFiles)
            }
            if (issues.isNotEmpty()) {
                database.backupRunDao().insertIssues(
                    issues.map { BackupIssueEntity(runId = jobId, categoryId = it.categoryId, path = it.path, reason = it.reason) }
                )
            }

            _restoreState.value = _restoreState.value.copy(
                phase = BackupPhase.COMPLETED,
                processedFiles = processedFiles,
                processedBytes = totalBytes,
                failedFiles = issues.size,
                manifestDigest = snapshot.rootDigestSha256,
                currentItemLabel = summaryNote
            )
            RestoreOutcome(run, restoredApks, contactsImported, callLogsImported, calendarImported)
        } catch (ce: CancellationException) {
            if (trackedRestoredFiles.isNotEmpty()) {
                database.restoredFileDao().upsertAll(trackedRestoredFiles)
            }
            _restoreState.value = _restoreState.value.copy(phase = BackupPhase.CANCELLED, errorSummary = tr(R.string.err_cancelled))
            throw ce
        } catch (t: Throwable) {
            if (trackedRestoredFiles.isNotEmpty()) {
                database.restoredFileDao().upsertAll(trackedRestoredFiles)
            }
            _restoreState.value = _restoreState.value.copy(phase = BackupPhase.FAILED, errorSummary = t.message ?: tr(R.string.err_restore_failed))
            throw t
        } finally {
            tempDir.deleteRecursively()
            passphrase?.fill('\u0000')
        }
    }

    /**
     * Zero-staging restore from a picked ZIP (or .stow.enc) file URI on device/USB.
     */
    suspend fun restoreFromZipUri(
        zipUri: Uri,
        conflictStrategy: RestoreConflictStrategy,
        encrypted: Boolean = false,
        passphrase: CharArray? = null
    ): RestoreOutcome = withContext(Dispatchers.IO) {
        val knownSize = runCatching {
            context.contentResolver.openAssetFileDescriptor(zipUri, "r")?.use { it.length }
        }.getOrNull()?.takeIf { it > 0L } ?: 0L
        val stream = context.contentResolver.openInputStream(zipUri)
            ?: throw IllegalStateException(tr(R.string.err_open_archive))
        stream.use { rawIn ->
            restoreFromArchiveStreamInternal(
                rawStream = rawIn,
                destinationId = "zip_import",
                destinationName = tr(R.string.run_zip_source),
                destinationType = DestinationType.COMPUTER_WIFI,
                snapshotId = "zip-${Formatters.snapshotId()}",
                selectedCategories = null,
                expectedShaByPath = emptyMap(),
                expectedTotalBytes = knownSize,
                conflictStrategy = conflictStrategy,
                encrypted = encrypted,
                passphrase = passphrase
            )
        }
    }

    /**
     * Zero-staging live stream restore directly from MacBook/Laptop over USB-C (`adb forward`)
     * or Wi-Fi (`POST /api/restore`). Never writes the incoming archive to phone storage first.
     */
    suspend fun restoreFromComputerStream(
        rawStream: InputStream,
        sourceLabel: String,
        conflictStrategy: RestoreConflictStrategy,
        expectedTotalBytes: Long = 0L,
        encrypted: Boolean = false,
        passphrase: CharArray? = null
    ): RestoreOutcome = withContext(Dispatchers.IO) {
        restoreFromArchiveStreamInternal(
            rawStream = rawStream,
            destinationId = "computer_stream",
            destinationName = sourceLabel,
            destinationType = DestinationType.COMPUTER_WIFI,
            snapshotId = "laptop-${Formatters.snapshotId()}",
            selectedCategories = null,
            expectedShaByPath = emptyMap(),
            expectedTotalBytes = expectedTotalBytes,
            conflictStrategy = conflictStrategy,
            encrypted = encrypted,
            passphrase = passphrase
        )
    }

    private suspend fun restoreFromArchiveStreamInternal(
        rawStream: InputStream,
        destinationId: String,
        destinationName: String,
        destinationType: DestinationType,
        snapshotId: String,
        selectedCategories: Set<BackupCategory>?,
        expectedShaByPath: Map<String, String>,
        expectedTotalBytes: Long,
        conflictStrategy: RestoreConflictStrategy,
        encrypted: Boolean,
        passphrase: CharArray?,
        selectedPaths: Set<String>? = null
    ): RestoreOutcome = withContext(Dispatchers.IO) {
        cancelRequested.set(false)
        val jobId = UUID.randomUUID().toString()
        val startedAt = System.currentTimeMillis()
        val storageRoot = Environment.getExternalStorageDirectory()
        val tempDir = File(context.cacheDir, "stow_stream_restore_$jobId").apply { mkdirs() }
        val skipDupStructured = conflictStrategy == RestoreConflictStrategy.SKIP_EXISTING
        val stillWanted = selectedPaths?.toMutableSet()
        val allowedFolders = selectedCategories?.map { it.folderName }?.toSet()

        var copiedFiles = 0
        var skippedFiles = 0
        var totalExtractedBytes = 0L
        var streamReadBytes = 0L
        var lastEmitMs = 0L
        var currentLabel = tr(R.string.run_streaming)
        var contactsImported = 0
        var callLogsImported = 0
        var calendarImported = 0
        val restoredPathsToScan = mutableListOf<String>()
        val restoredApks = mutableListOf<File>()
        val trackedRestoredFiles = mutableListOf<RestoredFileEntity>()
        val issues = mutableListOf<ManifestIssue>()
        val hashes = mutableListOf<String>()

        fun trackRestoredFile(file: File, categoryId: String) {
            trackedRestoredFiles += RestoredFileEntity(
                runId = jobId,
                snapshotId = snapshotId,
                categoryId = categoryId,
                absolutePath = file.absolutePath,
                sizeBytes = file.length()
            )
        }

        /** Keeps data that Android wouldn't take in as a file, so nothing is lost, and reports it. */
        fun saveCopy(data: File, savedAs: String, categoryId: String, path: String, @StringRes problem: Int) {
            val copy = File(storageRoot, "Documents/StowRestored/$snapshotId/$savedAs")
            copy.parentFile?.mkdirs()
            data.copyTo(copy, overwrite = true)
            restoredPathsToScan += copy.absolutePath
            trackRestoredFile(copy, categoryId)
            issues += ManifestIssue(categoryId, path, tr(problem))
        }

        fun emitStreamProgress(force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - lastEmitMs < 200L) return
            lastEmitMs = now
            val elapsedSec = ((now - startedAt).coerceAtLeast(250L)) / 1000.0
            val processed = if (expectedTotalBytes > 0L) {
                streamReadBytes.coerceAtMost(expectedTotalBytes)
            } else {
                totalExtractedBytes
            }
            val speed = if (processed > 0L) (processed / elapsedSec).toLong() else 0L
            val eta = if (expectedTotalBytes > 0L && speed > 0L) {
                ((expectedTotalBytes - processed).coerceAtLeast(0L)) / speed
            } else null
            _restoreState.value = _restoreState.value.copy(
                currentItemLabel = currentLabel,
                processedFiles = copiedFiles + skippedFiles,
                processedBytes = processed,
                totalBytes = expectedTotalBytes,
                speedBytesPerSec = speed,
                etaSeconds = eta,
                failedFiles = issues.size
            )
        }

        _restoreState.value = ActiveTransferState(
            jobId = jobId,
            direction = RunDirection.RESTORE,
            destinationName = destinationName,
            phase = BackupPhase.TRANSFERRING,
            currentItemLabel = currentLabel,
            totalBytes = expectedTotalBytes,
            startedAtMs = startedAt
        )

        try {
            val countedStream = ProgressInputStream(rawStream) { delta ->
                streamReadBytes += delta
                emitStreamProgress(force = false)
            }
            val decoded = if (encrypted) {
                val pass = passphrase ?: throw IllegalArgumentException(tr(R.string.err_need_passphrase))
                CryptoEngine.wrapDecryptingInputStream(countedStream, pass)
            } else countedStream

            ZipInputStream(decoded.buffered(64 * 1024)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (cancelRequested.get() || !isActive) throw CancellationException(tr(R.string.err_cancelled))
                    val name = entry.name.replace('\\', '/').trimStart('/')
                    val topFolder = name.substringBefore('/', "")
                    val includeEntry = !entry.isDirectory &&
                        name.isNotBlank() &&
                        name.split('/').none { it == ".." } &&
                        (stillWanted == null || name in stillWanted) &&
                        name != "SHA256SUMS.txt" &&
                        name != "manifest.json" &&
                        (allowedFolders == null || topFolder in allowedFolders)

                    if (includeEntry) {
                        stillWanted?.remove(name)
                        currentLabel = name.substringAfterLast('/')
                        emitStreamProgress(force = true)
                        val mtime = entry.time
                        val expectedSha = expectedShaByPath[name]

                        runCatching {
                            when {
                                name.startsWith("${BackupCategory.CONTACTS.folderName}/") && name.endsWith(".vcf", true) -> {
                                    val tmp = File(tempDir, "contacts.vcf")
                                    val (len, sha) = copyZipEntryAndVerify(zis, tmp, mtime, expectedSha)
                                    totalExtractedBytes += len; hashes += "$name:$sha"
                                    val problem = if (hasPerm(Manifest.permission.WRITE_CONTACTS)) {
                                        val result = exporter.importContactsVcf(tmp, skipDuplicates = skipDupStructured)
                                        contactsImported += result.imported
                                        if (result.failed > 0) R.string.err_import_partial else null
                                    } else {
                                        R.string.err_saved_copy
                                    }
                                    if (problem == null) copiedFiles++ else saveCopy(tmp, name, BackupCategory.CONTACTS.id, name, problem)
                                }
                                name.startsWith("${BackupCategory.CALENDAR.folderName}/") && name.endsWith(".ics", true) -> {
                                    val tmp = File(tempDir, "calendar.ics")
                                    val (len, sha) = copyZipEntryAndVerify(zis, tmp, mtime, expectedSha)
                                    totalExtractedBytes += len; hashes += "$name:$sha"
                                    val problem = if (hasPerm(Manifest.permission.WRITE_CALENDAR)) {
                                        val result = exporter.importCalendarIcs(tmp, skipDuplicates = skipDupStructured)
                                        calendarImported += result.imported
                                        if (result.failed > 0) R.string.err_import_partial else null
                                    } else {
                                        R.string.err_saved_copy
                                    }
                                    if (problem == null) copiedFiles++ else saveCopy(tmp, name, BackupCategory.CALENDAR.id, name, problem)
                                }
                                name.startsWith("${BackupCategory.CALL_LOGS.folderName}/") && name.endsWith(".json", true) && hasPerm(Manifest.permission.WRITE_CALL_LOG) -> {
                                    val tmp = File(tempDir, "call_logs.json")
                                    val (len, sha) = copyZipEntryAndVerify(zis, tmp, mtime, expectedSha)
                                    totalExtractedBytes += len; hashes += "$name:$sha"
                                    val result = exporter.importCallLogsJson(tmp, skipDuplicates = skipDupStructured)
                                    callLogsImported += result.imported
                                    if (result.failed == 0) copiedFiles++
                                    else saveCopy(tmp, name, BackupCategory.CALL_LOGS.id, name, R.string.err_import_partial)
                                }
                                name.startsWith("${BackupCategory.SMS.folderName}/") || name.startsWith("${BackupCategory.CALL_LOGS.folderName}/") -> {
                                    val dest = resolveTargetFile(File(storageRoot, "Documents/StowRestored/$snapshotId/$name"), conflictStrategy)
                                    if (dest == null) skippedFiles++ else {
                                        val (len, sha) = copyZipEntryAndVerify(zis, dest, mtime, expectedSha)
                                        totalExtractedBytes += len; hashes += "$name:$sha"
                                        restoredPathsToScan += dest.absolutePath
                                        trackRestoredFile(dest, if (name.startsWith("${BackupCategory.SMS.folderName}/")) BackupCategory.SMS.id else BackupCategory.CALL_LOGS.id)
                                        copiedFiles++
                                    }
                                }
                                name.startsWith("${BackupCategory.APPS.folderName}/") -> {
                                    val appRel = name.removePrefix("${BackupCategory.APPS.folderName}/").trimStart('/')
                                    val dest = resolveTargetFile(File(storageRoot, "Download/StowRestoredApks/$appRel"), conflictStrategy)
                                    if (dest == null) skippedFiles++ else {
                                        val (len, sha) = copyZipEntryAndVerify(zis, dest, mtime, expectedSha)
                                        totalExtractedBytes += len; hashes += "$name:$sha"
                                        if (dest.extension.equals("apk", true)) restoredApks += dest
                                        trackRestoredFile(dest, BackupCategory.APPS.id)
                                        copiedFiles++
                                    }
                                }
                                else -> {
                                    val targetBase = resolveRestoreFileDestination(storageRoot, name)
                                    val dest = resolveTargetFile(targetBase, conflictStrategy)
                                    if (dest == null) skippedFiles++ else {
                                        val (len, sha) = copyZipEntryAndVerify(zis, dest, mtime, expectedSha)
                                        totalExtractedBytes += len; hashes += "$name:$sha"
                                        restoredPathsToScan += dest.absolutePath
                                        val catId = BackupCategory.entries.firstOrNull { it.folderName == topFolder }?.id ?: "files"
                                        trackRestoredFile(dest, catId)
                                        copiedFiles++
                                    }
                                }
                            }
                        }.onFailure { err ->
                            issues += ManifestIssue("archive", name, err.message ?: tr(R.string.err_file_failed))
                        }
                    }
                    // Nothing left to look for: no need to read through the rest of the archive.
                    if (stillWanted != null && stillWanted.isEmpty()) break
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            stillWanted?.forEach { issues += ManifestIssue("archive", it, tr(R.string.err_not_in_backup)) }

            if (restoredPathsToScan.isNotEmpty()) {
                MediaScannerConnection.scanFile(context, restoredPathsToScan.toTypedArray(), null, null)
            }

            val finishedAt = System.currentTimeMillis()
            val elapsedSec = ((finishedAt - startedAt).coerceAtLeast(1000L)) / 1000L
            val finalTotalBytes = maxOf(totalExtractedBytes, expectedTotalBytes)
            val rootDigest = CryptoEngine.computeRootDigest(hashes)
            val summaryNote = buildRestoreNote(copiedFiles, skippedFiles, contactsImported, callLogsImported, calendarImported, restoredApks.size, issues.size)

            val run = BackupRunEntity(
                id = jobId,
                snapshotId = snapshotId,
                direction = RunDirection.RESTORE.name,
                destinationId = destinationId,
                destinationName = destinationName,
                destinationType = destinationType.name,
                format = if (encrypted) "COMPRESSED_ENCRYPTED" else "COMPRESSED_ZIP",
                mode = BackupMode.FULL_SNAPSHOT.name,
                status = if (issues.isEmpty()) RunStatus.VERIFIED.name else RunStatus.PARTIAL.name,
                startedAtMs = startedAt,
                finishedAtMs = finishedAt,
                totalFiles = copiedFiles + skippedFiles + issues.size,
                copiedFiles = copiedFiles,
                skippedUnchangedFiles = skippedFiles,
                failedFiles = issues.size,
                totalBytes = finalTotalBytes,
                archivedBytes = expectedTotalBytes.takeIf { it > 0L } ?: finalTotalBytes,
                transferredBytes = finalTotalBytes,
                avgBytesPerSec = finalTotalBytes / elapsedSec,
                verifiedSha256 = issues.isEmpty(),
                rootDigestSha256 = rootDigest,
                categoriesCsv = selectedCategories?.joinToString(",") { it.id } ?: "archive",
                notes = summaryNote
            )
            database.backupRunDao().insert(run)
            if (trackedRestoredFiles.isNotEmpty()) {
                database.restoredFileDao().upsertAll(trackedRestoredFiles)
            }
            if (issues.isNotEmpty()) {
                database.backupRunDao().insertIssues(
                    issues.map { BackupIssueEntity(runId = jobId, categoryId = it.categoryId, path = it.path, reason = it.reason) }
                )
            }

            _restoreState.value = _restoreState.value.copy(
                phase = BackupPhase.COMPLETED,
                processedFiles = copiedFiles + skippedFiles,
                totalFiles = copiedFiles + skippedFiles,
                processedBytes = finalTotalBytes,
                totalBytes = finalTotalBytes,
                speedBytesPerSec = finalTotalBytes / elapsedSec,
                etaSeconds = 0L,
                failedFiles = issues.size,
                manifestDigest = rootDigest,
                currentItemLabel = summaryNote
            )
            RestoreOutcome(run, restoredApks, contactsImported, callLogsImported, calendarImported)
        } catch (ce: CancellationException) {
            if (trackedRestoredFiles.isNotEmpty()) {
                database.restoredFileDao().upsertAll(trackedRestoredFiles)
            }
            _restoreState.value = _restoreState.value.copy(phase = BackupPhase.CANCELLED, errorSummary = tr(R.string.err_cancelled))
            throw ce
        } catch (t: Throwable) {
            if (trackedRestoredFiles.isNotEmpty()) {
                database.restoredFileDao().upsertAll(trackedRestoredFiles)
            }
            _restoreState.value = _restoreState.value.copy(phase = BackupPhase.FAILED, errorSummary = t.message ?: tr(R.string.err_restore_failed))
            throw t
        } finally {
            tempDir.deleteRecursively()
            passphrase?.fill('\u0000')
        }
    }

    /**
     * Checks whether a single file from a resumable laptop restore is already intact on the phone,
     * partially written (.stowpart), or missing—enabling exact mid-file byte resume after disconnects.
     */
    fun checkResumableFileStatus(
        relativePath: String,
        expectedSizeBytes: Long,
        conflictStrategy: RestoreConflictStrategy
    ): Pair<String, Long> {
        val storageRoot = Environment.getExternalStorageDirectory()
        val cleanName = relativePath.replace('\\', '/').trimStart('/')
        if (cleanName.startsWith("${BackupCategory.CONTACTS.folderName}/") ||
            cleanName.startsWith("${BackupCategory.CALENDAR.folderName}/") ||
            (cleanName.startsWith("${BackupCategory.CALL_LOGS.folderName}/") && cleanName.endsWith(".json", true))
        ) {
            return "missing" to 0L
        }
        val dest = resolveCanonicalRestoreTarget(storageRoot, cleanName)
        if (dest.exists() && dest.isFile) {
            if (conflictStrategy == RestoreConflictStrategy.SKIP_EXISTING || dest.length() == expectedSizeBytes) {
                return "complete" to dest.length()
            }
        }
        val part = File(dest.parentFile, "${dest.name}.stowpart")
        if (part.exists() && part.isFile && part.length() in 1 until expectedSizeBytes) {
            return "partial" to part.length()
        }
        return "missing" to 0L
    }

    /**
     * Receives a single file (or byte-offset resume tail) over USB-C / Wi-Fi, writing directly to
     * `<target>.stowpart` via RandomAccessFile so interrupted transfers pick up at exact byte offset.
     */
    suspend fun receiveResumableFile(
        relativePath: String,
        expectedTotalSize: Long,
        offsetBytes: Long,
        lastModifiedMs: Long,
        conflictStrategy: RestoreConflictStrategy,
        sourceLabel: String,
        batchTotalBytes: Long,
        batchDoneBeforeBytes: Long,
        batchTotalFiles: Int,
        batchDoneBeforeFiles: Int,
        batchStartedAtMs: Long,
        inputStream: InputStream
    ): Long = withContext(Dispatchers.IO) {
        val storageRoot = Environment.getExternalStorageDirectory()
        val cleanName = relativePath.replace('\\', '/').trimStart('/')
        val topFolder = cleanName.substringBefore('/', "")
        val skipDupStructured = conflictStrategy == RestoreConflictStrategy.SKIP_EXISTING
        val jobId = "resumable_$batchStartedAtMs"
        val startedAt = if (batchStartedAtMs > 0L) batchStartedAtMs else System.currentTimeMillis()
        var lastEmit = 0L
        var writtenInChunk = 0L

        fun emitProgress(force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - lastEmit < 180L) return
            lastEmit = now
            val totalDone = (batchDoneBeforeBytes + writtenInChunk).coerceAtMost(
                if (batchTotalBytes > 0L) batchTotalBytes else Long.MAX_VALUE
            )
            val elapsedSec = ((now - startedAt).coerceAtLeast(250L)) / 1000.0
            val speed = if (totalDone > 0L) (totalDone / elapsedSec).toLong() else 0L
            val eta = if (batchTotalBytes > 0L && speed > 0L) ((batchTotalBytes - totalDone).coerceAtLeast(0L) / speed) else null
            _restoreState.value = ActiveTransferState(
                jobId = jobId,
                direction = RunDirection.RESTORE,
                destinationName = sourceLabel,
                phase = BackupPhase.TRANSFERRING,
                currentItemLabel = cleanName.substringAfterLast('/'),
                processedFiles = batchDoneBeforeFiles,
                totalFiles = batchTotalFiles,
                processedBytes = totalDone,
                totalBytes = batchTotalBytes,
                speedBytesPerSec = speed,
                etaSeconds = eta,
                startedAtMs = startedAt
            )
        }

        emitProgress(force = true)

        // Structured Android providers (Contacts, Calendar, Call Logs) write to tiny temp file then import
        val isContacts = cleanName.startsWith("${BackupCategory.CONTACTS.folderName}/") && cleanName.endsWith(".vcf", true)
        val isCalendar = cleanName.startsWith("${BackupCategory.CALENDAR.folderName}/") && cleanName.endsWith(".ics", true)
        val isCallLogsJson = cleanName.startsWith("${BackupCategory.CALL_LOGS.folderName}/") && cleanName.endsWith(".json", true) && hasPerm(Manifest.permission.WRITE_CALL_LOG)

        if (isContacts || isCalendar || isCallLogsJson) {
            val tmp = File(context.cacheDir, "stow_resumable_${cleanName.substringAfterLast('/')}")
            tmp.parentFile?.mkdirs()
            FileOutputStream(tmp).use { out ->
                val buf = ByteArray(64 * 1024)
                var n: Int
                while (inputStream.read(buf).also { n = it } != -1) {
                    out.write(buf, 0, n)
                    writtenInChunk += n
                    emitProgress()
                }
            }
            try {
                val result = when {
                    isContacts && hasPerm(Manifest.permission.WRITE_CONTACTS) ->
                        exporter.importContactsVcf(tmp, skipDuplicates = skipDupStructured)
                    isCalendar && hasPerm(Manifest.permission.WRITE_CALENDAR) ->
                        exporter.importCalendarIcs(tmp, skipDuplicates = skipDupStructured)
                    isCallLogsJson ->
                        exporter.importCallLogsJson(tmp, skipDuplicates = skipDupStructured)
                    else -> null
                }
                // Whatever Android wouldn't take in is kept as a file instead.
                if (result == null || result.failed > 0) {
                    val fallback = resolveCanonicalRestoreTarget(storageRoot, cleanName)
                    fallback.parentFile?.mkdirs()
                    tmp.copyTo(fallback, overwrite = true)
                    database.restoredFileDao().upsertAll(
                        listOf(
                            RestoredFileEntity(
                                runId = jobId,
                                snapshotId = "resumable",
                                categoryId = BackupCategory.entries.firstOrNull { it.folderName == topFolder }?.id ?: "files",
                                absolutePath = fallback.absolutePath,
                                sizeBytes = fallback.length()
                            )
                        )
                    )
                    MediaScannerConnection.scanFile(context, arrayOf(fallback.absolutePath), null, null)
                }
            } finally {
                tmp.delete()
            }
            return@withContext writtenInChunk
        }

        // Standard file restore (Photos, Videos, Documents, Audio, Custom Folders, APKs, SMS transcripts)
        val canonicalDest = resolveCanonicalRestoreTarget(storageRoot, cleanName)
        val finalDest = if (offsetBytes == 0L && canonicalDest.exists()) {
            resolveTargetFile(canonicalDest, conflictStrategy) ?: return@withContext 0L
        } else {
            canonicalDest
        }
        finalDest.parentFile?.mkdirs()
        val partFile = File(finalDest.parentFile, "${finalDest.name}.stowpart")

        RandomAccessFile(partFile, "rw").use { raf ->
            val safeOffset = offsetBytes.coerceIn(0L, raf.length())
            raf.seek(safeOffset)
            val buf = ByteArray(64 * 1024)
            var n: Int
            while (inputStream.read(buf).also { n = it } != -1) {
                raf.write(buf, 0, n)
                writtenInChunk += n
                emitProgress()
            }
            raf.fd.sync()
        }

        if (expectedTotalSize <= 0L || partFile.length() >= expectedTotalSize) {
            if (finalDest.exists()) finalDest.delete()
            if (!partFile.renameTo(finalDest)) {
                partFile.copyTo(finalDest, overwrite = true)
                partFile.delete()
            }
            if (lastModifiedMs > 0L) finalDest.setLastModified(lastModifiedMs)
            val catId = BackupCategory.entries.firstOrNull { it.folderName == topFolder }?.id ?: "files"
            database.restoredFileDao().upsertAll(
                listOf(
                    RestoredFileEntity(
                        runId = jobId,
                        snapshotId = "resumable",
                        categoryId = catId,
                        absolutePath = finalDest.absolutePath,
                        sizeBytes = finalDest.length()
                    )
                )
            )
            if (!finalDest.extension.equals("apk", ignoreCase = true)) {
                MediaScannerConnection.scanFile(context, arrayOf(finalDest.absolutePath), null, null)
            }
        }
        writtenInChunk
    }

    suspend fun finalizeResumableRestore(
        sourceLabel: String,
        copiedFiles: Int,
        skippedFiles: Int,
        totalBytes: Long,
        startedAtMs: Long
    ): BackupRunEntity = withContext(Dispatchers.IO) {
        val finishedAt = System.currentTimeMillis()
        val start = if (startedAtMs > 0L) startedAtMs else finishedAt - 1000L
        val elapsedSec = ((finishedAt - start).coerceAtLeast(1000L)) / 1000L
        val summary = buildRestoreNote(copiedFiles, skippedFiles, 0, 0, 0, 0, 0)
        val run = BackupRunEntity(
            id = UUID.randomUUID().toString(),
            snapshotId = "laptop-${Formatters.snapshotId(finishedAt)}",
            direction = RunDirection.RESTORE.name,
            destinationId = "computer_resumable",
            destinationName = sourceLabel,
            destinationType = DestinationType.COMPUTER_WIFI.name,
            format = "COMPRESSED_ZIP",
            mode = BackupMode.INCREMENTAL.name,
            status = RunStatus.VERIFIED.name,
            startedAtMs = start,
            finishedAtMs = finishedAt,
            totalFiles = copiedFiles + skippedFiles,
            copiedFiles = copiedFiles,
            skippedUnchangedFiles = skippedFiles,
            failedFiles = 0,
            totalBytes = totalBytes,
            archivedBytes = totalBytes,
            transferredBytes = totalBytes,
            avgBytesPerSec = totalBytes / elapsedSec,
            verifiedSha256 = true,
            rootDigestSha256 = "",
            categoriesCsv = "resumable",
            notes = summary
        )
        database.backupRunDao().insert(run)
        _restoreState.value = ActiveTransferState(
            jobId = run.id,
            direction = RunDirection.RESTORE,
            destinationName = sourceLabel,
            phase = BackupPhase.COMPLETED,
            currentItemLabel = summary,
            processedFiles = copiedFiles + skippedFiles,
            totalFiles = copiedFiles + skippedFiles,
            processedBytes = totalBytes,
            totalBytes = totalBytes,
            speedBytesPerSec = totalBytes / elapsedSec,
            etaSeconds = 0L,
            startedAtMs = start
        )
        run
    }

    private fun resolveCanonicalRestoreTarget(storageRoot: File, cleanName: String): File {
        return when {
            cleanName.startsWith("${BackupCategory.SMS.folderName}/") ||
                cleanName.startsWith("${BackupCategory.CALL_LOGS.folderName}/") ||
                cleanName.startsWith("${BackupCategory.CONTACTS.folderName}/") ||
                cleanName.startsWith("${BackupCategory.CALENDAR.folderName}/") ->
                File(storageRoot, "Documents/StowRestored/Resumable/$cleanName")
            cleanName.startsWith("${BackupCategory.APPS.folderName}/") -> {
                val appRel = cleanName.removePrefix("${BackupCategory.APPS.folderName}/").trimStart('/')
                File(storageRoot, "Download/StowRestoredApks/$appRel")
            }
            else -> resolveRestoreFileDestination(storageRoot, cleanName)
        }
    }

    /**
     * Counts all currently existing files restored by Stow (tracked in Room + Stow's dedicated restore folders).
     */
    suspend fun getRestoredFilesSummary(): RestoredFilesSummary = withContext(Dispatchers.IO) {
        val storageRoot = Environment.getExternalStorageDirectory()
        val trackedPaths = database.restoredFileDao().getAll().map { it.absolutePath }
        val files = collectExistingRestoredFiles(storageRoot, trackedPaths)
        RestoredFilesSummary(
            fileCount = files.size,
            totalBytes = files.sumOf { it.length() },
            apkCount = files.count { it.extension.equals("apk", ignoreCase = true) }
        )
    }

    /**
     * Deletes every file restored by Stow (tracked paths + Documents/StowRestored + Download/StowRestoredApks),
     * cleans empty directories safely, updates Android MediaScanner, and clears tracked rows.
     */
    suspend fun deleteAllRestoredFiles(): DeleteRestoredResult = withContext(Dispatchers.IO) {
        val storageRoot = Environment.getExternalStorageDirectory()
        val trackedPaths = database.restoredFileDao().getAll().map { it.absolutePath }
        val (result, deletedPaths) = deleteTrackedFiles(storageRoot, trackedPaths)

        if (deletedPaths.isNotEmpty()) {
            MediaScannerConnection.scanFile(context, deletedPaths.toTypedArray(), null, null)
        }
        database.restoredFileDao().deleteAll()
        result
    }

    fun resetIdle() {
        if (!_restoreState.value.isActive) {
            _restoreState.value = ActiveTransferState()
        }
    }

    private fun buildRestoreNote(
        copied: Int,
        skipped: Int,
        contacts: Int,
        calls: Int,
        calendar: Int,
        apks: Int,
        issueCount: Int
    ): String = buildList {
        add(tr(R.string.note_restored, Formatters.count(copied)))
        if (skipped > 0) add(tr(R.string.note_skipped, Formatters.count(skipped)))
        if (contacts > 0) add(tr(R.string.note_contacts, Formatters.count(contacts)))
        if (calls > 0) add(tr(R.string.note_calls, Formatters.count(calls)))
        if (calendar > 0) add(tr(R.string.note_events, Formatters.count(calendar)))
        if (apks > 0) add(tr(R.string.note_apks, Formatters.count(apks)))
        if (issueCount > 0) add(tr(R.string.note_issues, Formatters.count(issueCount)))
    }.joinToString(" · ")

    private fun openEntryStream(
        sink: BackupSink,
        snapshot: SnapshotSummary,
        entry: ManifestEntry
    ): InputStream? {
        val currentRel = if (snapshot.snapshotPath.isBlank()) entry.relativePath
        else "${snapshot.snapshotPath}/${entry.relativePath}"

        val originSnap = entry.sourceSnapshotId
        if (!originSnap.isNullOrBlank() && originSnap != snapshot.snapshotId && snapshot.snapshotPath.contains('/')) {
            val deviceBase = snapshot.snapshotPath.substringBeforeLast('/')
            val originRel = "$deviceBase/$originSnap/${entry.relativePath}"
            sink.readFile(originRel)?.let { return it }
        }
        return sink.readFile(currentRel)
    }

    private fun copyZipEntryAndVerify(
        zis: ZipInputStream,
        target: File,
        lastModifiedMs: Long,
        expectedSha: String?
    ): Pair<Long, String> {
        target.parentFile?.mkdirs()
        val result = FileOutputStream(target).use { out ->
            CryptoEngine.copyAndHash(zis, out)
        }
        if (!expectedSha.isNullOrBlank() && !result.second.equals(expectedSha, ignoreCase = true)) {
            target.delete()
            throw IllegalStateException(tr(R.string.err_mismatch))
        }
        if (lastModifiedMs > 0L) target.setLastModified(lastModifiedMs)
        return result
    }

    private fun writeAndVerifyEntry(
        input: InputStream,
        target: File,
        encrypted: Boolean,
        expectedSha: String,
        lastModifiedMs: Long,
        passphrase: CharArray?
    ) {
        target.parentFile?.mkdirs()
        val computedSha = input.use { src ->
            FileOutputStream(target).use { out ->
                if (encrypted) {
                    val pass = passphrase ?: throw IllegalArgumentException(tr(R.string.err_need_passphrase))
                    CryptoEngine.decryptStreamAndHash(src, out, pass).second
                } else {
                    CryptoEngine.copyAndHash(src, out).second
                }
            }
        }
        if (expectedSha.isNotBlank() && !computedSha.equals(expectedSha, ignoreCase = true)) {
            target.delete()
            throw IllegalStateException(tr(R.string.err_mismatch))
        }
        if (lastModifiedMs > 0L) {
            target.setLastModified(lastModifiedMs)
        }
    }

    private fun hasPerm(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    companion object {
        private val PROTECTED_TOP_DIRS = setOf(
            "DCIM", "Pictures", "Movies", "Documents", "Download", "Downloads",
            "Music", "Recordings", "Podcasts", "Audiobooks", "Ringtones", "Notifications", "Android"
        )

        fun collectExistingRestoredFiles(storageRoot: File, trackedPaths: List<String>): List<File> {
            val seen = LinkedHashMap<String, File>()
            for (p in trackedPaths) {
                val f = File(p)
                if (f.exists() && f.isFile) {
                    val key = runCatching { f.canonicalPath }.getOrDefault(f.absolutePath)
                    seen[key] = f
                }
            }
            val dedicatedDirs = listOf(
                File(storageRoot, "Documents/StowRestored"),
                File(storageRoot, "Download/StowRestoredApks")
            )
            for (dir in dedicatedDirs) {
                if (dir.exists() && dir.isDirectory) {
                    dir.walkTopDown().filter { it.isFile }.forEach { f ->
                        val key = runCatching { f.canonicalPath }.getOrDefault(f.absolutePath)
                        seen[key] = f
                    }
                }
            }
            return seen.values.toList()
        }

        fun deleteTrackedFiles(
            storageRoot: File,
            trackedPaths: List<String>
        ): Pair<DeleteRestoredResult, List<String>> {
            val rootCanonical = runCatching { storageRoot.canonicalFile }.getOrDefault(storageRoot)
            val targets = collectExistingRestoredFiles(storageRoot, trackedPaths)
            var deleted = 0
            var failed = 0
            var freedBytes = 0L
            val deletedPaths = mutableListOf<String>()
            val candidateEmptyDirs = LinkedHashSet<File>()

            for (file in targets) {
                val size = file.length()
                val parent = file.parentFile
                if (file.delete()) {
                    deleted++
                    freedBytes += size
                    deletedPaths += file.absolutePath
                    if (parent != null) candidateEmptyDirs += parent
                } else {
                    failed++
                }
            }

            // Clean up empty Stow dedicated directories and any empty leaf dirs left behind (never deleting protected top-level Android dirs)
            val dedicatedDirs = listOf(
                File(storageRoot, "Documents/StowRestored"),
                File(storageRoot, "Download/StowRestoredApks")
            )
            for (dir in dedicatedDirs) {
                if (dir.exists() && dir.isDirectory) {
                    dir.walkBottomUp().forEach { sub ->
                        if (sub.isDirectory && (sub.listFiles()?.isEmpty() == true)) {
                            sub.delete()
                        }
                    }
                }
            }
            for (dir in candidateEmptyDirs.sortedByDescending { it.absolutePath.length }) {
                var cur: File? = dir
                while (cur != null) {
                    val curCanon = runCatching { cur!!.canonicalFile }.getOrDefault(cur!!)
                    if (curCanon == rootCanonical) break
                    if (curCanon.parentFile == rootCanonical && curCanon.name in PROTECTED_TOP_DIRS) break
                    if (curCanon.isDirectory && (curCanon.listFiles()?.isEmpty() == true)) {
                        curCanon.delete()
                        cur = curCanon.parentFile
                    } else {
                        break
                    }
                }
            }

            return DeleteRestoredResult(deleted, failed, freedBytes) to deletedPaths
        }

        fun resolveRestoreFileDestination(storageRoot: File, cleanRelativePath: String): File {
            val safeRel = cleanRelativePath.replace('\\', '/').trimStart('/')
                .split('/').joinToString("/") { if (it == "..") "_" else it }
            val subPath = safeRel.substringAfter('/', safeRel)
            return File(storageRoot, subPath)
        }

        fun resolveTargetFile(desired: File, strategy: RestoreConflictStrategy): File? {
            if (!desired.exists()) return desired
            return when (strategy) {
                RestoreConflictStrategy.SKIP_EXISTING -> null
                RestoreConflictStrategy.OVERWRITE -> desired
                RestoreConflictStrategy.KEEP_BOTH -> {
                    val base = desired.nameWithoutExtension
                    val ext = desired.extension.let { if (it.isEmpty()) "" else ".$it" }
                    var idx = 1
                    var candidate = File(desired.parentFile, "${base}_restored_$idx$ext")
                    while (candidate.exists()) {
                        idx++
                        candidate = File(desired.parentFile, "${base}_restored_$idx$ext")
                    }
                    candidate
                }
            }
        }
    }
}

private class ProgressInputStream(
    private val delegate: InputStream,
    private val onBytesRead: (Long) -> Unit
) : InputStream() {
    override fun read(): Int {
        val b = delegate.read()
        if (b != -1) onBytesRead(1L)
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = delegate.read(b, off, len)
        if (n > 0) onBytesRead(n.toLong())
        return n
    }
}

private object NullSinkStream : java.io.OutputStream() {
    override fun write(b: Int) {}
    override fun write(b: ByteArray, off: Int, len: Int) {}
}

