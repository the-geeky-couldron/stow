package dev.stow.backup.engine

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import dev.stow.backup.data.model.BackupDestination
import dev.stow.backup.data.model.DestinationType
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.EnumSet
import java.util.Properties
import java.util.concurrent.TimeUnit

data class StoredItem(val name: String, val isDirectory: Boolean, val sizeBytes: Long)

interface BackupSink : Closeable {
    val label: String
    fun writeFile(relativePath: String, writer: (OutputStream) -> Unit)
    fun readFile(relativePath: String): InputStream?
    fun exists(relativePath: String): Boolean
    fun listSnapshots(deviceFolder: String): List<String>
    fun listAllManifestPaths(): List<String>

    /** Everything directly inside [relativeDir]. Throws when the folder is missing or cannot be read. */
    fun listChildren(relativeDir: String): List<StoredItem>

    /** Deletes a file, or a folder with everything in it. Throws when that fails. */
    fun delete(relativePath: String)
    fun getFreeAndTotalBytes(): Pair<Long, Long>? = null
    override fun close() {}
}

object BackupSinkFactory {
    fun open(context: Context, destination: BackupDestination): BackupSink {
        return when (destination.type) {
            DestinationType.USB_OTG, DestinationType.MICRO_SD -> {
                val uriStr = destination.treeUri ?: throw IOException("No storage folder linked for ${destination.name}.")
                SafDocumentSink(context, Uri.parse(uriStr), destination.name)
            }
            DestinationType.COMPUTER_SMB -> {
                SmbDestinationSink(
                    label = destination.name,
                    host = destination.host.orEmpty(),
                    port = destination.port ?: 445,
                    shareName = destination.shareName.orEmpty(),
                    basePath = destination.remotePath.ifBlank { "StowBackups" },
                    username = destination.username.orEmpty(),
                    password = destination.password.orEmpty()
                )
            }
            DestinationType.COMPUTER_SFTP -> {
                SftpDestinationSink(
                    label = destination.name,
                    host = destination.host.orEmpty(),
                    port = destination.port ?: 22,
                    basePath = destination.remotePath.ifBlank { "StowBackups" },
                    username = destination.username.orEmpty(),
                    password = destination.password.orEmpty()
                )
            }
            DestinationType.COMPUTER_WIFI -> {
                val staging = File(context.getExternalFilesDir(null) ?: context.filesDir, "WiFiStaging")
                staging.mkdirs()
                LocalDirectorySink(staging, destination.name)
            }
        }
    }

    fun testNetworkConnection(destination: BackupDestination): Result<String> {
        return runCatching {
            when (destination.type) {
                DestinationType.COMPUTER_SMB -> {
                    SmbDestinationSink(
                        label = destination.name,
                        host = destination.host.orEmpty(),
                        port = destination.port ?: 445,
                        shareName = destination.shareName.orEmpty(),
                        basePath = destination.remotePath.ifBlank { "StowBackups" },
                        username = destination.username.orEmpty(),
                        password = destination.password.orEmpty()
                    ).use { sink ->
                        val info = sink.getFreeAndTotalBytes()
                        if (info != null) "Connected · ${dev.stow.backup.util.Formatters.bytes(info.first)} available"
                        else "Connected to SMB share ${destination.shareName}"
                    }
                }
                DestinationType.COMPUTER_SFTP -> {
                    SftpDestinationSink(
                        label = destination.name,
                        host = destination.host.orEmpty(),
                        port = destination.port ?: 22,
                        basePath = destination.remotePath.ifBlank { "StowBackups" },
                        username = destination.username.orEmpty(),
                        password = destination.password.orEmpty()
                    ).use {
                        "Connected to SFTP host ${destination.host}"
                    }
                }
                else -> "Local volume"
            }
        }
    }
}

/**
 * Storage Access Framework sink for USB-OTG drives and microSD cards.
 * Caches resolved DocumentFile directories so multi-thousand-file trees stay fast.
 */
