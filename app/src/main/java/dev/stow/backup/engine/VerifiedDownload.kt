package dev.stow.backup.engine

import dev.stow.backup.R
import dev.stow.backup.util.tr
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

class ChecksumMismatchException : IOException("The download does not match its published checksum.")

/** Saves a download under its final name only once its size and SHA-256 are proven right. */
object VerifiedDownload {

    fun save(
        input: InputStream,
        dest: File,
        expectedBytes: Long,
        expectedSha256: String,
        onProgress: (Long) -> Unit = {}
    ): File {
        val part = File(dest.path + ".part")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            part.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    // Stop early instead of filling the phone when a server sends too much.
                    if (expectedBytes in 1 until total) throw ChecksumMismatchException()
                    out.write(buffer, 0, n)
                    digest.update(buffer, 0, n)
                    onProgress(total)
                }
            }
            if (expectedBytes > 0 && total < expectedBytes) throw IOException(tr(R.string.err_cut_off))
            if (!hex(digest).equals(expectedSha256, ignoreCase = true)) throw ChecksumMismatchException()
            dest.delete()
            if (!part.renameTo(dest)) throw IOException(tr(R.string.err_save_download))
            return dest
        } finally {
            part.delete()
        }
    }

    fun matches(file: File, expectedSha256: String): Boolean =
        file.isFile && file.inputStream().use { CryptoEngine.sha256(it) }.equals(expectedSha256, ignoreCase = true)

    /** Reads GitHub's `sha256:<hex>` asset digest. */
    fun parseDigest(digest: String?): String? =
        digest?.trim()?.lowercase()?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.takeIf(::isSha256)

    /** Finds [fileName] in the text of a `SHA256SUMS.txt`. */
    fun findInSums(sums: String, fileName: String): String? = sums.lineSequence()
        .map { it.trim().split(Regex("\\s+"), limit = 2) }
        .firstOrNull { it.size == 2 && it[1].removePrefix("*") == fileName }
        ?.first()?.lowercase()?.takeIf(::isSha256)

    private fun isSha256(text: String) = text.length == 64 && text.all { it in '0'..'9' || it in 'a'..'f' }

    private fun hex(digest: MessageDigest) = digest.digest().joinToString("") { "%02x".format(it) }
}

