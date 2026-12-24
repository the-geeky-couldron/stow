package dev.stow.backup.engine

import dev.stow.backup.data.db.BackupRunEntity
import dev.stow.backup.data.model.BackupMode
import dev.stow.backup.data.model.RunDirection
import dev.stow.backup.data.model.RunStatus
import java.util.concurrent.TimeUnit

/** How well protected the phone is, judged only from backups that really finished. */
data class BackupHealth(
    val level: Level,
    val lastBackup: BackupRunEntity? = null,
    val ageDays: Int = 0
) {
    enum class Level { NEVER, OVERDUE, DUE, FRESH }

    companion object {
        private const val MANUAL_DUE_DAYS = 7L
        private const val MANUAL_OVERDUE_DAYS = 30L

        /** [scheduleHours] is the interval of scheduled backups, or 0 when backups are started by hand. */
        fun of(runs: List<BackupRunEntity>, scheduleHours: Long, nowMs: Long): BackupHealth {
            val last = runs.filter(::countsAsBackup).maxByOrNull { it.finishedAtMs }
                ?: return BackupHealth(Level.NEVER)
            val age = (nowMs - last.finishedAtMs).coerceAtLeast(0L)
            val day = TimeUnit.DAYS.toMillis(1)
            // A day of slack: Android runs scheduled work when the phone is idle, not on the minute.
            val dueAfter = if (scheduleHours > 0) TimeUnit.HOURS.toMillis(scheduleHours) + day else MANUAL_DUE_DAYS * day
            val overdueAfter =
                if (scheduleHours > 0) TimeUnit.HOURS.toMillis(scheduleHours * 2) + day else MANUAL_OVERDUE_DAYS * day
            val level = when {
                age > overdueAfter -> Level.OVERDUE
                age > dueAfter -> Level.DUE
                last.status != RunStatus.VERIFIED.name -> Level.DUE
                else -> Level.FRESH
            }
            return BackupHealth(level, last, TimeUnit.MILLISECONDS.toDays(age).toInt())
        }

        /** Hand-picked one-time backups cover only part of the phone, so they do not reset the clock. */
        private fun countsAsBackup(run: BackupRunEntity): Boolean =
            run.direction == RunDirection.BACKUP.name &&
                run.mode != BackupMode.SELECTIVE &&
                (run.status == RunStatus.VERIFIED.name || run.status == RunStatus.PARTIAL.name)
    }
}

