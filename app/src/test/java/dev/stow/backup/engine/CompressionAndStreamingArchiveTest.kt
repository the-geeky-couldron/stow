package dev.stow.backup.engine

import dev.stow.backup.data.model.CompressionMode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class CompressionAndStreamingArchiveTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun smartCompressionPolicy_deflatesDocsAndStoresAlreadyCompressedMedia() {
        // Compressible formats -> DEFLATE
        assertTrue(CompressionPolicy.shouldDeflate("contacts.vcf", CompressionMode.SMART_AUTO))
        assertTrue(CompressionPolicy.shouldDeflate("sms_messages.json", CompressionMode.SMART_AUTO))
        assertTrue(CompressionPolicy.shouldDeflate("calendar.ics", CompressionMode.SMART_AUTO))
        assertTrue(CompressionPolicy.shouldDeflate("Return_2026.pdf", CompressionMode.SMART_AUTO))
        assertTrue(CompressionPolicy.shouldDeflate("notes.txt", CompressionMode.SMART_AUTO))
        assertTrue(CompressionPolicy.shouldDeflate("voice.wav", CompressionMode.SMART_AUTO))

        // Already-compressed media/archives -> STORED passthrough
        assertFalse(CompressionPolicy.shouldDeflate("IMG_001.jpg", CompressionMode.SMART_AUTO))
        assertFalse(CompressionPolicy.shouldDeflate("IMG_002.HEIC", CompressionMode.SMART_AUTO))
        assertFalse(CompressionPolicy.shouldDeflate("VID_003.mp4", CompressionMode.SMART_AUTO))
        assertFalse(CompressionPolicy.shouldDeflate("song.m4a", CompressionMode.SMART_AUTO))
        assertFalse(CompressionPolicy.shouldDeflate("signal.apk", CompressionMode.SMART_AUTO))
        assertFalse(CompressionPolicy.shouldDeflate("archive.zip", CompressionMode.SMART_AUTO))

        // FORCE_ALL deflates everything
        assertTrue(CompressionPolicy.shouldDeflate("IMG_001.jpg", CompressionMode.FORCE_ALL))
        assertTrue(CompressionPolicy.shouldDeflate("VID_003.mp4", CompressionMode.FORCE_ALL))
    }

    @Test
    fun zeroStagingSmartZip_compressesDocsStreamsMediaAndVerifiesSha256() {
        val docText = "BEGIN:VCARD\nVERSION:3.0\nFN:Archival Contact Entry\nTEL:+15550199\nEND:VCARD\n".repeat(400)
        val docFile = tempFolder.newFile("contacts.vcf").apply { writeText(docText, Charsets.UTF_8) }
        val photoBytes = ByteArray(16_384) { (it * 31 % 251).toByte() }
        val photoFile = tempFolder.newFile("IMG_2026.jpg").apply { writeBytes(photoBytes) }

        val destOut = ByteArrayOutputStream()
        val hashes = mutableMapOf<String, String>()

        ZipOutputStream(destOut).use { zos ->
            CompressionPolicy.configureZipStream(zos)
            val (_, docSha) = CompressionPolicy.streamFileIntoZip(zos, "Contacts/contacts.vcf", docFile, CompressionMode.SMART_AUTO)
            val (_, imgSha) = CompressionPolicy.streamFileIntoZip(zos, "PhotosVideos/DCIM/IMG_2026.jpg", photoFile, CompressionMode.SMART_AUTO)
            hashes["Contacts/contacts.vcf"] = docSha
            hashes["PhotosVideos/DCIM/IMG_2026.jpg"] = imgSha
        }

        val archiveBytes = destOut.toByteArray()
        val rawTotal = docFile.length() + photoFile.length()
        // Archive must be significantly smaller than raw inputs thanks to DEFLATE on contacts.vcf
        assertTrue("Expected smart ZIP (${archiveBytes.size}) < raw ($rawTotal)", archiveBytes.size < rawTotal)
        assertTrue(CompressionPolicy.percentSaved(rawTotal, archiveBytes.size.toLong()) >= 40)

        // Verify streaming read-back: check compression methods and byte-for-byte SHA-256
        val readMethods = mutableMapOf<String, Int>()
        val readBackBytes = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(archiveBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                readMethods[entry.name] = entry.method
                val baos = ByteArrayOutputStream()
                val (_, sha) = CryptoEngine.copyAndHash(zis, baos)
                assertEquals(hashes[entry.name], sha)
                readBackBytes[entry.name] = baos.toByteArray()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        assertEquals(ZipEntry.DEFLATED, readMethods["Contacts/contacts.vcf"])
        assertEquals(ZipEntry.STORED, readMethods["PhotosVideos/DCIM/IMG_2026.jpg"])
        assertArrayEquals(docText.toByteArray(Charsets.UTF_8), readBackBytes["Contacts/contacts.vcf"])
        assertArrayEquals(photoBytes, readBackBytes["PhotosVideos/DCIM/IMG_2026.jpg"])
    }

    @Test
    fun zeroStagingEncryptedCompressedArchive_roundTripsAndRejectsWrongPassphrase() {
        val sampleFile = tempFolder.newFile("notes.json").apply {
            writeText("""{"backup":"zero-staging-encrypted-zip","entries":[1,2,3]}""".repeat(120))
        }
        val passphrase = "macbook-usb-vault-pass".toCharArray()
        val encryptedStreamOut = ByteArrayOutputStream()

        var originalSha = ""
        CryptoEngine.wrapEncryptingOutputStream(encryptedStreamOut, passphrase).use { encOut ->
            ZipOutputStream(encOut).use { zos ->
                CompressionPolicy.configureZipStream(zos)
                originalSha = CompressionPolicy.streamFileIntoZip(zos, "Documents/notes.json", sampleFile, CompressionMode.SMART_AUTO).second
            }
        }
        val encryptedArchive = encryptedStreamOut.toByteArray()
        assertTrue(encryptedArchive.size < sampleFile.length())

        // Decrypt & stream-extract directly with zero staging
        var extracted: ByteArray? = null
        CryptoEngine.wrapDecryptingInputStream(ByteArrayInputStream(encryptedArchive), passphrase).use { decIn ->
            ZipInputStream(decIn).use { zis ->
                val entry = zis.nextEntry!!
                assertEquals("Documents/notes.json", entry.name)
                val out = ByteArrayOutputStream()
                val (_, sha) = CryptoEngine.copyAndHash(zis, out)
                assertEquals(originalSha, sha)
                extracted = out.toByteArray()
            }
        }
        assertArrayEquals(sampleFile.readBytes(), extracted)

        // Wrong passphrase must fail authentication
        var failed = false
        try {
            CryptoEngine.wrapDecryptingInputStream(ByteArrayInputStream(encryptedArchive), "wrong-pass".toCharArray()).use { decIn ->
                decIn.readBytes()
            }
        } catch (_: IOException) {
            failed = true
        }
        assertTrue("Wrong passphrase should fail AES-GCM authentication", failed)
    }
}
