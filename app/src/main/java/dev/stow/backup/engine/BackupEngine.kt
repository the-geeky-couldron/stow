package dev.stow.backup.engine

import android.content.Context
import android.os.Build
import dev.stow.backup.R
import dev.stow.backup.data.db.BackupIssueEntity
import dev.stow.backup.data.db.BackupRunEntity
import dev.stow.backup.data.db.IndexedFileEntity
import dev.stow.backup.data.db.StowDatabase
import dev.stow.backup.data.model.ActiveTransferState
import dev.stow.backup.data.model.ArchivePackaging
import dev.stow.backup.data.model.BackupCategory
import dev.stow.backup.data.model.BackupDestination
import dev.stow.backup.data.model.BackupManifest
import dev.stow.backup.data.model.BackupMode
import dev.stow.backup.data.model.BackupPhase
import dev.stow.backup.data.model.CompressionMode
import dev.stow.backup.data.model.ManifestEntry
import dev.stow.backup.data.model.ManifestIssue
import dev.stow.backup.data.model.RunDirection
import dev.stow.backup.data.model.RunStatus
import dev.stow.backup.data.model.StorageFormat
import dev.stow.backup.util.Formatters
import dev.stow.backup.util.tr
import dev.stow.backup.util.trn
import java.io.File
import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class BackupRequest(
    val destination: BackupDestination,
    val categories: List<BackupCategory>,
    val customFolders: Set<String>,
    val packaging: ArchivePackaging = ArchivePackaging.COMPRESSED_ARCHIVE,
    val compressionMode: CompressionMode = CompressionMode.SMART_AUTO,
    val format: StorageFormat = StorageFormat.MIRROR,
    val mode: BackupMode = BackupMode.INCREMENTAL,
    val verifySha256: Boolean = true,
    val passphrase: CharArray? = null,
    val selection: BackupSelection = BackupSelection()
) {
    val recordedMode: String get() = if (selection.isOneTime) BackupMode.SELECTIVE else mode.name
}

