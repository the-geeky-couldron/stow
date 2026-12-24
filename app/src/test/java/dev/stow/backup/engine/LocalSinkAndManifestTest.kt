package dev.stow.backup.engine

import dev.stow.backup.data.model.BackupManifest
import dev.stow.backup.data.model.ManifestEntry
import dev.stow.backup.util.Formatters
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import dev.stow.backup.TestStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalSinkAndManifestTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun localSink_writesReadsAndListsSnapshots() {
        val root = tempFolder.newFolder("usb_drive")
        val sink = LocalDirectorySink(root, "Test USB-C")

        val sampleBytes = "Quarterly tax return PDF bytes".toByteArray(Charsets.UTF_8)
        val hash = CryptoEngine.sha256(sampleBytes)

        sink.writeFile("StowBackups/Pixel_9/20261205-100000/Documents/taxes.pdf") { out ->
            out.write(sampleBytes)
        }
        val manifest = BackupManifest(
            snapshotId = "20261205-100000",
            deviceModel = "Google Pixel 9",
            androidVersion = "Android 15 (API 35)",
            createdAtEpochMs = 1_764_928_800_000L,
            destinationName = "Test USB-C",
            format = "MIRROR",
            mode = "INCREMENTAL",
            encrypted = false,
            totalFiles = 1,
            totalBytes = sampleBytes.size.toLong(),
            copiedFiles = 1,
            unchangedFiles = 0,
            failedFiles = 0,
            verifiedSha256 = true,
            rootDigestSha256 = CryptoEngine.computeRootDigest(listOf("Documents/taxes.pdf:$hash")),
            categories = listOf("documents"),
            entries = listOf(
                ManifestEntry(
                    categoryId = "documents",
                    relativePath = "Documents/taxes.pdf",
                    originalPath = "/storage/emulated/0/Documents/taxes.pdf",
                    sizeBytes = sampleBytes.size.toLong(),
                    lastModifiedMs = 1_764_928_800_000L,
                    sha256 = hash,
                    encrypted = false
                )
            )
        )
        val json = Json { prettyPrint = true }
        sink.writeFile("StowBackups/Pixel_9/20261205-100000/manifest.json") { out ->
            out.write(json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
        }

        assertTrue(sink.exists("StowBackups/Pixel_9/20261205-100000/Documents/taxes.pdf"))
        val manifests = sink.listAllManifestPaths()
        assertEquals(listOf("StowBackups/Pixel_9/20261205-100000/manifest.json"), manifests)

        val readBack = sink.readFile("StowBackups/Pixel_9/20261205-100000/Documents/taxes.pdf")!!.use {
            CryptoEngine.sha256(it)
        }
        assertEquals(hash, readBack)
    }

    @Test
    fun formatters_renderCleanByteAndDigestStrings() {
        TestStrings.useEnglish()
        assertEquals("0 B", Formatters.bytes(0L))
        assertEquals("512 B", Formatters.bytes(512L))
        assertEquals("1.5 KB", Formatters.bytes(1536L))
        assertEquals("2.5 MB", Formatters.bytes((2.5 * 1024 * 1024).toLong()))
        assertEquals("1.50 GB", Formatters.bytes((1.5 * 1024 * 1024 * 1024).toLong()))
        assertEquals("#ABCDEF···7890", Formatters.shortDigest("abcdef1234567890"))
        assertEquals("1m 15s", Formatters.duration(75L))
    }
}