class SafDocumentSink(
    private val context: Context,
    private val treeUri: Uri,
    override val label: String
) : BackupSink {

    private val rootDoc: DocumentFile = DocumentFile.fromTreeUri(context, treeUri)
        ?: throw IOException("Cannot access linked USB/SD folder. Please reconnect and grant access.")
    private val dirCache = mutableMapOf<String, DocumentFile>()

    init {
        if (!rootDoc.exists() || !rootDoc.canWrite()) {
            throw IOException("Linked folder '$label' is unavailable or read-only.")
        }
        dirCache[""] = rootDoc
    }

    override fun writeFile(relativePath: String, writer: (OutputStream) -> Unit) {
        val clean = normalizePath(relativePath)
        val segments = clean.split("/").filter { it.isNotBlank() }
        if (segments.isEmpty()) throw IOException("Empty relative path")
        val fileName = segments.last()
        val parentDir = ensureDirectory(segments.dropLast(1))
        val existing = parentDir.findFile(fileName)
        val target = existing ?: parentDir.createFile("application/octet-stream", fileName)
            ?: throw IOException("Could not create '$fileName' on $label")
        val out = context.contentResolver.openOutputStream(target.uri, "wt")
            ?: throw IOException("Could not open output stream for '$fileName'")
        out.use { writer(it) }
    }

    override fun readFile(relativePath: String): InputStream? {
        val doc = findFile(relativePath) ?: return null
        return context.contentResolver.openInputStream(doc.uri)
    }

    override fun exists(relativePath: String): Boolean = findFile(relativePath) != null

    override fun listSnapshots(deviceFolder: String): List<String> {
        val base = findDir(listOf("StowBackups", deviceFolder)) ?: return emptyList()
        return base.listFiles()
            .filter { it.isDirectory && it.findFile("manifest.json") != null }
            .mapNotNull { it.name }
            .sortedDescending()
    }

    override fun listAllManifestPaths(): List<String> {
        val results = mutableListOf<String>()
        val stowRoot = rootDoc.findFile("StowBackups")
        if (stowRoot != null && stowRoot.isDirectory) {
            for (deviceDir in stowRoot.listFiles()) {
                if (!deviceDir.isDirectory) continue
                val devName = deviceDir.name ?: continue
                if (deviceDir.findFile("manifest.json") != null) {
                    results += "StowBackups/$devName/manifest.json"
                }
                for (snapDir in deviceDir.listFiles()) {
                    if (snapDir.isDirectory && snapDir.findFile("manifest.json") != null) {
                        val snapName = snapDir.name ?: continue
                        results += "StowBackups/$devName/$snapName/manifest.json"
                    }
                }
            }
        }
        if (rootDoc.findFile("manifest.json") != null) {
            results += "manifest.json"
        }
        return results
    }

    override fun getFreeAndTotalBytes(): Pair<Long, Long>? {
        return runCatching {
            val pfd = context.contentResolver.openFileDescriptor(rootDoc.uri, "r")
            pfd?.use {
                val stat = android.system.Os.fstatvfs(it.fileDescriptor)
                (stat.f_bavail * stat.f_frsize) to (stat.f_blocks * stat.f_frsize)
            }
        }.getOrNull()
    }

    override fun listChildren(relativeDir: String): List<StoredItem> {
        val dir = findDir(normalizePath(relativeDir).split("/").filter { it.isNotBlank() })
            ?: throw IOException("Folder not found: $relativeDir")
        // A single query for the whole folder; DocumentFile would issue one per file and attribute.
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(
            dir.uri, DocumentsContract.getDocumentId(dir.uri)
        )
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val items = mutableListOf<StoredItem>()
        val cursor = context.contentResolver.query(children, projection, null, null, null)
            ?: throw IOException("Could not read $relativeDir on $label")
        cursor.use {
            while (it.moveToNext()) {
                items += StoredItem(
                    name = it.getString(0) ?: continue,
                    isDirectory = it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR,
                    sizeBytes = if (it.isNull(1)) -1L else it.getLong(1)
                )
            }
        }
        return items
    }

    override fun delete(relativePath: String) {
        val doc = findFile(relativePath) ?: return
        dirCache.keys.removeAll { it == relativePath || it.startsWith("$relativePath/") }
        if (!doc.delete()) throw IOException("Could not delete $relativePath on $label")
    }

    private fun ensureDirectory(segments: List<String>): DocumentFile {
        var current = rootDoc
        val keyBuilder = StringBuilder()
        for (seg in segments) {
            if (keyBuilder.isNotEmpty()) keyBuilder.append('/')
            keyBuilder.append(seg)
            val key = keyBuilder.toString()
            val cached = dirCache[key]
            current = if (cached != null && cached.exists()) {
                cached
            } else {
                val found = current.findFile(seg)?.takeIf { it.isDirectory }
                    ?: current.createDirectory(seg)
                    ?: throw IOException("Unable to create folder '$seg' on $label")
                dirCache[key] = found
                found
            }
        }
        return current
    }

    private fun findDir(segments: List<String>): DocumentFile? {
        var current: DocumentFile = rootDoc
        for (seg in segments) {
            current = current.findFile(seg)?.takeIf { it.isDirectory } ?: return null
        }
        return current
    }

    private fun findFile(relativePath: String): DocumentFile? {
        val segments = normalizePath(relativePath).split("/").filter { it.isNotBlank() }
        if (segments.isEmpty()) return null
        val parent = findDir(segments.dropLast(1)) ?: return null
        return parent.findFile(segments.last())
    }
}

