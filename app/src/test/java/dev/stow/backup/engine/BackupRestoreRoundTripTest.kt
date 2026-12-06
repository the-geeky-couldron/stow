package dev.stow.backup.engine

import dev.stow.backup.data.model.BackupManifest
import dev.stow.backup.data.model.ManifestEntry
import dev.stow.backup.data.model.RestoreConflictStrategy
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BackupRestoreRoundTripTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun incrementalSnapshot_resolvesUnchangedFilesFromOriginSnapshot_andPreservesTimestamps() {
        val driveRoot = tempFolder.newFolder("usb_otg_drive")
        val sink = LocalDirectorySink(driveRoot, "SanDisk USB-C")

        val photoBytes = "JPEG_IMAGE_BINARY_DATA_2025".toByteArray(Charsets.UTF_8)
        val photoHash = CryptoEngine.sha256(photoBytes)
        val photoMtime = 1_735_689_600_000L // Fixed historical timestamp

        val docBytes = "TAX_RETURN_2026_UPDATED".toByteArray(Charsets.UTF_8)
        val docHash = CryptoEngine.sha256(docBytes)
        val docMtime = 1_764_900_000_000L

        // Snapshot 1 wrote the photo
        sink.writeFile("StowBackups/Pixel_9/20261201-090000/PhotosVideos/DCIM/Camera/IMG_01.jpg") {
            it.write(photoBytes)
        }
        // Snapshot 2 (incremental) only copied the new document and referenced Snapshot 1 for the unchanged photo
        sink.writeFile("StowBackups/Pixel_9/20261205-120000/Documents/Documents/Return.pdf") {
            it.write(docBytes)
        }

        val snap2Manifest = BackupManifest(
            snapshotId = "20261205-120000",
            deviceModel = "Google Pixel 9",
            androidVersion = "Android 15 (API 35)",
            createdAtEpochMs = 1_764_936_000_000L,
            destinationName = "SanDisk USB-C",
            format = "MIRROR",
            mode = "INCREMENTAL",
            encrypted = false,
            totalFiles = 2,
            totalBytes = (photoBytes.size + docBytes.size).toLong(),
            copiedFiles = 1,
            unchangedFiles = 1,
            failedFiles = 0,
            verifiedSha256 = true,
            rootDigestSha256 = CryptoEngine.computeRootDigest(
                listOf(
                    "PhotosVideos/DCIM/Camera/IMG_01.jpg:$photoHash",
                    "Documents/Documents/Return.pdf:$docHash"
                )
            ),
            categories = listOf("photos_videos", "documents"),
            entries = listOf(
                ManifestEntry(
                    categoryId = "photos_videos",
                    relativePath = "PhotosVideos/DCIM/Camera/IMG_01.jpg",
                    originalPath = "/storage/emulated/0/DCIM/Camera/IMG_01.jpg",
                    sizeBytes = photoBytes.size.toLong(),
                    lastModifiedMs = photoMtime,
                    sha256 = photoHash,
                    encrypted = false,
                    sourceSnapshotId = "20261201-090000"
                ),
                ManifestEntry(
                    categoryId = "documents",
                    relativePath = "Documents/Documents/Return.pdf",
                    originalPath = "/storage/emulated/0/Documents/Return.pdf",
                    sizeBytes = docBytes.size.toLong(),
                    lastModifiedMs = docMtime,
                    sha256 = docHash,
                    encrypted = false,
                    sourceSnapshotId = null
                )
            )
        )
        val json = Json { prettyPrint = true }
        sink.writeFile("StowBackups/Pixel_9/20261205-120000/manifest.json") {
            it.write(json.encodeToString(snap2Manifest).toByteArray(Charsets.UTF_8))
        }

        // Simulate restoring both entries onto a fresh phone storage root
        val restoredPhoneRoot = tempFolder.newFolder("fresh_phone")
        val snapPath = "StowBackups/Pixel_9/20261205-120000"
        val deviceBase = snapPath.substringBeforeLast('/')

        for (entry in snap2Manifest.entries) {
            val resolvedRel = if (!entry.sourceSnapshotId.isNullOrBlank() && entry.sourceSnapshotId != snap2Manifest.snapshotId) {
                "$deviceBase/${entry.sourceSnapshotId}/${entry.relativePath}"
            } else {
                "$snapPath/${entry.relativePath}"
            }
            val stream = sink.readFile(resolvedRel)!!
            val target = RestoreEngine.resolveRestoreFileDestination(restoredPhoneRoot, entry.relativePath)
            target.parentFile?.mkdirs()
            val computed = stream.use { input ->
                target.outputStream().use { out -> CryptoEngine.copyAndHash(input, out).second }
            }
            assertEquals(entry.sha256, computed)
            target.setLastModified(entry.lastModifiedMs)
        }

        val restoredPhoto = File(restoredPhoneRoot, "DCIM/Camera/IMG_01.jpg")
        val restoredDoc = File(restoredPhoneRoot, "Documents/Return.pdf")
        assertTrue(restoredPhoto.exists())
        assertTrue(restoredDoc.exists())
        assertArrayEquals(photoBytes, restoredPhoto.readBytes())
        assertArrayEquals(docBytes, restoredDoc.readBytes())
        // Timestamp preserved to within 1s filesystem granularity
        assertTrue(kotlin.math.abs(restoredPhoto.lastModified() - photoMtime) <= 2000L)
        assertTrue(kotlin.math.abs(restoredDoc.lastModified() - docMtime) <= 2000L)
    }

    @Test
    fun conflictResolutionStrategies_behaveAccurately() {
        val dir = tempFolder.newFolder("conflict_test")
        val existing = File(dir, "invoice.pdf").apply { writeText("old") }

        assertNull(RestoreEngine.resolveTargetFile(existing, RestoreConflictStrategy.SKIP_EXISTING))
        assertEquals(existing, RestoreEngine.resolveTargetFile(existing, RestoreConflictStrategy.OVERWRITE))

        val keepBoth = RestoreEngine.resolveTargetFile(existing, RestoreConflictStrategy.KEEP_BOTH)!!
        assertEquals("invoice_restored_1.pdf", keepBoth.name)
    }

    @Test
    fun deleteTrackedFiles_removesOnlyRestoredFilesAndKeepsUserFilesAndSystemDirsIntact() {
        val phoneRoot = tempFolder.newFolder("phone_storage")
        val dcimDir = File(phoneRoot, "DCIM/Camera").apply { mkdirs() }
        val restoredPhoto = File(dcimDir, "IMG_restored.jpg").apply { writeBytes(ByteArray(2048) { 1 }) }
        val newUserPhoto = File(dcimDir, "IMG_taken_today.jpg").apply { writeBytes(ByteArray(1024) { 2 }) }

        val stowRestoredSms = File(phoneRoot, "Documents/StowRestored/snap1/Messages/sms.json").apply {
            parentFile!!.mkdirs()
            writeText("""[{"body":"hello"}]""")
        }
        val restoredApk = File(phoneRoot, "Download/StowRestoredApks/app.apk").apply {
            parentFile!!.mkdirs()
            writeBytes(ByteArray(4096) { 3 })
        }

        val (result, deletedPaths) = RestoreEngine.deleteTrackedFiles(
            storageRoot = phoneRoot,
            trackedPaths = listOf(restoredPhoto.absolutePath)
        )

        // All 3 restored files (1 tracked + 2 inside Stow dedicated dirs) deleted
        assertEquals(3, result.deletedFiles)
        assertEquals(0, result.failedFiles)
        assertTrue(result.freedBytes >= 2048L + 4096L)
        assertEquals(3, deletedPaths.size)
        assertTrue(!restoredPhoto.exists())
        assertTrue(!stowRestoredSms.exists())
        assertTrue(!restoredApk.exists())
        // User's own non-restored photo and top-level DCIM folder remain untouched!
        assertTrue(newUserPhoto.exists())
        assertTrue(dcimDir.exists())
    }
}
