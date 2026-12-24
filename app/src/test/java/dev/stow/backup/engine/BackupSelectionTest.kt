package dev.stow.backup.engine

import dev.stow.backup.data.model.BackupCategory
import dev.stow.backup.data.model.ManifestEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BackupSelectionTest {

    private fun scanned(category: BackupCategory, path: String, size: Long = 10, key: String = path) =
        ScannedFileItem(category, File("/x"), path, size, 1L, key)

    private val files = listOf(
        scanned(BackupCategory.PHOTOS_VIDEOS, "PhotosVideos/DCIM/Camera/a.jpg"),
        scanned(BackupCategory.PHOTOS_VIDEOS, "PhotosVideos/DCIM/Camera/b.jpg"),
        scanned(BackupCategory.PHOTOS_VIDEOS, "PhotosVideos/DCIM/Screenshots/s1.png"),
        scanned(BackupCategory.PHOTOS_VIDEOS, "PhotosVideos/DCIM/Screenshots/s2.png"),
        scanned(BackupCategory.DOCUMENTS, "Documents/Download/x.pdf"),
        scanned(BackupCategory.APPS, "Apps/My_App_com.my_co.app.apks/base.apk", 5, "Apps/com.my_co.app"),
        scanned(BackupCategory.APPS, "Apps/My_App_com.my_co.app.apks/split.apk", 7, "Apps/com.my_co.app")
    )
    private val items = PickerTree.fromScan(files)
    private val all = items.map { it.key }.toSet()

    @Test
    fun skippedFolder_alsoSkipsFilesAddedLater_butNotLookalikeNames() {
        val s = BackupSelection(excluded = setOf("PhotosVideos/DCIM/Screenshots"))
        assertFalse(s.includes("PhotosVideos/DCIM/Screenshots/new.png", 1))
        assertTrue(s.includes("PhotosVideos/DCIM/Screenshots2/new.png", 1))
        assertTrue(s.includes("PhotosVideos/DCIM/Camera/a.jpg", 1))
    }

    @Test
    fun sizeLimit_appliesToEverydayBackups_butNotToExplicitPicks() {
        assertFalse(BackupSelection(maxFileBytes = 100).includes("Documents/big.bin", 101))
        assertTrue(BackupSelection(maxFileBytes = 100).includes("Documents/ok.bin", 100))
        val once = BackupSelection(maxFileBytes = 100, only = setOf("Documents/big.bin"))
        assertTrue(once.includes("Documents/big.bin", 101))
        assertFalse(once.includes("Documents/ok.bin", 1))
    }

    @Test
    fun wholeUntickedFolder_isStoredAsOneRule_andPartialOnesFileByFile() {
        val ticked = all - "PhotosVideos/DCIM/Screenshots/s1.png" - "PhotosVideos/DCIM/Screenshots/s2.png" -
            "PhotosVideos/DCIM/Camera/b.jpg"
        assertEquals(
            setOf("PhotosVideos/DCIM/Screenshots", "PhotosVideos/DCIM/Camera/b.jpg"),
            BackupSelection.exclusionsFrom(items, ticked, emptySet())
        )
    }

    @Test
    fun exclusions_roundTripToTheSameTicks() {
        val ticked = all - "PhotosVideos/DCIM/Camera/a.jpg" - "Documents/Download/x.pdf" - "Apps/com.my_co.app"
        val rules = BackupSelection.exclusionsFrom(items, ticked, emptySet())
        val s = BackupSelection(excluded = rules)
        // Documents and Apps are entirely unticked: those categories are switched off instead.
        assertEquals(setOf("PhotosVideos/DCIM/Camera/a.jpg"), rules)
        assertFalse(s.includes(files[0]))
        assertTrue(s.includes(files[1]))
    }

    @Test
    fun rulesForThingsNotOnThePhoneNow_areKept_andReTickedOnesAreDropped() {
        val old = setOf("CustomFolders/WhatsApp/Backups", "PhotosVideos/DCIM/Screenshots")
        assertEquals(setOf("CustomFolders/WhatsApp/Backups"), BackupSelection.exclusionsFrom(items, all, old))
    }

    @Test
    fun splitApp_isOneItem_withAReadableName() {
        val app = items.single { it.category == BackupCategory.APPS }
        assertEquals("My App", app.title)
        assertEquals(12L, app.sizeBytes)
    }

    @Test
    fun rows_showFoldersWithTickCounts_andSearchLooksInside() {
        val top = PickerTree.rows(items, "", setOf("PhotosVideos/DCIM/Camera/a.jpg"))
        val photos = top.first() as PickerRow.Folder
        assertEquals("PhotosVideos", photos.key)
        assertEquals(4, photos.itemCount)
        assertEquals(1, photos.tickedCount)
        val dcim = PickerTree.rows(items, "PhotosVideos/DCIM", all).map { it.title }
        assertEquals(listOf("Camera", "Screenshots"), dcim)
        assertEquals(listOf("s1.png", "s2.png"), PickerTree.rows(items, "", all, "screenshots").map { it.title })
    }

    @Test
    fun manifestItems_groupExports_andKeepStoredPathsForRestore() {
        fun entry(cat: String, path: String) = ManifestEntry(cat, path, "", 3, 1, "h", true)
        val picked = PickerTree.fromManifest(
            listOf(
                entry("sms", "Messages/sms_messages.json.stowenc"),
                entry("sms", "Messages/sms_messages.xml.stowenc"),
                entry("documents", "Documents/Documents/a..b.pdf.stowenc")
            )
        )
        assertEquals(2, picked.first { it.category == BackupCategory.SMS }.members.size)
        val doc = picked.first { it.category == BackupCategory.DOCUMENTS }
        assertEquals("a..b.pdf", doc.title)
        assertEquals(listOf("Documents/Documents/a..b.pdf.stowenc"), doc.members)
    }
}