/**
 * SMB2/3 sink for backing up directly to macOS File Sharing, Windows SMB shares, or Linux Samba.
 */
class SmbDestinationSink(
    override val label: String,
    host: String,
    port: Int = 445,
    shareName: String,
    private val basePath: String = "StowBackups",
    username: String = "",
    password: String = ""
) : BackupSink {

    private val client: SMBClient
    private val connection: Connection
    private val session: Session
    private val share: DiskShare

    init {
        require(host.isNotBlank()) { "Computer IP or hostname is required." }
        require(shareName.isNotBlank()) { "SMB shared folder name is required." }
        val config = SmbConfig.builder()
            .withTimeout(30, TimeUnit.SECONDS)
            .withSoTimeout(60, TimeUnit.SECONDS)
            .build()
        client = SMBClient(config)
        connection = client.connect(host.trim(), port)
        val auth = if (username.isBlank()) AuthenticationContext.guest()
        else AuthenticationContext(username.trim(), password.toCharArray(), "")
        session = connection.authenticate(auth)
        share = session.connectShare(shareName.trim()) as? DiskShare
            ?: throw IOException("SMB share '$shareName' is not a writable disk share.")
        ensureRemoteDirs(toSmbPath(basePath))
    }

    override fun writeFile(relativePath: String, writer: (OutputStream) -> Unit) {
        val fullPath = joinSmbPath(relativePath)
        val parent = fullPath.substringBeforeLast('\\', "")
        if (parent.isNotBlank()) ensureRemoteDirs(parent)
        val smbFile = share.openFile(
            fullPath,
            EnumSet.of(AccessMask.GENERIC_WRITE, AccessMask.GENERIC_READ),
            EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OVERWRITE_IF,
            EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
        )
        smbFile.use { f ->
            f.outputStream.use { writer(it) }
        }
    }

    override fun readFile(relativePath: String): InputStream? {
        val fullPath = joinSmbPath(relativePath)
        if (!share.fileExists(fullPath)) return null
        val smbFile = share.openFile(
            fullPath,
            EnumSet.of(AccessMask.GENERIC_READ),
            null,
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            null
        )
        // Streamed, never buffered whole: archives are routinely larger than the app's heap.
        return OwnedInputStream(smbFile.inputStream) { smbFile.close() }
    }

    override fun exists(relativePath: String): Boolean = share.fileExists(joinSmbPath(relativePath))

    override fun listSnapshots(deviceFolder: String): List<String> {
        val dir = toSmbPath("$basePath/StowBackups/$deviceFolder")
        if (!share.folderExists(dir)) return emptyList()
        return share.list(dir)
            .map { it.fileName }
            .filter { it != "." && it != ".." && share.fileExists("$dir\\$it\\manifest.json") }
            .sortedDescending()
    }

    override fun listAllManifestPaths(): List<String> {
        val results = mutableListOf<String>()
        val stowRoot = joinSmbPath("StowBackups")
        if (!share.folderExists(stowRoot)) return results
        for (dev in share.list(stowRoot)) {
            if (dev.fileName == "." || dev.fileName == "..") continue
            val devPath = "$stowRoot\\${dev.fileName}"
            if (!share.folderExists(devPath)) continue
            for (snap in share.list(devPath)) {
                if (snap.fileName == "." || snap.fileName == "..") continue
                val mPath = "$devPath\\${snap.fileName}\\manifest.json"
                if (share.fileExists(mPath)) {
                    results += "StowBackups/${dev.fileName}/${snap.fileName}/manifest.json"
                }
            }
        }
        return results
    }

    override fun listChildren(relativeDir: String): List<StoredItem> =
        share.list(joinSmbPath(relativeDir))
            .filter { it.fileName != "." && it.fileName != ".." }
            .map {
                val isDir = it.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
                StoredItem(it.fileName, isDir, it.endOfFile)
            }

    override fun delete(relativePath: String) {
        val path = joinSmbPath(relativePath)
        if (share.folderExists(path)) share.rmdir(path, true) else share.rm(path)
    }

    override fun getFreeAndTotalBytes(): Pair<Long, Long>? {
        return runCatching {
            val info = share.shareInformation
            info.callerFreeSpace to info.totalSpace
        }.getOrNull()
    }

    private fun joinSmbPath(relativePath: String): String {
        val cleanBase = basePath.trim('/', '\\')
        val cleanRel = normalizePath(relativePath)
        return toSmbPath(if (cleanBase.isEmpty()) cleanRel else "$cleanBase/$cleanRel")
    }

    private fun toSmbPath(path: String): String =
        path.replace('/', '\\').trim('\\')

    private fun ensureRemoteDirs(smbDir: String) {
        val parts = smbDir.split('\\').filter { it.isNotBlank() }
        val sb = StringBuilder()
        for (p in parts) {
            if (sb.isNotEmpty()) sb.append('\\')
            sb.append(p)
            val current = sb.toString()
            if (!share.folderExists(current)) {
                share.mkdir(current)
            }
        }
    }

    override fun close() {
        runCatching { share.close() }
        runCatching { session.close() }
        runCatching { connection.close() }
        runCatching { client.close() }
    }
}

