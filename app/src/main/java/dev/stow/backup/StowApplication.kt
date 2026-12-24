package dev.stow.backup

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import dev.stow.backup.data.StowRepository
import dev.stow.backup.data.db.StowDatabase
import dev.stow.backup.data.prefs.StowPreferences
import dev.stow.backup.engine.BackupEngine
import dev.stow.backup.engine.BackupSelection
import dev.stow.backup.engine.DeviceScanner
import dev.stow.backup.engine.RestoreEngine
import dev.stow.backup.engine.StructuredDataExporter
import dev.stow.backup.engine.UpdateChecker
import dev.stow.backup.engine.WiFiPortalServer
import java.util.concurrent.atomic.AtomicReference

class AppContainer(application: Application) {
    val database: StowDatabase = StowDatabase.getInstance(application)
    val preferences: StowPreferences = StowPreferences(application)
    val scanner: DeviceScanner = DeviceScanner(application)
    val exporter: StructuredDataExporter = StructuredDataExporter(application)
    val repository: StowRepository = StowRepository(application, database, scanner)
    val backupEngine: BackupEngine = BackupEngine(application, database, scanner, exporter)
    val restoreEngine: RestoreEngine = RestoreEngine(application, database, exporter)
    val wifiPortalServer: WiFiPortalServer = WiFiPortalServer(application, scanner, exporter, restoreEngine)
    val updateChecker: UpdateChecker = UpdateChecker(application)

    /** Items picked for the next backup only; taken by the service when that backup starts. */
    val oneTimeSelection = AtomicReference<BackupSelection?>(null)
}

class StowApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PROGRESS,
                "Backup & Restore Progress",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Live transfer status while Stow backs up or restores your phone."
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_COMPLETE,
                "Backup Verification",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Completion summaries and SHA-256 verification receipts."
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_SCHEDULE,
                "Scheduled Backup Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Periodic reminders to back up to USB-OTG, microSD, or Computer."
            }
        )
    }

    companion object {
        const val CHANNEL_PROGRESS = "stow_progress"
        const val CHANNEL_COMPLETE = "stow_complete"
        const val CHANNEL_SCHEDULE = "stow_schedule"
    }
}
