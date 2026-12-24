package dev.stow.backup.engine

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.stow.backup.MainActivity
import dev.stow.backup.R
import dev.stow.backup.StowApplication
import dev.stow.backup.data.model.BackupCategory
import dev.stow.backup.data.model.DestinationType
import dev.stow.backup.data.model.StorageFormat
import dev.stow.backup.data.prefs.ScheduleCadence
import dev.stow.backup.util.tr
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

class ScheduledBackupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? StowApplication ?: return Result.success()
        val settings = app.container.preferences.settingsFlow.first()
        val destId = settings.selectedDestinationId ?: return Result.success()
        val destEntity = app.container.database.destinationDao().getById(destId) ?: return Result.success()
        val dest = app.container.repository.toModel(destEntity)

        // For unattended network destinations in Mirror mode, run directly.
        // For removable USB/SD drives or encrypted vaults needing a passphrase, send a reminder notification.
        val canAutoRun = (dest.type == DestinationType.COMPUTER_SMB || dest.type == DestinationType.COMPUTER_SFTP) &&
            settings.storageFormat == StorageFormat.MIRROR

        if (canAutoRun) {
            val categories = BackupCategory.entries.filter { it.id in settings.enabledCategories }
            app.container.backupEngine.runBackup(
                BackupRequest(
                    destination = dest,
                    categories = categories,
                    customFolders = settings.customFolderPaths,
                    packaging = settings.archivePackaging,
                    compressionMode = settings.compressionMode,
                    format = settings.storageFormat,
                    mode = settings.backupMode,
                    verifySha256 = settings.verifySha256AfterCopy,
                    selection = settings.selection
                )
            )
        } else {
            val openIntent = PendingIntent.getActivity(
                applicationContext, 42, Intent(applicationContext, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val notification = NotificationCompat.Builder(applicationContext, StowApplication.CHANNEL_SCHEDULE)
                .setSmallIcon(android.R.drawable.ic_popup_sync)
                .setContentTitle(tr(R.string.remind_title))
                .setContentText(tr(R.string.remind_body, dest.name))
                .setAutoCancel(true)
                .setContentIntent(openIntent)
                .build()
            val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(1042, notification)
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "stow_scheduled_backup"

        fun schedule(context: Context, cadence: ScheduleCadence, wifiOnly: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (cadence == ScheduleCadence.OFF || cadence.intervalHours <= 0L) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.NOT_REQUIRED)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<ScheduledBackupWorker>(
                cadence.intervalHours, TimeUnit.HOURS
            ).setConstraints(constraints).build()

            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}

