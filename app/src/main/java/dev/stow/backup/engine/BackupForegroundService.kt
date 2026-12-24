package dev.stow.backup.engine

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import dev.stow.backup.MainActivity
import dev.stow.backup.R
import dev.stow.backup.StowApplication
import dev.stow.backup.data.model.ActiveTransferState
import dev.stow.backup.data.model.BackupCategory
import dev.stow.backup.data.model.BackupMode
import dev.stow.backup.data.model.BackupPhase
import dev.stow.backup.data.model.StorageFormat
import dev.stow.backup.util.Formatters
import dev.stow.backup.util.files
import dev.stow.backup.util.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BackupForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var currentJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as StowApplication
        when (intent?.action) {
            ACTION_PAUSE_RESUME -> {
                app.container.backupEngine.togglePause()
                return START_NOT_STICKY
            }
            ACTION_CANCEL -> {
                app.container.backupEngine.requestCancel()
                return START_NOT_STICKY
            }
            ACTION_START_BACKUP -> {
                val destId = intent.getStringExtra(EXTRA_DESTINATION_ID)
                val passphrase = intent.getStringExtra(EXTRA_PASSPHRASE)?.toCharArray()
                val oneTime = app.container.oneTimeSelection.getAndSet(null)
                startForegroundWithNotification(buildProgressNotification(ActiveTransferState(phase = BackupPhase.SCANNING)))
                currentJob?.cancel()
                currentJob = scope.launch {
                    val keepAwake = launch { holdWakeLock() }
                    try {
                        val settings = app.container.preferences.settingsFlow.first()
                        val destEntity = destId?.let { app.container.database.destinationDao().getById(it) }
                        if (destEntity != null) {
                            val destination = app.container.repository.toModel(destEntity)
                            val selection = oneTime ?: settings.selection
                            val categories = BackupCategory.entries.filter { cat ->
                                if (oneTime?.only == null) cat.id in settings.enabledCategories
                                else oneTime.only.any { it.substringBefore('/') == cat.folderName }
                            }
                            val req = BackupRequest(
                                destination = destination,
                                categories = categories,
                                customFolders = settings.customFolderPaths,
                                packaging = settings.archivePackaging,
                                compressionMode = settings.compressionMode,
                                format = settings.storageFormat,
                                mode = settings.backupMode,
                                verifySha256 = settings.verifySha256AfterCopy,
                                passphrase = passphrase,
                                selection = selection
                            )
                            val run = app.container.backupEngine.runBackup(req) { state ->
                                updateNotification(state)
                            }
                            postCompletionNotification(
                                title = if (run.failedFiles == 0) tr(R.string.done_ok, destination.name)
                                else tr(R.string.done_issues, Formatters.count(run.failedFiles)),
                                body = "${files(run.totalFiles)} · ${Formatters.bytes(run.totalBytes)} · ${Formatters.shortDigest(run.rootDigestSha256)}"
                            )
                        }
                    } finally {
                        keepAwake.cancel()
                        releaseWakeLock()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundWithNotification(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID_PROGRESS,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID_PROGRESS, notification)
        }
    }

    private fun updateNotification(state: ActiveTransferState) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID_PROGRESS, buildProgressNotification(state))
    }

    private fun buildProgressNotification(state: ActiveTransferState): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pauseIntent = PendingIntent.getService(
            this, 1, Intent(this, BackupForegroundService::class.java).apply { action = ACTION_PAUSE_RESUME },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val cancelIntent = PendingIntent.getService(
            this, 2, Intent(this, BackupForegroundService::class.java).apply { action = ACTION_CANCEL },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val percent = (state.progressFraction * 100).toInt().coerceIn(0, 100)
        val contentText = buildString {
            append(state.phase.label)
            if (state.totalFiles > 0) {
                append(" · ${state.processedFiles}/${state.totalFiles}")
            }
            if (state.speedBytesPerSec > 0L) {
                append(" · ${Formatters.speed(state.speedBytesPerSec)}")
            }
        }

        return NotificationCompat.Builder(this, StowApplication.CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Stow → ${state.destinationName.ifBlank { tr(R.string.direction_backup) }}")
            .setContentText(contentText)
            .setSubText(state.currentItemLabel)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .setProgress(100, percent, state.totalFiles == 0)
            .addAction(0, if (state.phase == BackupPhase.PAUSED) tr(R.string.action_resume) else tr(R.string.action_pause), pauseIntent)
            .addAction(0, tr(R.string.action_cancel), cancelIntent)
            .build()
    }

    private fun postCompletionNotification(title: String, body: String) {
        val openIntent = PendingIntent.getActivity(
            this, 3, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(this, StowApplication.CHANNEL_COMPLETE)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID_COMPLETE, notification)
    }

    /**
     * Keeps the CPU awake for as long as the job runs. The lock itself is short and renewed, so it
     * still expires on its own if the process dies.
     */
    private suspend fun holdWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Stow::BackupWakeLock").apply {
            setReferenceCounted(false)
        }
        wakeLock = lock
        while (true) {
            lock.acquire(WAKE_LOCK_TIMEOUT_MS)
            delay(WAKE_LOCK_TIMEOUT_MS / 2)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_BACKUP = "dev.stow.backup.ACTION_START_BACKUP"
        const val ACTION_PAUSE_RESUME = "dev.stow.backup.ACTION_PAUSE_RESUME"
        const val ACTION_CANCEL = "dev.stow.backup.ACTION_CANCEL"
        const val EXTRA_DESTINATION_ID = "extra_destination_id"
        const val EXTRA_PASSPHRASE = "extra_passphrase"
        private const val WAKE_LOCK_TIMEOUT_MS = 10 * 60 * 1000L
        const val NOTIFICATION_ID_PROGRESS = 1001
        const val NOTIFICATION_ID_COMPLETE = 1002

        fun startBackup(
            context: Context,
            destinationId: String,
            passphrase: String? = null,
            oneTimeSelection: BackupSelection? = null
        ) {
            // A hand-picked list can hold thousands of paths, far beyond what an Intent may carry.
            (context.applicationContext as StowApplication).container.oneTimeSelection.set(oneTimeSelection)
            val intent = Intent(context, BackupForegroundService::class.java).apply {
                action = ACTION_START_BACKUP
                putExtra(EXTRA_DESTINATION_ID, destinationId)
                if (!passphrase.isNullOrEmpty()) putExtra(EXTRA_PASSPHRASE, passphrase)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}

