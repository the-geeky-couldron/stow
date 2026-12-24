package dev.stow.backup.engine

import dev.stow.backup.data.db.IndexedFileEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MirrorReuseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var sink: LocalDirectorySink
    private val content = "photo-bytes".toByteArray()
    private val path = "PhotosVideos/DCIM/Camera/IMG_01.jpg"

    @Before
    fun setUp() {
        sink = LocalDirectorySink(tempFolder.newFolder("drive"), "USB-C")
    }

    private fun indexed(snapshotId: String, encrypted: Boolean = false) = IndexedFileEntity(
        destinationId = "usb",
        categoryId = "photos_videos",
        relativePath = path,
        originalPath = "/storage/emulated/0/DCIM/Camera/IMG_01.jpg",
        sizeBytes = content.size.toLong(),
        lastModifiedMs = 1L,
        sha256 = "abc",
        lastSnapshotId = snapshotId,
        encrypted = encrypted
    )

    private fun store(relativePath: String, bytes: ByteArray = content) =
        sink.writeFile("StowBackups/Pixel_9/$relativePath") { it.write(bytes) }

    @Test
    fun fileStoredOnlyInsideAZipArchive_isNotReused() {
        // Regression: switching from Zip to Mirror used to skip every file the .zip had recorded.
        store("snapZip/Stow-Pixel_9-snapZip.zip")
        store("snapZip/manifest.json")
        assertFalse(MirrorReuse(sink, "Pixel_9").isStoredOnDestination(indexed("snapZip")))
    }

    @Test
    fun looseFileFromEarlierMirror_isReused_evenIfThatRunNeverWroteItsManifest() {
        store("snapMirror/$path")
        assertTrue(MirrorReuse(sink, "Pixel_9").isStoredOnDestination(indexed("snapMirror")))
    }

    @Test
    fun wipedOrTruncatedFile_isNotReused() {
        assertFalse(MirrorReuse(sink, "Pixel_9").isStoredOnDestination(indexed("gone")))
        store("cut/$path", content.copyOf(4))
        assertFalse(MirrorReuse(sink, "Pixel_9").isStoredOnDestination(indexed("cut")))
    }

    @Test
    fun encryptedCopy_isMatchedByItsStoredName() {
        store("enc/$path")
        assertFalse(MirrorReuse(sink, "Pixel_9").isStoredOnDestination(indexed("enc", encrypted = true)))
        store("enc/$path.stowenc", content + ByteArray(44))
        assertTrue(MirrorReuse(sink, "Pixel_9").isStoredOnDestination(indexed("enc", encrypted = true)))
    }
}