/**
 * SFTP sink using JSch for direct encrypted backup to macOS/Linux/Windows SSH servers.
 */
class SftpDestinationSink(
    override val label: String,
    host: String,
    port: Int = 22,
    private val basePath: String = "StowBackups",
    username: String,
    password: String
) : BackupSink {

    private val session: com.jcraft.jsch.Session
    private val sftp: ChannelSftp

    init {
        require(host.isNotBlank()) { "Computer IP or hostname is required." }
        require(username.isNotBlank()) { "SSH username is required." }
        val jsch = JSch()
        session = jsch.getSession(username.trim(), host.trim(), port)
        session.setPassword(password)
        val config = Properties().apply {
            put("StrictHostKeyChecking", "no")
        }
        session.setConfig(config)
        session.connect(20_000)
        sftp = (session.openChannel("sftp") as ChannelSftp).apply {
            connect(20_000)
        }
        ensureRemoteDirs(basePath.trim('/'))
    }

    override fun writeFile(relativePath: String, writer: (OutputStream) -> Unit) {
        val full = joinRemote(relativePath)
        val parent = full.substringBeforeLast('/', "")
        if (parent.isNotBlank()) ensureRemoteDirs(parent)
        sftp.put(full).use { writer(it) }
    }

    override fun readFile(relativePath: String): InputStream? {
        val full = joinRemote(relativePath)
        return runCatching { sftp.get(full) }.getOrNull()
    }

    override fun exists(relativePath: String): Boolean {
        return runCatching { sftp.lstat(joinRemote(relativePath)); true }.getOrDefault(false)
    }

    override fun listSnapshots(deviceFolder: String): List<String> {
        val dir = joinRemote("StowBackups/$deviceFolder")
        return runCatching {
            @Suppress("UNCHECKED_CAST")
            val entries = sftp.ls(dir) as VectorCompat
            entries.mapNotNull { entry ->
                val name = entry.filename
                if (name == "." || name == "..") null
                else if (exists("StowBackups/$deviceFolder/$name/manifest.json")) name else null
            }.sortedDescending()
        }.getOrDefault(emptyList())
    }

    override fun listAllManifestPaths(): List<String> {
        val results = mutableListOf<String>()
        val root = joinRemote("StowBackups")
        runCatching {
            @Suppress("UNCHECKED_CAST")
            val devs = sftp.ls(root) as VectorCompat
            for (dev in devs) {
                val devName = dev.filename
                if (devName == "." || devName == ".." || !dev.attrs.isDir) continue
                @Suppress("UNCHECKED_CAST")
                val snaps = sftp.ls("$root/$devName") as VectorCompat
                for (snap in snaps) {
                    val snapName = snap.filename
                    if (snapName == "." || snapName == ".." || !snap.attrs.isDir) continue
                    val rel = "StowBackups/$devName/$snapName/manifest.json"
                    if (exists(rel)) results += rel
                }
            }
        }
        return results
    }

    override fun listChildren(relativeDir: String): List<StoredItem> {
        @Suppress("UNCHECKED_CAST")
        return (sftp.ls(joinRemote(relativeDir)) as VectorCompat)
            .filter { it.filename != "." && it.filename != ".." }
            .map { StoredItem(it.filename, it.attrs.isDir, it.attrs.size) }
    }

    override fun delete(relativePath: String) {
        val path = joinRemote(relativePath)
        // lstat, so a symbolic link is removed itself and never followed.
        if (!sftp.lstat(path).isDir) return sftp.rm(path)
        listChildren(relativePath).forEach { delete("$relativePath/${it.name}") }
        sftp.rmdir(path)
    }

    private fun joinRemote(relativePath: String): String {
        val cleanBase = basePath.trimEnd('/')
        val cleanRel = normalizePath(relativePath)
        return if (cleanBase.isEmpty()) cleanRel else "$cleanBase/$cleanRel"
    }

    private fun ensureRemoteDirs(path: String) {
        val absolute = path.startsWith("/")
        val parts = path.split('/').filter { it.isNotBlank() }
        val sb = StringBuilder(if (absolute) "/" else "")
        for (p in parts) {
            if (sb.isNotEmpty() && sb.last() != '/') sb.append('/')
            sb.append(p)
            val current = sb.toString()
            runCatching { sftp.lstat(current) }.onFailure {
                runCatching { sftp.mkdir(current) }
            }
        }
    }

    override fun close() {
        runCatching { sftp.disconnect() }
        runCatching { session.disconnect() }
    }
}

