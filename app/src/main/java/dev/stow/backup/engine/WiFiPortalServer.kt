package dev.stow.backup.engine

import android.content.Context
import android.os.Build
import android.text.TextUtils
import android.view.View
import androidx.annotation.StringRes
import androidx.core.text.htmlEncode
import dev.stow.backup.R
import dev.stow.backup.data.model.BackupCategory
import dev.stow.backup.data.model.CompressionMode
import dev.stow.backup.data.model.RestoreConflictStrategy
import dev.stow.backup.data.model.WiFiPortalState
import dev.stow.backup.util.Formatters
import dev.stow.backup.util.Strings
import dev.stow.backup.util.tr
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class PortalSummaryJson(
    val deviceModel: String,
    val androidVersion: String,
    val compressionMode: String,
    val totalFiles: Int,
    val totalBytes: Long,
    val categories: List<PortalCategoryJson>
)

@Serializable
data class PortalCategoryJson(
    val id: String,
    val title: String,
    val fileCount: Int,
    val totalBytes: Long
)

@Serializable
data class PortalRestoreResponseJson(
    val ok: Boolean,
    val summary: String,
    val copiedFiles: Int,
    val skippedFiles: Int,
    val failedFiles: Int,
    val contactsImported: Int,
    val callLogsImported: Int,
    val calendarEventsImported: Int,
    val restoredApks: Int,
    val rootDigestSha256: String
)

@Serializable
data class PortalRestoredFilesJson(
    val fileCount: Int,
    val totalBytes: Long,
    val apkCount: Int
)

@Serializable
data class PortalDeleteRestoredResponseJson(
    val ok: Boolean,
    val deletedFiles: Int,
    val failedFiles: Int,
    val freedBytes: Long,
    val summary: String
)

@Serializable
data class PortalFileManifestItemJson(
    val relativePath: String,
    val categoryId: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long
)

@Serializable
data class PortalFileListResponseJson(
    val deviceModel: String,
    val androidVersion: String,
    val totalFiles: Int,
    val totalBytes: Long,
    val files: List<PortalFileManifestItemJson>
)

@Serializable
data class PortalRestoreCheckItemJson(
    val relativePath: String,
    val sizeBytes: Long
)

@Serializable
data class PortalRestoreCheckRequestJson(
    val conflict: String = "skip",
    val files: List<PortalRestoreCheckItemJson>
)

@Serializable
data class PortalRestoreCheckStatusJson(
    val relativePath: String,
    val state: String,
    val offsetBytes: Long
)

@Serializable
data class PortalRestoreCheckResponseJson(
    val statuses: List<PortalRestoreCheckStatusJson>
)

@Serializable
data class PortalRestoreFinishRequestJson(
    val copiedFiles: Int,
    val skippedFiles: Int,
    val totalBytes: Long,
    val startedAtMs: Long
)

/**
 * Bidirectional zero-staging Computer Link server supporting:
 * 1) Direct USB-C cable via `adb forward tcp:8765 tcp:8765` + Mac/Win/Linux companion (`desktop/stow-bridge.mjs`)
 * 2) Direct USB Tethering network (`rndis` / `ncm` / `usb`)
 * 3) Local Wi-Fi browser portal (Safari/Chrome/Firefox on MacBook, Windows, Linux)
 *
 * Streams smart-compressed ZIP archives directly from phone files into the TCP socket (0 temp phone space)
 * and restores incoming archives directly from the HTTP upload stream into phone storage (0 temp phone space).
 */
