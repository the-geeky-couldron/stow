package dev.stow.backup.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

class UpdateCheckerTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun versionComparison_detectsNewerReleasesAccurately() {
        assertEquals("1.1.0", UpdateChecker.normalizeVersion("v1.1.0"))
        assertEquals("2.0.1", UpdateChecker.normalizeVersion("V2.0.1-beta"))

        assertTrue(UpdateChecker.isNewerVersion("1.0.0", "1.1.0"))
        assertTrue(UpdateChecker.isNewerVersion("1.1.0", "1.1.1"))
        assertTrue(UpdateChecker.isNewerVersion("1.9.9", "2.0.0"))
        assertTrue(UpdateChecker.isNewerVersion("1.1.0", "v1.10.0"))

        assertFalse(UpdateChecker.isNewerVersion("1.1.0", "1.1.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.2.0", "1.1.9"))
        assertFalse(UpdateChecker.isNewerVersion("2.0.0", "1.9.9"))
    }

    private val release = javaClass.getResource("/release-1.1.2.json")!!.readText()

    @Test
    fun realRelease_givesTheSignedApkAndItsChecksum() {
        val update = UpdateChecker.parseRelease(release, "1.1.1")!!
        assertEquals("Stow-Android-v1.1.2.apk", update.apkFileName)
        assertEquals("f987bc77a160aa0b96ec69b690e2f7f06e3306513ca350ec3ca70b2e3f2ee93b", update.apkSha256)
        assertNull(UpdateChecker.parseRelease(release, "1.1.2"))
        assertNull(UpdateChecker.parseRelease(release, "1.2.0"))
    }

    @Test
    fun prereleasesAreIgnored_andUnsignedApksAreNeverOffered() {
        assertNull(UpdateChecker.parseRelease(release.replace("\"prerelease\":false", "\"prerelease\":true"), "1.0.0"))
        val unsigned = UpdateChecker.parseRelease(release.replace("Stow-Android-v", "Stow-unsigned-v"), "1.0.0")!!
        assertNull(unsigned.apkDownloadUrl)
    }

    @Test
    fun betaUsers_areOfferedTheFinalVersion() {
        assertTrue(UpdateChecker.isNewerVersion("1.2.0-beta.1", "v1.2.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.2.0", "v1.2.0-beta.1"))
        assertFalse(UpdateChecker.isNewerVersion("1.2.0-beta.1", "v1.1.9"))
    }

    @Test
    fun checksums_areReadFromBothSources() {
        val sha = "a".repeat(64)
        assertEquals(sha, VerifiedDownload.parseDigest("sha256:$sha"))
        assertNull(VerifiedDownload.parseDigest("sha512:$sha"))
        assertNull(VerifiedDownload.parseDigest(null))
        val sums = "${"b".repeat(64)}  Stow.apk.zsync\n$sha  Stow.apk\n"
        assertEquals(sha, VerifiedDownload.findInSums(sums, "Stow.apk"))
        assertNull(VerifiedDownload.findInSums(sums, "Other.apk"))
    }

    @Test
    fun download_isKeptOnlyWhenItMatches() {
        val data = ByteArray(200_000) { it.toByte() }
        val sha = CryptoEngine.sha256(data)
        val dest = File(folder.root, "Stow.apk")

        assertThrows(ChecksumMismatchException::class.java) {
            VerifiedDownload.save(data.inputStream(), dest, data.size.toLong(), "0".repeat(64))
        }
        assertThrows(ChecksumMismatchException::class.java) {
            VerifiedDownload.save((data + data).inputStream(), dest, data.size.toLong(), sha)
        }
        assertThrows(IOException::class.java) {
            VerifiedDownload.save(data.copyOf(10).inputStream(), dest, data.size.toLong(), sha)
        }
        assertThrows(CancellationException::class.java) {
            VerifiedDownload.save(data.inputStream(), dest, data.size.toLong(), sha) { throw CancellationException() }
        }
        assertEquals(emptyList<String>(), folder.root.list()!!.toList())

        VerifiedDownload.save(data.inputStream(), dest, data.size.toLong(), sha)
        assertTrue(VerifiedDownload.matches(dest, sha))
        assertEquals(listOf("Stow.apk"), folder.root.list()!!.toList())
    }
}
