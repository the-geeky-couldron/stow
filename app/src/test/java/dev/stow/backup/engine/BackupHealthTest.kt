package dev.stow.backup.engine

import dev.stow.backup.data.db.BackupRunEntity
import dev.stow.backup.engine.BackupHealth.Level
import dev.stow.backup.util.HistoryExport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupHealthTest {
    private val day = 86_400_000L
    private val now = 1_000 * day

    private fun run(
        daysAgo: Long, status: String = "VERIFIED", mode: String = "INCREMENTAL",
        direction: String = "BACKUP", name: String = "USB", notes: String? = null
    ) = BackupRunEntity(
        id = "$daysAgo$status$mode$direction", snapshotId = "s$daysAgo", direction = direction, destinationId = "d",
        destinationName = name, destinationType = "USB_OTG", format = "MIRROR", mode = mode, status = status,
        startedAtMs = now - daysAgo * day - 1000, finishedAtMs = now - daysAgo * day, totalFiles = 1, copiedFiles = 1,
        skippedUnchangedFiles = 0, failedFiles = 0, totalBytes = 100, archivedBytes = 60, transferredBytes = 60,
        avgBytesPerSec = 1, verifiedSha256 = true, rootDigestSha256 = "abc", categoriesCsv = "documents", notes = notes
    )

    private fun level(vararg runs: BackupRunEntity, schedule: Long = 0) =
        BackupHealth.of(runs.toList(), schedule, now).level

    @Test
    fun manualBackups_turnDueAfterAWeek_andOverdueAfterAMonth() {
        assertEquals(Level.NEVER, level())
        assertEquals(Level.FRESH, level(run(7)))
        assertEquals(Level.DUE, level(run(8)))
        assertEquals(Level.OVERDUE, level(run(31)))
    }

    @Test
    fun schedule_setsTheLimits() {
        assertEquals(Level.FRESH, level(run(2), schedule = 24))
        assertEquals(Level.DUE, level(run(3), schedule = 24))
        assertEquals(Level.OVERDUE, level(run(4), schedule = 24))
        assertEquals(Level.FRESH, level(run(30), schedule = 720))
    }

    @Test
    fun onlyFinishedFullBackupsCount() {
        assertEquals(Level.OVERDUE, level(
            run(0, status = "FAILED"), run(0, status = "CANCELLED"), run(0, mode = "SELECTIVE"),
            run(0, direction = "RESTORE"), run(40)
        ))
        assertEquals(Level.DUE, level(run(0, status = "PARTIAL")))
    }

    @Test
    fun csv_quotesSpecialCharacters_andDefusesFormulas() {
        val lines = HistoryExport.csv(listOf(run(1, name = "=HYPERLINK(\"x\")", notes = "a, b"))).split("\r\n")
        assertTrue(lines[0].startsWith("\uFEFFsnapshot_id,"))
        assertTrue(lines[1], lines[1].contains("\"'=HYPERLINK(\"\"x\"\")\""))
        assertTrue(lines[1].endsWith("\"a, b\""))
    }

    @Test
    fun search_andTotals() {
        assertTrue(HistoryExport.matches(run(1, name = "SanDisk"), emptyList(), "sandi"))
        assertFalse(HistoryExport.matches(run(1), emptyList(), "sandisk"))
        val totals = HistoryExport.totals(listOf(run(1), run(2), run(3, status = "FAILED"), run(1, direction = "RESTORE")))
        assertEquals(2, totals.backups)
        assertEquals(80L, totals.bytesSaved)
    }
}