class BackupEngine(
    private val context: Context,
    private val database: StowDatabase,
    private val scanner: DeviceScanner,
    private val exporter: StructuredDataExporter
) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    private val _transferState = MutableStateFlow(ActiveTransferState())
    val transferState: StateFlow<ActiveTransferState> = _transferState.asStateFlow()

    private val pauseRequested = AtomicBoolean(false)
    private val cancelRequested = AtomicBoolean(false)

    fun togglePause() {
        val next = !pauseRequested.get()
        pauseRequested.set(next)
        val cur = _transferState.value
        if (cur.isActive) {
            _transferState.value = cur.copy(
                phase = if (next) BackupPhase.PAUSED else BackupPhase.TRANSFERRING
            )
        }
    }

    fun requestCancel() {
        cancelRequested.set(true)
        pauseRequested.set(false)
    }

    fun resetIdle() {
        if (!_transferState.value.isActive) {
            _transferState.value = ActiveTransferState()
        }
    }

    suspend fun runBackup(
        request: BackupRequest,
        onNotificationUpdate: ((ActiveTransferState) -> Unit)? = null
    ): BackupRunEntity = SnapshotCleanup.destinationLock.withLock { runLocked(request, onNotificationUpdate) }

    private suspend fun runLocked(
        request: BackupRequest,
        onNotificationUpdate: ((ActiveTransferState) -> Unit)?
    ): BackupRunEntity = withContext(Dispatchers.IO) {
        pauseRequested.set(false)
        cancelRequested.set(false)

        val jobId = UUID.randomUUID().toString()
        val startedAt = System.currentTimeMillis()
        val snapshotId = Formatters.snapshotId(startedAt)
        val deviceFolder = sanitizeSegment("${Build.MANUFACTURER}_${Build.MODEL}")
        val snapshotBase = "StowBackups/$deviceFolder/$snapshotId"
        val isEncrypted = request.format == StorageFormat.ENCRYPTED_VAULT
        val isCompressed = request.packaging == ArchivePackaging.COMPRESSED_ARCHIVE
        val passphrase = request.passphrase

        fun emit(state: ActiveTransferState) {
            _transferState.value = state
            onNotificationUpdate?.invoke(state)
        }

        emit(
            ActiveTransferState(
                jobId = jobId,
                direction = RunDirection.BACKUP,
                destinationName = request.destination.name,
                phase = BackupPhase.SCANNING,
                currentItemLabel = tr(R.string.run_scanning),
                startedAtMs = startedAt
            )
        )

        // Staging dir holds ONLY tiny structured exports (Contacts .vcf, SMS .json, Calendar .ics)
        // Media/Documents/APKs NEVER stage on the phone—they stream directly into the destination.
        val stagingDir = File(context.cacheDir, "stow_export_$snapshotId").apply { mkdirs() }
        val issues = mutableListOf<ManifestIssue>()
        val manifestEntries = mutableListOf<ManifestEntry>()
        val newIndexRows = mutableListOf<IndexedFileEntity>()

        var copiedFiles = 0
        var skippedUnchanged = 0
        var verifiedCount = 0
        var processedFiles = 0
        var processedBytes = 0L
        var transferredBytes = 0L
        var archivedBytes = 0L
        var archiveFileName: String? = null

        try {
            if (isEncrypted && (passphrase == null || passphrase.isEmpty())) {
                throw IllegalArgumentException(tr(R.string.err_need_passphrase))
            }

            val perms = scanner.checkPermissions()
            val workItems = mutableListOf<ScannedFileItem>()

            // 1. Export lightweight structured Android data
            emit(_transferState.value.copy(phase = BackupPhase.EXPORTING_DATA, currentItemLabel = tr(R.string.run_exporting)))
            exportStructuredItems(request.categories, perms, stagingDir, workItems, issues)

            // 2. Collect file-based categories (references original read-only paths, zero copies)
            var leftOut = 0
            for (cat in request.categories) {
                if (cat in listOf(
                        BackupCategory.PHOTOS_VIDEOS,
                        BackupCategory.DOCUMENTS,
                        BackupCategory.AUDIO,
                        BackupCategory.CUSTOM_FOLDERS,
                        BackupCategory.APPS
                    )
                ) {
                    val (included, skipped) = scanner.collectCategoryFiles(cat, request.customFolders, perms)
                        .partition { request.selection.includes(it) }
                    workItems += included
                    leftOut += skipped.size
                }
            }

            val totalFiles = workItems.size
            val totalBytes = workItems.sumOf { it.sizeBytes }
            val priorIndex = if (!isCompressed && request.mode == BackupMode.INCREMENTAL) {
                database.indexedFileDao().getAllForDestination(request.destination.id)
                    .associateBy { it.relativePath }
            } else emptyMap()

            // 3. Open destination sink & stream directly
            BackupSinkFactory.open(context, request.destination).use { sink ->
                val freeTotal = sink.getFreeAndTotalBytes()
                if (freeTotal != null && freeTotal.first > 0L && totalBytes > freeTotal.first &&
                    (isCompressed || request.mode == BackupMode.FULL_SNAPSHOT)
                ) {
                    throw IllegalStateException(
                        tr(R.string.err_no_space, request.destination.name, Formatters.bytes(freeTotal.first), Formatters.bytes(totalBytes))
                    )
                }

                val transferStartMs = System.currentTimeMillis()
                var lastUiUpdateMs = 0L

                fun maybeEmitProgress(phase: BackupPhase, cat: BackupCategory?, label: String, force: Boolean = false) {
                    val now = System.currentTimeMillis()
                    if (!force && now - lastUiUpdateMs < 200L) return
                    lastUiUpdateMs = now
                    val elapsedSec = ((now - transferStartMs).coerceAtLeast(250L)) / 1000.0
                    val speed = if (transferredBytes > 0L) (transferredBytes / elapsedSec).toLong() else 0L
                    val remainingBytes = (totalBytes - processedBytes).coerceAtLeast(0L)
                    val eta = if (speed > 0L) remainingBytes / speed else null
                    emit(
                        ActiveTransferState(
                            jobId = jobId,
                            direction = RunDirection.BACKUP,
                            destinationName = request.destination.name,
                            phase = if (pauseRequested.get()) BackupPhase.PAUSED else phase,
                            currentCategory = cat,
                            currentItemLabel = label,
                            processedFiles = processedFiles,
                            totalFiles = totalFiles,
                            skippedUnchangedFiles = skippedUnchanged,
                            processedBytes = processedBytes,
                            totalBytes = totalBytes,
                            speedBytesPerSec = speed,
                            etaSeconds = eta,
                            verifiedFiles = verifiedCount,
                            failedFiles = issues.size,
                            startedAtMs = startedAt
                        )
                    )
                }

                maybeEmitProgress(BackupPhase.TRANSFERRING, null, tr(R.string.run_starting), force = true)

                if (isCompressed) {
                    // ZERO-STAGING STREAMING COMPRESSION DIRECTLY TO DESTINATION
                    val ext = if (isEncrypted) "stow.enc" else "zip"
                    val fileName = "Stow-$deviceFolder-$snapshotId.$ext"
                    archiveFileName = fileName
                    val archiveRelPath = "$snapshotBase/$fileName"
                    val shaSumsLines = StringBuilder().apply {
                        appendLine("Stow Compressed Backup Manifest")
                        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
                        appendLine("Snapshot: $snapshotId")
                        appendLine("Compression: ${request.compressionMode.englishLabel}")
                        appendLine()
                    }

                    var writtenArchiveBytes = 0L
                    sink.writeFile(archiveRelPath) { destOut ->
                        val counter = CountingOutputStream(destOut)
                        val cryptoOut = if (isEncrypted && passphrase != null) {
                            CryptoEngine.wrapEncryptingOutputStream(counter, passphrase)
                        } else {
                            counter
                        }
                        ZipOutputStream(cryptoOut.buffered(64 * 1024)).use { zos ->
                            CompressionPolicy.configureZipStream(zos)

                            for (item in workItems) {
                                while (pauseRequested.get() && !cancelRequested.get() && isActive) {
                                    Thread.sleep(200)
                                }
                                if (cancelRequested.get() || !isActive) {
                                    throw CancellationException(tr(R.string.err_cancelled))
                                }

                                maybeEmitProgress(BackupPhase.TRANSFERRING, item.category, item.file.name)

                                runCatching {
                                    val (plainLen, sha) = CompressionPolicy.streamFileIntoZip(
                                        zos = zos,
                                        entryPath = item.relativePath,
                                        file = item.file,
                                        mode = request.compressionMode,
                                        lastModifiedMs = item.lastModifiedMs,
                                        open = item::open
                                    ) { delta ->
                                        processedBytes += delta
                                        transferredBytes += delta
                                        maybeEmitProgress(BackupPhase.TRANSFERRING, item.category, item.file.name)
                                    }
                                    copiedFiles++
                                    shaSumsLines.appendLine("$sha  ${item.relativePath}")
                                    manifestEntries += ManifestEntry(
                                        categoryId = item.category.id,
                                        relativePath = item.relativePath,
                                        originalPath = item.file.absolutePath,
                                        sizeBytes = plainLen,
                                        lastModifiedMs = item.lastModifiedMs,
                                        sha256 = sha,
                                        encrypted = isEncrypted
                                    )
                                    val indexRow = IndexedFileEntity(
                                        destinationId = request.destination.id,
                                        categoryId = item.category.id,
                                        relativePath = item.relativePath,
                                        originalPath = item.file.absolutePath,
                                        sizeBytes = plainLen,
                                        lastModifiedMs = item.lastModifiedMs,
                                        sha256 = sha,
                                        lastSnapshotId = snapshotId,
                                        encrypted = isEncrypted
                                    )
                                    newIndexRows += indexRow
                                }.onFailure { err ->
                                    issues += ManifestIssue(
                                        categoryId = item.category.id,
                                        path = item.relativePath,
                                        reason = err.message ?: tr(R.string.err_file_failed)
                                    )
                                }
                                processedFiles++
                            }

                            // Embed SHA256SUMS.txt inside the archive before closing
                            CompressionPolicy.writeUtf8Entry(zos, "SHA256SUMS.txt", shaSumsLines.toString())
                            zos.flush()
                        }
                        writtenArchiveBytes = counter.bytesWritten
                    }
                    archivedBytes = writtenArchiveBytes

                    // Streaming read-back SHA-256 verification directly from destination (0 phone disk writes)
                    if (request.verifySha256 && manifestEntries.isNotEmpty()) {
                        maybeEmitProgress(BackupPhase.VERIFYING, null, tr(R.string.run_verifying_archive), force = true)
                        val expectedByPath = manifestEntries.associate { it.relativePath to it.sha256 }
                        val foundPaths = mutableSetOf<String>()
                        val readBack = sink.readFile(archiveRelPath)
                            ?: throw IllegalStateException(tr(R.string.err_missing_after_copy))
                        readBack.use { rawIn ->
                            val decodedIn = if (isEncrypted && passphrase != null) {
                                CryptoEngine.wrapDecryptingInputStream(rawIn, passphrase)
                            } else rawIn
                            ZipInputStream(decodedIn.buffered(64 * 1024)).use { zis ->
                                var entry = zis.nextEntry
                                while (entry != null) {
                                    if (!entry.isDirectory) {
                                        val expected = expectedByPath[entry.name]
                                        if (expected != null) {
                                            val actual = CryptoEngine.sha256(zis)
                                            if (actual.equals(expected, ignoreCase = true)) {
                                                foundPaths += entry.name
                                                verifiedCount++
                                            } else {
                                                issues += ManifestIssue("verify", entry.name, tr(R.string.err_mismatch))
                                            }
                                            maybeEmitProgress(BackupPhase.VERIFYING, null, tr(R.string.run_verified, "$verifiedCount/${manifestEntries.size}"))
                                        }
                                    }
                                    zis.closeEntry()
                                    entry = zis.nextEntry
                                }
                            }
                        }
                        val missing = expectedByPath.keys - foundPaths
                        missing.forEach { m ->
                            issues += ManifestIssue("verify", m, tr(R.string.err_not_in_backup))
                        }
                    }
                } else {
                    // BROWSEABLE FOLDER MIRROR (supports incremental unchanged skip + per-file encryption)
                    val reuse = MirrorReuse(sink, deviceFolder)
                    for (item in workItems) {
                        while (pauseRequested.get() && !cancelRequested.get() && isActive) {
                            delay(200)
                        }
                        if (cancelRequested.get() || !isActive) {
                            throw CancellationException(tr(R.string.err_cancelled))
                        }

                        val targetRelName = if (isEncrypted) "${item.relativePath}.stowenc" else item.relativePath
                        val targetPath = "$snapshotBase/$targetRelName"

                        // Exports are written afresh each time; MMS attachments never change.
                        val isStructured = item.source == null && item.category in listOf(
                            BackupCategory.CONTACTS, BackupCategory.SMS, BackupCategory.CALL_LOGS, BackupCategory.CALENDAR
                        )
                        val existing = priorIndex[item.relativePath]
                        val canSkip = request.mode == BackupMode.INCREMENTAL &&
                            !isStructured &&
                            existing != null &&
                            existing.encrypted == isEncrypted &&
                            existing.sizeBytes == item.sizeBytes &&
                            existing.lastModifiedMs == item.lastModifiedMs &&
                            reuse.isStoredOnDestination(existing)

                        if (canSkip) {
                            val prev = existing!!
                            skippedUnchanged++
                            processedFiles++
                            processedBytes += item.sizeBytes
                            val storedRel = if (prev.encrypted) "${prev.relativePath}.stowenc" else prev.relativePath
                            manifestEntries += ManifestEntry(
                                categoryId = item.category.id,
                                relativePath = storedRel,
                                originalPath = item.file.absolutePath,
                                sizeBytes = prev.sizeBytes,
                                lastModifiedMs = prev.lastModifiedMs,
                                sha256 = prev.sha256,
                                encrypted = prev.encrypted,
                                sourceSnapshotId = prev.lastSnapshotId
                            )
                            maybeEmitProgress(BackupPhase.TRANSFERRING, item.category, tr(R.string.run_unchanged, item.file.name))
                            continue
                        }

                        maybeEmitProgress(BackupPhase.TRANSFERRING, item.category, item.file.name)

                        runCatching {
                            var sha = ""
                            sink.writeFile(targetPath) { out ->
                                val counter = CountingOutputStream(out)
                                item.open().use { input ->
                                    val result = if (isEncrypted && passphrase != null) {
                                        CryptoEngine.encryptStreamAndHashPlaintext(input, counter, passphrase) { delta ->
                                            processedBytes += delta
                                            transferredBytes += delta
                                            maybeEmitProgress(BackupPhase.TRANSFERRING, item.category, item.file.name)
                                        }
                                    } else {
                                        CryptoEngine.copyAndHash(input, counter) { delta ->
                                            processedBytes += delta
                                            transferredBytes += delta
                                            maybeEmitProgress(BackupPhase.TRANSFERRING, item.category, item.file.name)
                                        }
                                    }
                                    sha = result.second
                                }
                                archivedBytes += counter.bytesWritten
                            }

                            if (request.verifySha256) {
                                maybeEmitProgress(BackupPhase.VERIFYING, item.category, tr(R.string.run_verifying, item.file.name))
                                val readBack = sink.readFile(targetPath)
                                    ?: throw IllegalStateException(tr(R.string.err_missing_after_copy))
                                val verifiedSha = readBack.use { stream ->
                                    if (isEncrypted && passphrase != null) {
                                        CryptoEngine.decryptStreamAndHash(stream, NullOutputStream, passphrase).second
                                    } else {
                                        CryptoEngine.sha256(stream)
                                    }
                                }
                                if (!verifiedSha.equals(sha, ignoreCase = true)) {
                                    throw IllegalStateException(tr(R.string.err_mismatch))
                                }
                                verifiedCount++
                            }

                            copiedFiles++
                            manifestEntries += ManifestEntry(
                                categoryId = item.category.id,
                                relativePath = targetRelName,
                                originalPath = item.file.absolutePath,
                                sizeBytes = item.sizeBytes,
                                lastModifiedMs = item.lastModifiedMs,
                                sha256 = sha,
                                encrypted = isEncrypted
                            )
                            val indexRow = IndexedFileEntity(
                                destinationId = request.destination.id,
                                categoryId = item.category.id,
                                relativePath = item.relativePath,
                                originalPath = item.file.absolutePath,
                                sizeBytes = item.sizeBytes,
                                lastModifiedMs = item.lastModifiedMs,
                                sha256 = sha,
                                lastSnapshotId = snapshotId,
                                encrypted = isEncrypted
                            )
                            newIndexRows += indexRow
                            // Persist checkpoint immediately per file so an unplugged USB/SD/SMB resumes cleanly
                            database.indexedFileDao().upsert(indexRow)
                        }.onFailure { err ->
                            issues += ManifestIssue(
                                categoryId = item.category.id,
                                path = item.relativePath,
                                reason = err.message ?: tr(R.string.err_file_failed)
                            )
                        }
                        processedFiles++
                    }
                }

                // 4. Write archival manifest.json receipt beside the snapshot
                val origSum = manifestEntries.sumOf { it.sizeBytes }
                if (archivedBytes <= 0L) archivedBytes = origSum
                val rootDigest = CryptoEngine.computeRootDigest(manifestEntries.map { "${it.relativePath}:${it.sha256}" })
                val finalStatus = if (issues.isEmpty()) RunStatus.VERIFIED else RunStatus.PARTIAL

                val manifest = BackupManifest(
                    snapshotId = snapshotId,
                    deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                    androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                    createdAtEpochMs = startedAt,
                    destinationName = request.destination.name,
                    format = request.format.name,
                    mode = request.recordedMode,
                    encrypted = isEncrypted,
                    totalFiles = manifestEntries.size,
                    totalBytes = origSum,
                    archivedBytes = archivedBytes,
                    archiveFileName = archiveFileName,
                    compressionMode = request.compressionMode.name,
                    copiedFiles = copiedFiles,
                    unchangedFiles = skippedUnchanged,
                    failedFiles = issues.size,
                    verifiedSha256 = request.verifySha256 && issues.isEmpty(),
                    rootDigestSha256 = rootDigest,
                    categories = request.categories.map { it.id },
                    entries = manifestEntries,
                    issues = issues
                )

                val manifestBytes = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)
                sink.writeFile("$snapshotBase/manifest.json") { it.write(manifestBytes) }

                val updatedFree = sink.getFreeAndTotalBytes()
                database.destinationDao().updateStats(
                    id = request.destination.id,
                    timestampMs = System.currentTimeMillis(),
                    freeBytes = updatedFree?.first,
                    totalBytes = updatedFree?.second
                )

                if (newIndexRows.isNotEmpty()) {
                    database.indexedFileDao().upsertAll(newIndexRows)
                }

                val finishedAt = System.currentTimeMillis()
                val elapsedSec = ((finishedAt - startedAt).coerceAtLeast(1000L)) / 1000L
                val avgSpeed = transferredBytes / elapsedSec
                val savedPct = CompressionPolicy.percentSaved(origSum, archivedBytes)
                val summaryNote = buildString {
                    if (issues.isEmpty()) append(tr(R.string.run_all_ok))
                    else append(tr(R.string.run_issues, Formatters.count(issues.size)))
                    if (request.selection.isOneTime) append(" · " + tr(R.string.run_one_time))
                    else if (leftOut > 0) append(" · " + trn(R.plurals.inventory_left_out, leftOut, Formatters.count(leftOut)))
                    if (isCompressed && savedPct > 0) {
                        append(" · ${Formatters.bytes(origSum)} → ${Formatters.bytes(archivedBytes)} (" + tr(R.string.saved_percent, "$savedPct%") + ")")
                    }
                }

                val run = BackupRunEntity(
                    id = jobId,
                    snapshotId = snapshotId,
                    direction = RunDirection.BACKUP.name,
                    destinationId = request.destination.id,
                    destinationName = request.destination.name,
                    destinationType = request.destination.type.name,
                    format = if (isCompressed) {
                        if (isEncrypted) "COMPRESSED_ENCRYPTED" else "COMPRESSED_ZIP"
                    } else request.format.name,
                    mode = request.recordedMode,
                    status = finalStatus.name,
                    startedAtMs = startedAt,
                    finishedAtMs = finishedAt,
                    totalFiles = manifestEntries.size,
                    copiedFiles = copiedFiles,
                    skippedUnchangedFiles = skippedUnchanged,
                    failedFiles = issues.size,
                    totalBytes = origSum,
                    archivedBytes = archivedBytes,
                    transferredBytes = transferredBytes,
                    avgBytesPerSec = avgSpeed,
                    verifiedSha256 = request.verifySha256,
                    rootDigestSha256 = rootDigest,
                    categoriesCsv = request.categories.joinToString(",") { it.id },
                    notes = summaryNote
                )
                database.backupRunDao().insert(run)
                if (issues.isNotEmpty()) {
                    database.backupRunDao().insertIssues(
                        issues.map { BackupIssueEntity(runId = jobId, categoryId = it.categoryId, path = it.path, reason = it.reason) }
                    )
                }

                emit(
                    ActiveTransferState(
                        jobId = jobId,
                        direction = RunDirection.BACKUP,
                        destinationName = request.destination.name,
                        phase = BackupPhase.COMPLETED,
                        currentItemLabel = summaryNote,
                        processedFiles = processedFiles,
                        totalFiles = totalFiles,
                        skippedUnchangedFiles = skippedUnchanged,
                        processedBytes = totalBytes,
                        totalBytes = totalBytes,
                        speedBytesPerSec = avgSpeed,
                        etaSeconds = 0L,
                        verifiedFiles = verifiedCount,
                        failedFiles = issues.size,
                        manifestDigest = rootDigest,
                        startedAtMs = startedAt
                    )
                )
                return@withContext run
            }
        } catch (ce: CancellationException) {
            val run = persistTerminalRun(
                jobId, snapshotId, request, RunStatus.CANCELLED, startedAt,
                manifestEntries.size, copiedFiles, skippedUnchanged, issues.size,
                processedBytes, archivedBytes, transferredBytes, tr(R.string.err_cancelled), issues
            )
            emit(_transferState.value.copy(phase = BackupPhase.CANCELLED, errorSummary = tr(R.string.err_cancelled)))
            return@withContext run
        } catch (t: Throwable) {
            val msg = t.message ?: tr(R.string.err_backup_failed)
            val run = persistTerminalRun(
                jobId, snapshotId, request, RunStatus.FAILED, startedAt,
                manifestEntries.size, copiedFiles, skippedUnchanged, issues.size + 1,
                processedBytes, archivedBytes, transferredBytes, msg, issues
            )
            emit(_transferState.value.copy(phase = BackupPhase.FAILED, errorSummary = msg))
            return@withContext run
        } finally {
            stagingDir.deleteRecursively()
            passphrase?.fill('\u0000')
        }
    }

    private fun exportStructuredItems(
        categories: List<BackupCategory>,
        perms: dev.stow.backup.data.model.PermissionOverview,
        stagingDir: File,
        workItems: MutableList<ScannedFileItem>,
        issues: MutableList<ManifestIssue>
    ) {
        if (BackupCategory.CONTACTS in categories) {
            if (perms.hasContacts) {
                runCatching {
                    val vcf = File(stagingDir, "contacts.vcf")
                    exporter.exportContactsVcf(vcf)
                    workItems += ScannedFileItem(BackupCategory.CONTACTS, vcf, "${BackupCategory.CONTACTS.folderName}/contacts.vcf", vcf.length(), vcf.lastModified())
                }.onFailure { issues += ManifestIssue(BackupCategory.CONTACTS.id, "Contacts/contacts.vcf", it.message ?: tr(R.string.err_file_failed)) }
            } else {
                issues += ManifestIssue(BackupCategory.CONTACTS.id, "Contacts", tr(R.string.err_no_permission))
            }
        }
        if (BackupCategory.SMS in categories) {
            if (perms.hasSms) {
                runCatching {
                    val jsonF = File(stagingDir, "sms_messages.json")
                    val xmlF = File(stagingDir, "sms_messages.xml")
                    exporter.exportSms(jsonF, xmlF)
                    workItems += ScannedFileItem(BackupCategory.SMS, jsonF, "${BackupCategory.SMS.folderName}/sms_messages.json", jsonF.length(), jsonF.lastModified())
                    workItems += ScannedFileItem(BackupCategory.SMS, xmlF, "${BackupCategory.SMS.folderName}/sms_messages.xml", xmlF.length(), xmlF.lastModified())
                }.onFailure { issues += ManifestIssue(BackupCategory.SMS.id, "Messages", it.message ?: tr(R.string.err_file_failed)) }
                runCatching {
                    val mms = File(stagingDir, "mms_messages.json")
                    val attachments = exporter.exportMms(mms) { path ->
                        issues += ManifestIssue(BackupCategory.SMS.id, path, tr(R.string.err_file_failed))
                    }
                    workItems += ScannedFileItem(BackupCategory.SMS, mms, "${BackupCategory.SMS.folderName}/mms_messages.json", mms.length(), mms.lastModified())
                    workItems += attachments
                }.onFailure { issues += ManifestIssue(BackupCategory.SMS.id, "Messages/MMS", tr(R.string.err_file_failed)) }
            } else {
                issues += ManifestIssue(BackupCategory.SMS.id, "Messages", tr(R.string.err_no_permission))
            }
        }
        if (BackupCategory.CALL_LOGS in categories) {
            if (perms.hasCallLogs) {
                runCatching {
                    val jsonF = File(stagingDir, "call_logs.json")
                    val csvF = File(stagingDir, "call_logs.csv")
                    exporter.exportCallLogs(jsonF, csvF)
                    workItems += ScannedFileItem(BackupCategory.CALL_LOGS, jsonF, "${BackupCategory.CALL_LOGS.folderName}/call_logs.json", jsonF.length(), jsonF.lastModified())
                    workItems += ScannedFileItem(BackupCategory.CALL_LOGS, csvF, "${BackupCategory.CALL_LOGS.folderName}/call_logs.csv", csvF.length(), csvF.lastModified())
                }.onFailure { issues += ManifestIssue(BackupCategory.CALL_LOGS.id, "CallLogs", it.message ?: tr(R.string.err_file_failed)) }
            } else {
                issues += ManifestIssue(BackupCategory.CALL_LOGS.id, "CallLogs", tr(R.string.err_no_permission))
            }
        }
        if (BackupCategory.CALENDAR in categories) {
            if (perms.hasCalendar) {
                runCatching {
                    val ics = File(stagingDir, "calendar.ics")
                    exporter.exportCalendarIcs(ics)
                    workItems += ScannedFileItem(BackupCategory.CALENDAR, ics, "${BackupCategory.CALENDAR.folderName}/calendar.ics", ics.length(), ics.lastModified())
                }.onFailure { issues += ManifestIssue(BackupCategory.CALENDAR.id, "Calendar/calendar.ics", it.message ?: tr(R.string.err_file_failed)) }
            } else {
                issues += ManifestIssue(BackupCategory.CALENDAR.id, "Calendar", tr(R.string.err_no_permission))
            }
        }
        if (BackupCategory.APPS in categories) {
            runCatching {
                val inv = File(stagingDir, "installed_apps.json")
                exporter.exportInstalledAppsInventory(inv)
                workItems += ScannedFileItem(BackupCategory.APPS, inv, "${BackupCategory.APPS.folderName}/installed_apps.json", inv.length(), inv.lastModified())
            }
        }
    }

    private suspend fun persistTerminalRun(
        jobId: String,
        snapshotId: String,
        request: BackupRequest,
        status: RunStatus,
        startedAt: Long,
        totalFiles: Int,
        copiedFiles: Int,
        skipped: Int,
        failedFiles: Int,
        totalBytes: Long,
        archivedBytes: Long,
        transferredBytes: Long,
        note: String?,
        issues: List<ManifestIssue>
    ): BackupRunEntity {
        val finishedAt = System.currentTimeMillis()
        val elapsedSec = ((finishedAt - startedAt).coerceAtLeast(1000L)) / 1000L
        val run = BackupRunEntity(
            id = jobId,
            snapshotId = snapshotId,
            direction = RunDirection.BACKUP.name,
            destinationId = request.destination.id,
            destinationName = request.destination.name,
            destinationType = request.destination.type.name,
            format = request.format.name,
            mode = request.recordedMode,
            status = status.name,
            startedAtMs = startedAt,
            finishedAtMs = finishedAt,
            totalFiles = totalFiles,
            copiedFiles = copiedFiles,
            skippedUnchangedFiles = skipped,
            failedFiles = failedFiles,
            totalBytes = totalBytes,
            archivedBytes = archivedBytes,
            transferredBytes = transferredBytes,
            avgBytesPerSec = transferredBytes / elapsedSec,
            verifiedSha256 = false,
            rootDigestSha256 = "",
            categoriesCsv = request.categories.joinToString(",") { it.id },
            notes = note
        )
        database.backupRunDao().insert(run)
        if (issues.isNotEmpty()) {
            database.backupRunDao().insertIssues(
                issues.map { BackupIssueEntity(runId = jobId, categoryId = it.categoryId, path = it.path, reason = it.reason) }
            )
        }
        return run
    }

    private fun sanitizeSegment(input: String): String =
        input.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_").take(48).ifBlank { "AndroidDevice" }
}

private class CountingOutputStream(out: OutputStream) : FilterOutputStream(out) {
    var bytesWritten: Long = 0L
        private set

    override fun write(b: Int) {
        out.write(b)
        bytesWritten++
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
        bytesWritten += len
    }
}

private object NullOutputStream : OutputStream() {
    override fun write(b: Int) {}
    override fun write(b: ByteArray, off: Int, len: Int) {}
}

