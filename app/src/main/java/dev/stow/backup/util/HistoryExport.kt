package dev.stow.backup.util

import dev.stow.backup.data.db.BackupIssueEntity
import dev.stow.backup.data.db.BackupRunEntity
import dev.stow.backup.data.model.RunDirection
import dev.stow.backup.data.model.RunStatus
import java.time.Instant

data class HistoryTotals(val backups: Int, val bytesProtected: Long, val bytesSaved: Long)

/** Plain-text and CSV versions of the history. Field names stay English so files compare across languages. */
object HistoryExport {

    private val COLUMNS = listOf<Pair<String, (BackupRunEntity) -> Any?>>(
        "snapshot_id" to { it.snapshotId },
        "direction" to { it.direction },
        "status" to { it.status },
        "started_at_utc" to { Instant.ofEpochMilli(it.startedAtMs) },
        "finished_at_utc" to { Instant.ofEpochMilli(it.finishedAtMs) },
        "destination" to { it.destinationName },
        "destination_type" to { it.destinationType },
        "format" to { it.format },
        "mode" to { it.mode },
        "total_files" to { it.totalFiles },
        "copied_files" to { it.copiedFiles },
        "unchanged_files" to { it.skippedUnchangedFiles },
        "failed_files" to { it.failedFiles },
        "total_bytes" to { it.totalBytes },
        "stored_bytes" to { it.archivedBytes },
        "transferred_bytes" to { it.transferredBytes },
        "sha256_verified" to { it.verifiedSha256 },
        "root_sha256" to { it.rootDigestSha256 },
        "categories" to { it.categoriesCsv },
        "notes" to { it.notes }
    )

    fun csv(runs: List<BackupRunEntity>): String = buildString {
        append('\uFEFF') // Without this mark Excel misreads non-English names.
        append(COLUMNS.joinToString(",") { it.first }).append("\r\n")
        for (run in runs) {
            append(COLUMNS.joinToString(",") { (_, value) -> cell(value(run)) }).append("\r\n")
        }
    }

    private fun cell(value: Any?): String {
        var text = value?.toString().orEmpty()
        // A drive named "=HYPERLINK(...)" must stay text when the file is opened in a spreadsheet.
        if (value is String && text.firstOrNull() in FORMULA_STARTS) text = "'$text"
        return if (text.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + text.replace("\"", "\"\"") + "\""
        } else text
    }

    private val FORMULA_STARTS = setOf('=', '+', '-', '@', '\t', '\r')

    fun matches(run: BackupRunEntity, issues: List<BackupIssueEntity>, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        val fields = sequenceOf(
            run.snapshotId, run.destinationName, run.rootDigestSha256, run.notes.orEmpty(),
            run.categoriesCsv, run.status, Formatters.exactTimestamp(run.startedAtMs)
        ) + issues.asSequence().map { it.path }
        return fields.any { it.contains(q, ignoreCase = true) }
    }

    fun totals(runs: List<BackupRunEntity>): HistoryTotals {
        val done = runs.filter {
            it.direction == RunDirection.BACKUP.name &&
                (it.status == RunStatus.VERIFIED.name || it.status == RunStatus.PARTIAL.name)
        }
        return HistoryTotals(
            backups = done.size,
            bytesProtected = done.maxByOrNull { it.finishedAtMs }?.totalBytes ?: 0L,
            bytesSaved = done.sumOf { if (it.archivedBytes > 0L) (it.totalBytes - it.archivedBytes).coerceAtLeast(0L) else 0L }
        )
    }
}

