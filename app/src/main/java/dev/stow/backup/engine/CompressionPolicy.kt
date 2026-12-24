package dev.stow.backup.engine

import dev.stow.backup.data.model.CompressionMode
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Smart zero-staging compression engine.
 * Compresses compressible formats (documents, contacts, SMS, logs, text, raw images/audio) with
 * DEFLATE while streaming already-compressed media (JPEG/HEIC/MP4/MP3/APK/ZIP) as STORED entries
 * directly into the destination stream—using zero temporary storage on the phone.
 */
object CompressionPolicy {

    private const val BUFFER_SIZE = 64 * 1024

    private val ALREADY_COMPRESSED_EXTENSIONS = setOf(
        // Photos & raster media
        "jpg", "jpeg", "heic", "heif", "webp", "png", "gif", "avif", "jxl",
        // Video
        "mp4", "m4v", "mov", "mkv", "webm", "3gp", "avi", "flv", "ts",
        // Audio
        "mp3", "m4a", "aac", "ogg", "opus", "flac", "wma",
        // Archives & Android packages
        "apk", "apks", "aab", "xapk", "zip", "gz", "tgz", "bz2", "xz", "7z", "rar", "zst", "lz4", "br"
    )

    fun shouldDeflate(fileName: String, mode: CompressionMode): Boolean {
        if (mode == CompressionMode.FORCE_ALL) return true
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext.isEmpty()) return true
        return ext !in ALREADY_COMPRESSED_EXTENSIONS
    }

    fun configureZipStream(zos: ZipOutputStream) {
        zos.setLevel(Deflater.DEFAULT_COMPRESSION)
    }

    /**
     * Streams [file] directly into [zos] without writing any temp files to phone storage.
     * Returns (originalBytes, sha256Hex).
     */
    fun streamFileIntoZip(
        zos: ZipOutputStream,
        entryPath: String,
        file: File,
        mode: CompressionMode,
        lastModifiedMs: Long = file.lastModified(),
        open: () -> InputStream = { FileInputStream(file) },
        onBytesProcessed: ((Long) -> Unit)? = null
    ): Pair<Long, String> {
        val deflate = shouldDeflate(file.name, mode)
        val entry = ZipEntry(entryPath).apply {
            time = lastModifiedMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        }

        if (deflate) {
            entry.method = ZipEntry.DEFLATED
            zos.putNextEntry(entry)
            val result = open().use { fis ->
                copyAndHashToZip(fis, zos, onBytesProcessed)
            }
            zos.closeEntry()
            return result
        } else {
            // STORED entry requires size + CRC-32 before putNextEntry; compute in RAM (64 KB buffer, 0 disk writes)
            val (size, crc) = computeLengthAndCrc32(open)
            entry.method = ZipEntry.STORED
            entry.size = size
            entry.compressedSize = size
            entry.crc = crc
            zos.putNextEntry(entry)
            val result = open().use { fis ->
                copyAndHashToZip(fis, zos, onBytesProcessed)
            }
            zos.closeEntry()
            return result
        }
    }

    fun writeUtf8Entry(zos: ZipOutputStream, entryPath: String, content: String) {
        val bytes = content.toByteArray(Charsets.UTF_8)
        val entry = ZipEntry(entryPath).apply {
            method = ZipEntry.DEFLATED
            time = System.currentTimeMillis()
        }
        zos.putNextEntry(entry)
        zos.write(bytes)
        zos.closeEntry()
    }

    private fun computeLengthAndCrc32(open: () -> InputStream): Pair<Long, Long> {
        val crc = CRC32()
        val buf = ByteArray(BUFFER_SIZE)
        var total = 0L
        open().use { fis ->
            var read: Int
            while (fis.read(buf).also { read = it } != -1) {
                crc.update(buf, 0, read)
                total += read
            }
        }
        return total to crc.value
    }

    private fun copyAndHashToZip(
        input: InputStream,
        zos: ZipOutputStream,
        onBytesProcessed: ((Long) -> Unit)?
    ): Pair<Long, String> {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(BUFFER_SIZE)
        var total = 0L
        var read: Int
        while (input.read(buf).also { read = it } != -1) {
            zos.write(buf, 0, read)
            digest.update(buf, 0, read)
            total += read
            onBytesProcessed?.invoke(read.toLong())
        }
        val sha = digest.digest().joinToString("") { "%02x".format(it) }
        return total to sha
    }

    fun percentSaved(originalBytes: Long, archivedBytes: Long): Int {
        if (originalBytes <= 0L || archivedBytes <= 0L || archivedBytes >= originalBytes) return 0
        return (((originalBytes - archivedBytes) * 100L) / originalBytes).toInt().coerceIn(0, 99)
    }
}

