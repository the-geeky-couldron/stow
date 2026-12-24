package dev.stow.backup.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.IOException
import java.io.InputStream

/**
 * Runs against real servers when these are set, and is skipped otherwise:
 * `STOW_TEST_SMB=port:share:user:password`, `STOW_TEST_SFTP=port:/path:user:password` (on 127.0.0.1).
 */
class RemoteSinkTest {

    @Test
    fun smb() {
        val (port, share, user, pass) = config("STOW_TEST_SMB")
        SmbDestinationSink("smb", "127.0.0.1", port.toInt(), share, "base", user, pass).use(::exercise)
    }

    @Test
    fun sftp() {
        val (port, path, user, pass) = config("STOW_TEST_SFTP")
        SftpDestinationSink("sftp", "127.0.0.1", port.toInt(), "$path/base", user, pass).use(::exercise)
    }

    private fun config(name: String): List<String> {
        val value = System.getenv(name)
        assumeTrue("$name is not set", !value.isNullOrBlank())
        return value.orEmpty().split(':')
    }

    private fun exercise(sink: BackupSink) {
        val dir = "StowBackups/Pixel/snap"
        // Larger than the test JVM's whole heap, so buffering the file would fail.
        val size = Runtime.getRuntime().maxMemory() + 64L * 1024 * 1024
        val block = ByteArray(1024 * 1024) { it.toByte() }
        sink.writeFile("$dir/big.zip") { out ->
            var left = size
            while (left > 0) {
                val n = minOf(left, block.size.toLong()).toInt()
                out.write(block, 0, n)
                left -= n
            }
        }
        sink.writeFile("$dir/Documents/sub/ünï.txt") { it.write("hi".toByteArray()) }
        sink.writeFile("$dir/manifest.json") { it.write(MANIFEST.toByteArray()) }

        assertEquals(size, sink.readFile("$dir/big.zip")!!.use(::drain))
        // The connection must still work after a stream was closed half-way.
        sink.readFile("$dir/big.zip")!!.use { it.read(ByteArray(10)) }
        assertEquals("hi", sink.readFile("$dir/Documents/sub/ünï.txt")!!.use { it.readBytes().decodeToString() })
        assertNull(sink.readFile("$dir/missing"))

        val children = sink.listChildren(dir).associateBy { it.name }
        assertEquals(setOf("big.zip", "Documents", "manifest.json"), children.keys)
        assertEquals(size, children.getValue("big.zip").sizeBytes)
        assertTrue(children.getValue("Documents").isDirectory)
        assertTrue(runCatching { sink.listChildren("StowBackups/none") }.isFailure)

        SnapshotCleanup(sink).delete(dir)
        assertFalse(sink.exists("$dir/manifest.json"))
        assertTrue(sink.listChildren("StowBackups/Pixel").isEmpty())
    }

    private fun drain(input: InputStream): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return total
            if (n == 0) throw IOException("empty read")
            total += n
        }
    }

    private companion object {
        const val MANIFEST = """{"snapshotId":"snap","deviceModel":"Pixel","androidVersion":"15",
            "createdAtEpochMs":1,"destinationName":"d","format":"MIRROR","mode":"INCREMENTAL","encrypted":false,
            "totalFiles":0,"totalBytes":0,"copiedFiles":0,"unchangedFiles":0,"failedFiles":0,
            "verifiedSha256":true,"rootDigestSha256":"","categories":[],"entries":[]}"""
    }
}
