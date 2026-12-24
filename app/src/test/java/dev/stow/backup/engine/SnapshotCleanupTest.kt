package dev.stow.backup.engine

import dev.stow.backup.data.model.BackupManifest
import dev.stow.backup.data.model.ManifestEntry
import dev.stow.backup.engine.SnapshotCleanup.Check
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class SnapshotCleanupTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var root: File
    private lateinit var sink: LocalDirectorySink

    @Before
    fun setUp() {
        root = tempFolder.newFolder("drive")
        sink = LocalDirectorySink(root, "USB-C")
    }

    private fun manifest(id: String, vararg sources: String?) = BackupManifest(
        snapshotId = id, deviceModel = "Pixel 9", androidVersion = "15", createdAtEpochMs = 1L,
        destinationName = "USB-C", format = "MIRROR", mode = "INCREMENTAL", encrypted = false,
        totalFiles = sources.size, totalBytes = 0L, copiedFiles = 0, unchangedFiles = 0, failedFiles = 0,
        verifiedSha256 = true, rootDigestSha256 = "", categories = listOf("documents"),
        entries = sources.mapIndexed { i, s ->
            ManifestEntry("documents", "Documents/f$i.txt", "", 10L, 1L, "h", false, s)
        }
    )

    private fun store(id: String, vararg sources: String?) {
        sink.writeFile("StowBackups/Pixel/$id/Documents/f0.txt") { it.write(1) }
        sink.writeFile("StowBackups/Pixel/$id/manifest.json") {
            it.write(Json.encodeToString(manifest(id, *sources)).toByteArray())
        }
    }

    private fun check(id: String) = SnapshotCleanup(sink).check("StowBackups/Pixel/$id")

    @Test
    fun backupNeededByAnotherOne_isNotDeleted() {
        store("a", null)
        store("b", "a", null)
        assertEquals(Check.NeededBy(listOf("b")), check("a"))
        assertThrows(IOException::class.java) { SnapshotCleanup(sink).delete("StowBackups/Pixel/a") }
        assertTrue(sink.exists("StowBackups/Pixel/a/Documents/f0.txt"))
    }

    @Test
    fun unneededBackup_isDeletedCompletely_andOthersStay() {
        store("a", null)
        store("b", "a", null)
        SnapshotCleanup(sink).delete("StowBackups/Pixel/b")
        assertFalse(File(root, "StowBackups/Pixel/b").exists())
        assertTrue(sink.exists("StowBackups/Pixel/a/Documents/f0.txt"))
        assertEquals(Check.Safe, check("a"))
    }

    @Test
    fun unreadableNeighbour_blocksDeletion() {
        store("a", null)
        sink.writeFile("StowBackups/Pixel/b/manifest.json") { it.write("{broken".toByteArray()) }
        assertEquals(Check.Unreadable("b"), check("a"))
    }

    @Test
    fun interruptedBackupWithoutManifest_doesNotBlock_butCannotBeDeletedItself() {
        store("a", null)
        sink.writeFile("StowBackups/Pixel/partial/Documents/x.txt") { it.write(1) }
        assertEquals(Check.Safe, check("a"))
        assertEquals(Check.NotABackup, check("partial"))
    }

    @Test
    fun onlyRealSnapshotFolders_areAccepted() {
        for (bad in listOf("", "StowBackups", "StowBackups/Pixel", "DCIM/Pixel/a", "StowBackups/../a",
            "StowBackups/Pixel/..", "StowBackups/Pixel/a/b", "StowBackups/Pixel/", "StowBackups/Pixel/..\\x")) {
            assertEquals(bad, null, SnapshotCleanup.parse(bad))
        }
        assertEquals("Pixel" to "a", SnapshotCleanup.parse("StowBackups/Pixel/a"))
    }

    @Test
    fun storedBytes_countsOnlyFilesKeptInThisBackup() {
        assertEquals(20L, SnapshotCleanup.storedBytes(manifest("b", "a", null, "b")))
    }
}