class WiFiPortalServer(
    private val context: Context,
    private val scanner: DeviceScanner,
    private val exporter: StructuredDataExporter,
    private val restoreEngine: RestoreEngine
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(WiFiPortalState())
    val state: StateFlow<WiFiPortalState> = _state.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var customFolders: Set<String> = emptySet()
    private var compressionMode: CompressionMode = CompressionMode.SMART_AUTO
    private val sessionFileIndex = ConcurrentHashMap<String, ScannedFileItem>()
    private var sessionStagingDir: File? = null

    fun start(
        preferredPort: Int = 8765,
        customFolderPaths: Set<String> = emptySet(),
        compression: CompressionMode = CompressionMode.SMART_AUTO
    ) {
        if (_state.value.isRunning) {
            customFolders = customFolderPaths
            compressionMode = compression
            return
        }
        customFolders = customFolderPaths
        compressionMode = compression
        val pin = generatePin()
        val ip = detectLocalIpv4() ?: "127.0.0.1"
        val usbIp = detectUsbTetherIpv4()

        val socket = openSocketWithFallback(preferredPort)
        if (socket == null) {
            _state.value = WiFiPortalState(
                isRunning = false,
                errorMessage = tr(R.string.err_port)
            )
            return
        }

        serverSocket = socket
        val boundPort = socket.localPort
        val url = "http://$ip:$boundPort"
        val usbUrl = usbIp?.let { "http://$it:$boundPort" }
        _state.value = WiFiPortalState(
            isRunning = true,
            url = url,
            usbTetherUrl = usbUrl,
            usbAdbCommand = "adb forward tcp:$boundPort tcp:$boundPort",
            pin = pin,
            port = boundPort,
            activeDownloads = 0,
            activeRestores = 0,
            totalRequestsServed = 0,
            errorMessage = null
        )

        acceptJob = scope.launch {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch { handleClient(client) }
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        sessionFileIndex.clear()
        runCatching { sessionStagingDir?.deleteRecursively() }
        sessionStagingDir = null
        _state.value = WiFiPortalState(isRunning = false)
    }

    private fun handleClient(client: Socket) {
        client.use { sock ->
            sock.soTimeout = 120_000
            val bin = BufferedInputStream(sock.getInputStream(), 64 * 1024)
            val requestLine = readAsciiLine(bin) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawTarget = parts[1]

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readAsciiLine(bin) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
            }

            val path = rawTarget.substringBefore('?')
            val query = parseQuery(rawTarget.substringAfter('?', ""))
            val providedPin = query["pin"] ?: headers["x-stow-pin"] ?: ""
            val remoteIp = sock.inetAddress?.hostAddress
            val out = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)

            val expectedPin = _state.value.pin
            _state.value = _state.value.copy(
                totalRequestsServed = _state.value.totalRequestsServed + 1,
                lastClientIp = remoteIp
            )

            if (method == "GET" && (path == "/" || path == "/index.html")) {
                if (providedPin == expectedPin) {
                    sendHtml(out, buildPortalDashboardHtml(expectedPin))
                } else {
                    sendHtml(out, buildPinEntryHtml(invalidPin = providedPin.isNotBlank()))
                }
                return
            }

            if (providedPin != expectedPin) {
                sendJsonError(out, 401, "Unauthorized: invalid PIN")
                return
            }

            when {
                method == "GET" && (path == "/api/summary" || path == "/api/info") -> {
                    val summary = buildPortalSummary()
                    sendJson(out, json.encodeToString(summary))
                }
                method == "GET" && path == "/api/files" -> {
                    handleFileManifestList(query["category"] ?: "all", out)
                }
                method == "GET" && path == "/api/file" -> {
                    handleRangeFileDownload(query["path"].orEmpty(), headers["range"], out)
                }
                method == "POST" && path == "/api/restore/check" -> {
                    handleResumableRestoreCheck(bin, headers, out)
                }
                method == "POST" && path == "/api/restore/file" -> {
                    handleResumableRestoreFile(bin, headers, query, out, remoteIp)
                }
                method == "POST" && path == "/api/restore/finish" -> {
                    handleResumableRestoreFinish(bin, headers, out, remoteIp)
                }
                method == "GET" && path == "/download/all.zip" -> {
                    val mode = query["compression"]?.let { runCatching { CompressionMode.valueOf(it) }.getOrNull() } ?: compressionMode
                    streamBackupZip(out, BackupCategory.entries, "Stow-FullBackup-${Formatters.snapshotId()}.zip", mode)
                }
                method == "GET" && path.startsWith("/download/category/") -> {
                    val catId = path.removePrefix("/download/category/").removeSuffix(".zip")
                    val cat = BackupCategory.fromId(catId)
                    if (cat == null) {
                        sendText(out, 404, "Category not found")
                    } else {
                        val mode = query["compression"]?.let { runCatching { CompressionMode.valueOf(it) }.getOrNull() } ?: compressionMode
                        streamBackupZip(out, listOf(cat), "Stow-${cat.folderName}-${Formatters.snapshotId()}.zip", mode)
                    }
                }
                method == "POST" && path == "/api/restore" -> {
                    handleStreamingRestore(bin, headers, query, out, remoteIp)
                }
                method == "GET" && path == "/api/restored-files" -> {
                    val summary = runBlocking { restoreEngine.getRestoredFilesSummary() }
                    sendJson(
                        out,
                        json.encodeToString(
                            PortalRestoredFilesJson(
                                fileCount = summary.fileCount,
                                totalBytes = summary.totalBytes,
                                apkCount = summary.apkCount
                            )
                        )
                    )
                }
                method == "POST" && path == "/api/restored-files/delete" -> {
                    runCatching {
                        val res = runBlocking { restoreEngine.deleteAllRestoredFiles() }
                        val note = if (res.deletedFiles == 0) {
                            tr(R.string.restored_none)
                        } else {
                            tr(R.string.msg_deleted_restored, Formatters.count(res.deletedFiles), Formatters.bytes(res.freedBytes))
                        }
                        _state.value = _state.value.copy(lastRestoreSummary = note)
                        sendJson(
                            out,
                            json.encodeToString(
                                PortalDeleteRestoredResponseJson(
                                    ok = res.failedFiles == 0,
                                    deletedFiles = res.deletedFiles,
                                    failedFiles = res.failedFiles,
                                    freedBytes = res.freedBytes,
                                    summary = note
                                )
                            )
                        )
                    }.onFailure { err ->
                        sendJsonError(out, 500, err.message ?: tr(R.string.err_delete_restored))
                    }
                }
                else -> sendText(out, 404, "Not found")
            }
        }
    }

    private fun handleFileManifestList(categoryParam: String, out: OutputStream) {
        val categories = if (categoryParam == "all") BackupCategory.entries
        else listOfNotNull(BackupCategory.fromId(categoryParam))
        val staging = sessionStagingDir ?: File(context.cacheDir, "stow_session_exports").also {
            it.mkdirs()
            sessionStagingDir = it
        }
        val perms = scanner.checkPermissions()
        val items = collectPortalFiles(categories, staging, perms)
        sessionFileIndex.clear()
        items.forEach { sessionFileIndex[it.relativePath] = it }

        val resp = PortalFileListResponseJson(
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidVersion = "Android ${Build.VERSION.RELEASE}",
            totalFiles = items.size,
            totalBytes = items.sumOf { it.sizeBytes },
            files = items.map {
                PortalFileManifestItemJson(
                    relativePath = it.relativePath,
                    categoryId = it.category.id,
                    sizeBytes = it.sizeBytes,
                    lastModifiedMs = it.lastModifiedMs
                )
            }
        )
        sendJson(out, json.encodeToString(resp))
    }

    private fun openAt(item: ScannedFileItem, start: Long): InputStream {
        val input = item.open()
        var left = start
        while (left > 0L) {
            val skipped = input.skip(left)
            // skip() may do nothing even when there is more, so a single byte is read to find out.
            if (skipped > 0L) left -= skipped else if (input.read() >= 0) left-- else break
        }
        return input
    }

    private fun handleRangeFileDownload(relativePath: String, rangeHeader: String?, out: OutputStream) {
        val item = sessionFileIndex[relativePath]
        if (item == null || (item.source == null && !item.file.exists())) {
            sendJsonError(out, 404, "File not found in active backup manifest: $relativePath")
            return
        }
        val file = item.file
        val totalLen = if (item.source == null) file.length() else item.sizeBytes
        var startByte = 0L
        var partial = false

        if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=", ignoreCase = true)) {
            val spec = rangeHeader.substringAfter("=").substringBefore(",").trim()
            val parsedStart = spec.substringBefore("-").toLongOrNull()
            if (parsedStart != null && parsedStart in 0..totalLen) {
                startByte = parsedStart
                partial = parsedStart > 0L
            }
        }

        val sendLen = (totalLen - startByte).coerceAtLeast(0L)
        _state.value = _state.value.copy(activeDownloads = _state.value.activeDownloads + 1)
        try {
            val statusLine = if (partial) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
            val hdr = buildString {
                append("$statusLine\r\n")
                append("Content-Type: application/octet-stream\r\n")
                append("Accept-Ranges: bytes\r\n")
                append("Content-Length: $sendLen\r\n")
                append("X-Stow-Total-Size: $totalLen\r\n")
                append("X-Stow-Mtime: ${if (item.source == null) file.lastModified() else item.lastModifiedMs}\r\n")
                if (partial && totalLen > 0L) {
                    append("Content-Range: bytes $startByte-${totalLen - 1}/$totalLen\r\n")
                }
                append("Connection: close\r\n\r\n")
            }
            out.write(hdr.toByteArray(Charsets.UTF_8))
            out.flush()

            if (sendLen > 0L) {
                openAt(item, startByte).use { input ->
                    val buf = ByteArray(64 * 1024)
                    var remaining = sendLen
                    while (remaining > 0L) {
                        val toRead = minOf(buf.size.toLong(), remaining).toInt()
                        val n = input.read(buf, 0, toRead)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        remaining -= n
                    }
                    out.flush()
                }
            }
        } finally {
            _state.value = _state.value.copy(activeDownloads = (_state.value.activeDownloads - 1).coerceAtLeast(0))
        }
    }

    private fun handleResumableRestoreCheck(bin: BufferedInputStream, headers: Map<String, String>, out: OutputStream) {
        val len = headers["content-length"]?.toLongOrNull() ?: 0L
        if (len <= 0L || len > 16 * 1024 * 1024) {
            sendJsonError(out, 400, "Invalid check payload size")
            return
        }
        val body = BoundedInputStream(bin, len).readBytes().toString(Charsets.UTF_8)
        val req = runCatching { json.decodeFromString<PortalRestoreCheckRequestJson>(body) }.getOrNull()
        if (req == null) {
            sendJsonError(out, 400, "Invalid JSON payload")
            return
        }
        val strategy = when (req.conflict.lowercase()) {
            "overwrite" -> RestoreConflictStrategy.OVERWRITE
            "keep-both", "keep_both" -> RestoreConflictStrategy.KEEP_BOTH
            else -> RestoreConflictStrategy.SKIP_EXISTING
        }
        val statuses = req.files.map { f ->
            val (st, off) = restoreEngine.checkResumableFileStatus(f.relativePath, f.sizeBytes, strategy)
            PortalRestoreCheckStatusJson(f.relativePath, st, off)
        }
        sendJson(out, json.encodeToString(PortalRestoreCheckResponseJson(statuses)))
    }

    private fun handleResumableRestoreFile(
        bin: BufferedInputStream,
        headers: Map<String, String>,
        query: Map<String, String>,
        out: OutputStream,
        remoteIp: String?
    ) {
        val chunkLen = headers["content-length"]?.toLongOrNull() ?: -1L
        val relPath = query["path"] ?: headers["x-stow-path"] ?: ""
        if (chunkLen < 0L || relPath.isBlank()) {
            sendJsonError(out, 400, "Missing path or Content-Length")
            return
        }
        val totalSize = (headers["x-stow-total-size"] ?: query["total"])?.toLongOrNull() ?: chunkLen
        val offset = (headers["x-stow-offset"] ?: query["offset"])?.toLongOrNull() ?: 0L
        val mtime = (headers["x-stow-mtime"] ?: query["mtime"])?.toLongOrNull() ?: 0L
        val conflictRaw = (headers["x-stow-conflict"] ?: query["conflict"] ?: "skip").lowercase()
        val strategy = when (conflictRaw) {
            "overwrite" -> RestoreConflictStrategy.OVERWRITE
            "keep-both", "keep_both" -> RestoreConflictStrategy.KEEP_BOTH
            else -> RestoreConflictStrategy.SKIP_EXISTING
        }
        val batchTotalBytes = headers["x-stow-batch-total-bytes"]?.toLongOrNull() ?: 0L
        val batchDoneBytes = headers["x-stow-batch-done-bytes"]?.toLongOrNull() ?: 0L
        val batchTotalFiles = headers["x-stow-batch-total-files"]?.toIntOrNull() ?: 0
        val batchDoneFiles = headers["x-stow-batch-done-files"]?.toIntOrNull() ?: 0
        val batchStartedAt = headers["x-stow-batch-started-at"]?.toLongOrNull() ?: System.currentTimeMillis()
        val sourceLabel = if (remoteIp == "127.0.0.1") "Laptop (USB-C Resumable)" else "Computer (${remoteIp ?: "LAN"})"

        _state.value = _state.value.copy(activeRestores = _state.value.activeRestores + 1)
        try {
            val bounded = BoundedInputStream(bin, chunkLen)
            val written = runBlocking {
                restoreEngine.receiveResumableFile(
                    relativePath = relPath,
                    expectedTotalSize = totalSize,
                    offsetBytes = offset,
                    lastModifiedMs = mtime,
                    conflictStrategy = strategy,
                    sourceLabel = sourceLabel,
                    batchTotalBytes = batchTotalBytes,
                    batchDoneBeforeBytes = batchDoneBytes,
                    batchTotalFiles = batchTotalFiles,
                    batchDoneBeforeFiles = batchDoneFiles,
                    batchStartedAtMs = batchStartedAt,
                    inputStream = bounded
                )
            }
            sendJson(out, """{"ok":true,"writtenBytes":$written}""")
        } catch (t: Throwable) {
            sendJsonError(out, 500, t.message ?: tr(R.string.err_restore_failed))
        } finally {
            _state.value = _state.value.copy(activeRestores = (_state.value.activeRestores - 1).coerceAtLeast(0))
        }
    }

    private fun handleResumableRestoreFinish(
        bin: BufferedInputStream,
        headers: Map<String, String>,
        out: OutputStream,
        remoteIp: String?
    ) {
        val len = headers["content-length"]?.toLongOrNull() ?: 0L
        val body = if (len > 0L) BoundedInputStream(bin, len).readBytes().toString(Charsets.UTF_8) else "{}"
        val req = runCatching { json.decodeFromString<PortalRestoreFinishRequestJson>(body) }
            .getOrDefault(PortalRestoreFinishRequestJson(0, 0, 0L, System.currentTimeMillis()))
        val sourceLabel = if (remoteIp == "127.0.0.1") "Laptop (USB-C Resumable)" else "Computer (${remoteIp ?: "LAN"})"
        val run = runBlocking {
            restoreEngine.finalizeResumableRestore(
                sourceLabel = sourceLabel,
                copiedFiles = req.copiedFiles,
                skippedFiles = req.skippedFiles,
                totalBytes = req.totalBytes,
                startedAtMs = req.startedAtMs
            )
        }
        val summary = run.notes ?: tr(R.string.msg_restore_done)
        _state.value = _state.value.copy(lastRestoreSummary = summary)
        sendJson(out, """{"ok":true,"summary":"${summary.replace("\"", "'")}","copiedFiles":${run.copiedFiles},"skippedFiles":${run.skippedUnchangedFiles}}""")
    }

    private fun handleStreamingRestore(
        bin: BufferedInputStream,
        headers: Map<String, String>,
        query: Map<String, String>,
        out: OutputStream,
        remoteIp: String?
    ) {
        val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
        if (contentLength <= 0L) {
            sendJsonError(out, 400, "Content-Length header is required for streaming restore.")
            return
        }
        val conflictRaw = (query["conflict"] ?: headers["x-stow-conflict"] ?: "skip").lowercase()
        val strategy = when (conflictRaw) {
            "overwrite" -> RestoreConflictStrategy.OVERWRITE
            "keep-both", "keep_both" -> RestoreConflictStrategy.KEEP_BOTH
            else -> RestoreConflictStrategy.SKIP_EXISTING
        }
        val encrypted = (query["encrypted"] ?: headers["x-stow-encrypted"]).equals("true", ignoreCase = true)
        val passphrase = (headers["x-stow-passphrase"] ?: query["passphrase"])?.takeIf { it.isNotEmpty() }?.toCharArray()
        val sourceLabel = if (remoteIp == "127.0.0.1") "MacBook / Laptop (USB-C)" else "Computer (${remoteIp ?: "LAN"})"

        _state.value = _state.value.copy(activeRestores = _state.value.activeRestores + 1)
        try {
            val boundedIn = BoundedInputStream(bin, contentLength)
            val outcome = runBlocking {
                restoreEngine.restoreFromComputerStream(
                    rawStream = boundedIn,
                    sourceLabel = sourceLabel,
                    conflictStrategy = strategy,
                    expectedTotalBytes = contentLength,
                    encrypted = encrypted,
                    passphrase = passphrase
                )
            }
            val resp = PortalRestoreResponseJson(
                ok = outcome.run.failedFiles == 0,
                summary = outcome.run.notes ?: tr(R.string.msg_restore_done),
                copiedFiles = outcome.run.copiedFiles,
                skippedFiles = outcome.run.skippedUnchangedFiles,
                failedFiles = outcome.run.failedFiles,
                contactsImported = outcome.contactsImported,
                callLogsImported = outcome.callLogsImported,
                calendarEventsImported = outcome.calendarEventsImported,
                restoredApks = outcome.restoredApkFiles.size,
                rootDigestSha256 = outcome.run.rootDigestSha256
            )
            _state.value = _state.value.copy(lastRestoreSummary = resp.summary)
            sendJson(out, json.encodeToString(resp))
        } catch (t: Throwable) {
            sendJsonError(out, 500, t.message ?: tr(R.string.err_restore_failed))
        } finally {
            passphrase?.fill('\u0000')
            _state.value = _state.value.copy(activeRestores = (_state.value.activeRestores - 1).coerceAtLeast(0))
        }
    }

    private fun streamBackupZip(
        out: OutputStream,
        categories: List<BackupCategory>,
        filename: String,
        mode: CompressionMode
    ) {
        _state.value = _state.value.copy(activeDownloads = _state.value.activeDownloads + 1)
        val staging = File(context.cacheDir, "portal_export_${System.nanoTime()}").apply { mkdirs() }
        try {
            val header = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: application/zip\r\n")
                append("Content-Disposition: attachment; filename=\"$filename\"\r\n")
                append("X-Stow-Compression: ${mode.name}\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(header.toByteArray(Charsets.UTF_8))
            out.flush()

            val perms = scanner.checkPermissions()
            val files = collectPortalFiles(categories, staging, perms)

            ZipOutputStream(out).use { zos ->
                CompressionPolicy.configureZipStream(zos)
                val manifestLines = StringBuilder().apply {
                    appendLine("Stow Computer Backup Manifest")
                    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
                    appendLine("Compression: ${mode.englishLabel}")
                    appendLine("Exported: ${Formatters.exactTimestamp(System.currentTimeMillis())}")
                    appendLine()
                }

                for (item in files) {
                    runCatching {
                        val (_, sha) = CompressionPolicy.streamFileIntoZip(
                            zos = zos,
                            entryPath = item.relativePath,
                            file = item.file,
                            mode = mode,
                            lastModifiedMs = item.lastModifiedMs,
                            open = item::open
                        )
                        manifestLines.appendLine("$sha  ${item.relativePath}")
                    }
                }

                CompressionPolicy.writeUtf8Entry(zos, "SHA256SUMS.txt", manifestLines.toString())
                zos.flush()
            }
        } finally {
            staging.deleteRecursively()
            _state.value = _state.value.copy(activeDownloads = (_state.value.activeDownloads - 1).coerceAtLeast(0))
        }
    }

    private fun collectPortalFiles(
        categories: List<BackupCategory>,
        staging: File,
        perms: dev.stow.backup.data.model.PermissionOverview
    ): List<ScannedFileItem> {
        val list = mutableListOf<ScannedFileItem>()
        for (cat in categories) {
            when (cat) {
                BackupCategory.CONTACTS -> if (perms.hasContacts) {
                    val f = File(staging, "contacts.vcf")
                    exporter.exportContactsVcf(f)
                    list += ScannedFileItem(cat, f, "Contacts/contacts.vcf", f.length(), f.lastModified())
                }
                BackupCategory.SMS -> if (perms.hasSms) {
                    val jf = File(staging, "sms_messages.json")
                    val xf = File(staging, "sms_messages.xml")
                    exporter.exportSms(jf, xf)
                    list += ScannedFileItem(cat, jf, "Messages/sms_messages.json", jf.length(), jf.lastModified())
                    list += ScannedFileItem(cat, xf, "Messages/sms_messages.xml", xf.length(), xf.lastModified())
                    val problems = mutableListOf<String>()
                    runCatching {
                        val mf = File(staging, "mms_messages.json")
                        val attachments = exporter.exportMms(mf) { problems += it }
                        list += ScannedFileItem(cat, mf, "Messages/mms_messages.json", mf.length(), mf.lastModified())
                        list += attachments
                    }.onFailure { problems += "Messages/MMS" }
                    // The computer has no other way to learn that something is missing.
                    if (problems.isNotEmpty()) {
                        val pf = File(staging, "mms_not_saved.txt")
                        pf.writeText("Stow could not read these from the phone:\n" + problems.joinToString("\n") + "\n")
                        list += ScannedFileItem(cat, pf, "Messages/mms_not_saved.txt", pf.length(), pf.lastModified())
                    }
                }
                BackupCategory.CALL_LOGS -> if (perms.hasCallLogs) {
                    val jf = File(staging, "call_logs.json")
                    val cf = File(staging, "call_logs.csv")
                    exporter.exportCallLogs(jf, cf)
                    list += ScannedFileItem(cat, jf, "CallLogs/call_logs.json", jf.length(), jf.lastModified())
                    list += ScannedFileItem(cat, cf, "CallLogs/call_logs.csv", cf.length(), cf.lastModified())
                }
                BackupCategory.CALENDAR -> if (perms.hasCalendar) {
                    val ics = File(staging, "calendar.ics")
                    exporter.exportCalendarIcs(ics)
                    list += ScannedFileItem(cat, ics, "Calendar/calendar.ics", ics.length(), ics.lastModified())
                }
                BackupCategory.APPS -> {
                    val inv = File(staging, "installed_apps.json")
                    exporter.exportInstalledAppsInventory(inv)
                    list += ScannedFileItem(cat, inv, "Apps/installed_apps.json", inv.length(), inv.lastModified())
                    list += scanner.collectCategoryFiles(cat, customFolders, perms)
                }
                else -> list += scanner.collectCategoryFiles(cat, customFolders, perms)
            }
        }
        return list
    }

    private fun buildPortalSummary(): PortalSummaryJson {
        val perms = scanner.checkPermissions()
        val cats = BackupCategory.entries.map { cat ->
            val files = scanner.collectCategoryFiles(cat, customFolders, perms)
            PortalCategoryJson(
                id = cat.id,
                title = cat.title,
                fileCount = files.size,
                totalBytes = files.sumOf { it.sizeBytes }
            )
        }
        return PortalSummaryJson(
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidVersion = "Android ${Build.VERSION.RELEASE}",
            compressionMode = compressionMode.englishLabel,
            totalFiles = cats.sumOf { it.fileCount },
            totalBytes = cats.sumOf { it.totalBytes },
            categories = cats
        )
    }

    /** Text for the web page, in the phone app's language. */
    private fun html(@StringRes id: Int, vararg args: Any): String = tr(id, *args).htmlEncode()

    /** The same as a JavaScript string. A %s in it is filled in by the page. */
    private fun js(@StringRes id: Int): String = JsonPrimitive(tr(id)).toString().replace("<", "\\u003c")

    private fun buildPinEntryHtml(invalidPin: Boolean): String = """
        <!doctype html><html lang="${Strings.locale.language}" dir="${if (TextUtils.getLayoutDirectionFromLocale(Strings.locale) == View.LAYOUT_DIRECTION_RTL) "rtl" else "ltr"}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>Stow · ${html(R.string.laptop_link)}</title>
        <style>
          body{margin:0;background:#F6F4EE;color:#1A2220;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;display:grid;place-items:center;min-height:100vh;padding:20px}
          .card{background:#FFFDF9;border:1px solid #D6D1C4;border-radius:18px;padding:28px;max-width:400px;width:100%}
          h1{margin:0 0 8px;font-size:24px;color:#165B52} p{margin:0 0 20px;color:#4E5A57;line-height:1.5;font-size:14px}
          input{width:100%;box-sizing:border-box;padding:14px;font-size:20px;letter-spacing:0.25em;text-align:center;font-family:monospace;border:1px solid #C8C2B4;border-radius:12px;background:#F6F4EE;margin-bottom:14px}
          button{width:100%;padding:14px;background:#165B52;color:#fff;border:0;border-radius:12px;font-size:15px;font-weight:600;cursor:pointer}
          .err{color:#B3261E;font-size:13px;margin-bottom:12px}
        </style></head><body><div class="card">
        <h1>${html(R.string.laptop_link)}</h1>
        <p>${html(R.string.portal_enter)}</p>
        ${if (invalidPin) "<div class='err'>${html(R.string.portal_wrong_pin)}</div>" else ""}
        <form method="GET" action="/"><input name="pin" maxlength="6" inputmode="numeric" placeholder="000000" required autofocus /><button type="submit">${html(R.string.portal_unlock)}</button></form>
        </div></body></html>
    """.trimIndent()

    private fun buildPortalDashboardHtml(pin: String): String {
        val summary = buildPortalSummary()
        val rows = summary.categories.joinToString("\n") { c ->
            """<tr>
              <td><strong>${c.title.htmlEncode()}</strong></td>
              <td class="mono">${Formatters.count(c.fileCount)}</td>
              <td class="mono">${Formatters.bytes(c.totalBytes)}</td>
              <td style="text-align:end"><a class="dl" href="/download/category/${c.id}.zip?pin=$pin">${html(R.string.portal_download)}</a></td>
            </tr>"""
        }
        return """
            <!doctype html><html lang="${Strings.locale.language}" dir="${if (TextUtils.getLayoutDirectionFromLocale(Strings.locale) == View.LAYOUT_DIRECTION_RTL) "rtl" else "ltr"}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>Stow — ${summary.deviceModel}</title>
            <style>
              body{margin:0;background:#F6F4EE;color:#1A2220;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;padding:32px 20px}
              .wrap{max-width:760px;margin:0 auto;display:flex;flex-direction:column;gap:20px}
              .hero{background:#165B52;color:#F5FBF9;border-radius:20px;padding:24px 28px;display:flex;justify-content:space-between;align-items:center;gap:16px;flex-wrap:wrap}
              .hero h1{margin:0 0 6px;font-size:26px} .hero p{margin:0;color:#D5EDE8;font-size:14px}
              .btn{background:#FFFDF9;color:#165B52;text-decoration:none;padding:12px 20px;border-radius:999px;font-weight:700;font-size:14px;display:inline-block;border:0;cursor:pointer}
              .btn-pri{background:#165B52;color:#fff}
              .ledger{background:#FFFDF9;border:1px solid #D6D1C4;border-radius:18px;overflow:hidden}
              table{width:100%;border-collapse:collapse}
              th,td{padding:14px 18px;border-bottom:1px solid #ECE8DF;text-align:start;font-size:14px}
              th{background:#F0EDE5;color:#4E5A57;font-size:12px;font-weight:600}
              tr:last-child td{border-bottom:none}
              .mono{direction:ltr;unicode-bidi:isolate;font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-variant-numeric:tabular-nums}
              .dl{color:#165B52;font-weight:600;text-decoration:none}
              .restore-box{padding:20px;display:flex;flex-direction:column;gap:12px}
              .restore-box h2{margin:0;font-size:18px}
              .row{display:flex;gap:10px;flex-wrap:wrap;align-items:center}
              select,input[type=file],input[type=password]{padding:10px 12px;border:1px solid #C8C2B4;border-radius:10px;background:#F6F4EE;font-size:14px}
              #rstatus{font-size:13px;color:#4E5A57}
            </style></head><body><div class="wrap">
            <div class="hero">
              <div><h1>${summary.deviceModel}</h1><p>${summary.androidVersion} · ${compressionMode.label.htmlEncode()}</p></div>
              <a class="btn" href="/download/all.zip?pin=$pin">${html(R.string.portal_download_all)}</a>
            </div>
            <div class="ledger"><table>
              <thead><tr><th>${html(R.string.portal_category)}</th><th>${html(R.string.portal_items)}</th><th>${html(R.string.portal_size)}</th><th></th></tr></thead>
              <tbody>$rows</tbody>
            </table></div>
            <div class="ledger"><div class="restore-box">
              <h2>${html(R.string.portal_restore_title)}</h2>
              <p style="margin:0;font-size:14px;color:#4E5A57">${html(R.string.portal_restore_hint)}</p>
              <div class="row">
                <input id="rfile" type="file" accept=".zip,.enc" />
                <select id="rconflict"><option value="skip">${html(R.string.conflict_skip)}</option><option value="overwrite">${html(R.string.conflict_overwrite)}</option><option value="keep-both">${html(R.string.conflict_both)}</option></select>
                <input id="rpass" type="password" placeholder="${html(R.string.portal_pass)}" />
                <button class="btn btn-pri" id="rbtn" onclick="startRestore()">${html(R.string.portal_restore)}</button>
              </div>
              <div id="rstatus">${html(R.string.phase_ready)}</div>
              <hr style="border:0;border-top:1px solid #ECE8DF;margin:6px 0" />
              <div class="row" style="justify-content:space-between">
                <span style="font-size:13px;color:#4E5A57">${html(R.string.portal_remove_hint)}</span>
                <button class="btn" id="dbtn" style="background:#FCEAE8;color:#B3261E;border:1px solid #B3261E" onclick="deleteRestored()">${html(R.string.restored_delete)}</button>
              </div>
            </div></div>
            </div>
            <script>
            async function deleteRestored() {
              const st = document.getElementById('rstatus');
              const btn = document.getElementById('dbtn');
              try {
                const infoRes = await fetch('/api/restored-files?pin=$pin', { headers: { 'X-Stow-Pin': '$pin' } });
                const info = await infoRes.json();
                if (!info.fileCount) { st.textContent = ${js(R.string.restored_none)}; return; }
                if (!confirm(${js(R.string.portal_confirm)}.replace('%s', () => info.fileCount))) return;
                btn.disabled = true;
                st.textContent = ${js(R.string.restored_deleting)};
                const res = await fetch('/api/restored-files/delete?pin=$pin', { method: 'POST', headers: { 'X-Stow-Pin': '$pin' } });
                const data = await res.json();
                st.textContent = data.summary || data.error;
              } catch (e) { st.textContent = ${js(R.string.msg_delete_failed)}.replace('%s', () => e.message); }
              btn.disabled = false;
            }
            async function startRestore() {
              const f = document.getElementById('rfile').files[0];
              const st = document.getElementById('rstatus');
              if (!f) { st.textContent = ${js(R.string.portal_choose_file)}; return; }
              const conflict = document.getElementById('rconflict').value;
              const pass = document.getElementById('rpass').value;
              const enc = f.name.endsWith('.enc') ? 'true' : 'false';
              st.textContent = ${js(R.string.portal_streaming)}.replace('%s', () => f.name);
              document.getElementById('rbtn').disabled = true;
              try {
                const headers = { 'X-Stow-Pin': '$pin', 'X-Stow-Conflict': conflict, 'X-Stow-Encrypted': enc };
                if (pass) headers['X-Stow-Passphrase'] = pass;
                const res = await fetch('/api/restore?pin=$pin&conflict=' + conflict + '&encrypted=' + enc, { method: 'POST', headers, body: f });
                const data = await res.json();
                st.textContent = data.ok ? (data.summary) : ${js(R.string.portal_finished_error)}.replace('%s', () => (data.error || data.summary));
              } catch (e) { st.textContent = ${js(R.string.portal_transfer_failed)}.replace('%s', () => e.message); }
              document.getElementById('rbtn').disabled = false;
            }
            </script></body></html>
        """.trimIndent()
    }

    private fun readAsciiLine(input: InputStream): String? {
        val baos = ByteArrayOutputStream()
        var b = input.read()
        if (b == -1) return null
        while (b != -1) {
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
            b = input.read()
        }
        return baos.toString(Charsets.UTF_8.name())
    }

    private fun sendHtml(out: OutputStream, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        out.write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(bytes)
        out.flush()
    }

    private fun sendJson(out: OutputStream, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(bytes)
        out.flush()
    }

    private fun sendJsonError(out: OutputStream, status: Int, message: String) {
        val safe = message.replace("\"", "'")
        val bytes = """{"ok":false,"error":"$safe"}""".toByteArray(Charsets.UTF_8)
        out.write("HTTP/1.1 $status Error\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(bytes)
        out.flush()
    }

    private fun sendText(out: OutputStream, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        out.write("HTTP/1.1 $status Error\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(bytes)
        out.flush()
    }

    private fun parseQuery(qs: String): Map<String, String> {
        if (qs.isBlank()) return emptyMap()
        return qs.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null
            else URLDecoder.decode(pair.substring(0, idx), "UTF-8") to URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
        }.toMap()
    }

    private fun openSocketWithFallback(preferredPort: Int): ServerSocket? {
        for (port in listOf(preferredPort, preferredPort + 1, preferredPort + 2, 0)) {
            val s = runCatching { ServerSocket(port) }.getOrNull()
            if (s != null) return s
        }
        return null
    }

    private fun generatePin(): String = (SecureRandom().nextInt(900_000) + 100_000).toString()

    companion object {
        fun detectLocalIpv4(): String? {
            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                interfaces
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.inetAddresses.toList() }
                    .filterIsInstance<Inet4Address>()
                    .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                    ?.hostAddress
            }.getOrNull()
        }

        fun detectUsbTetherIpv4(): String? {
            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                interfaces
                    .filter {
                        it.isUp && !it.isLoopback && (
                            it.name.startsWith("rndis", true) ||
                                it.name.startsWith("ncm", true) ||
                                it.name.startsWith("usb", true)
                            )
                    }
                    .flatMap { it.inetAddresses.toList() }
                    .filterIsInstance<Inet4Address>()
                    .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                    ?.hostAddress
            }.getOrNull()
        }
    }
}

private class BoundedInputStream(
    private val delegate: InputStream,
    private var remaining: Long
) : InputStream() {
    override fun read(): Int {
        if (remaining <= 0L) return -1
        val b = delegate.read()
        if (b != -1) remaining--
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (remaining <= 0L) return -1
        val toRead = minOf(len.toLong(), remaining).toInt()
        val n = delegate.read(b, off, toRead)
        if (n > 0) remaining -= n
        return n
    }
}