private typealias VectorCompat = java.util.Vector<ChannelSftp.LsEntry>

/**
 * Local filesystem sink used for Wi-Fi staging and unit tests.
 */
class LocalDirectorySink(
    private val rootDir: File,
    override val label: String
) : BackupSink {

    init {
        rootDir.mkdirs()
    }

    override fun writeFile(relativePath: String, writer: (OutputStream) -> Unit) {
        val target = File(rootDir, normalizePath(relativePath))
        target.parentFile?.mkdirs()
        FileOutputStream(target).use { writer(it) }
    }

    override fun readFile(relativePath: String): InputStream? {
        val target = File(rootDir, normalizePath(relativePath))
        return if (target.exists() && target.isFile) FileInputStream(target) else null
    }

    override fun exists(relativePath: String): Boolean =
        File(rootDir, normalizePath(relativePath)).exists()

    override fun listSnapshots(deviceFolder: String): List<String> {
        val dir = File(rootDir, "StowBackups/$deviceFolder")
        return dir.listFiles()
            ?.filter { it.isDirectory && File(it, "manifest.json").exists() }
            ?.map { it.name }
            ?.sortedDescending()
            .orEmpty()
    }

    override fun listAllManifestPaths(): List<String> {
        val results = mutableListOf<String>()
        val stow = File(rootDir, "StowBackups")
        if (stow.exists()) {
            stow.listFiles()?.filter { it.isDirectory }?.forEach { dev ->
                dev.listFiles()?.filter { it.isDirectory && File(it, "manifest.json").exists() }?.forEach { snap ->
                    results += "StowBackups/${dev.name}/${snap.name}/manifest.json"
                }
            }
        }
        return results
    }

    override fun listChildren(relativeDir: String): List<StoredItem> =
        File(rootDir, normalizePath(relativeDir)).listFiles()
            ?.map { StoredItem(it.name, it.isDirectory, it.length()) }
            ?: throw IOException("Could not read $relativeDir")

    override fun delete(relativePath: String) {
        val target = File(rootDir, normalizePath(relativePath))
        if (!target.deleteRecursively()) throw IOException("Could not delete $relativePath")
    }
}

/** Closes the remote handle behind a stream together with the stream itself. */
private class OwnedInputStream(input: InputStream, private val onClose: () -> Unit) : FilterInputStream(input) {
    override fun read(b: ByteArray, off: Int, len: Int): Int = `in`.read(b, off, len)

    override fun close() {
        try {
            super.close()
        } finally {
            onClose()
        }
    }
}

private fun normalizePath(path: String): String =
    path.replace('\\', '/').trimStart('/').replace(Regex("/+"), "/")
