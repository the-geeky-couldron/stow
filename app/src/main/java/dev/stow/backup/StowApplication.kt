package dev.stow.backup

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.res.Configuration
import android.os.Build
import dev.stow.backup.data.StowRepository
import dev.stow.backup.data.db.StowDatabase
import dev.stow.backup.data.prefs.StowPreferences
import dev.stow.backup.engine.BackupEngine
import dev.stow.backup.engine.BackupSelection
import dev.stow.backup.engine.DeviceScanner
import dev.stow.backup.engine.MessageImporter
import dev.stow.backup.engine.RestoreEngine
import dev.stow.backup.engine.StructuredDataExporter
import dev.stow.backup.engine.UpdateChecker
import dev.stow.backup.engine.WiFiPortalServer
import dev.stow.backup.util.Strings
import dev.stow.backup.util.tr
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
    val messageImporter: MessageImporter = MessageImporter(application, exporter)
    val updateChecker: UpdateChecker = UpdateChecker(application)

    /** Items picked for the next backup only; taken by the service when that backup starts. */
    val oneTimeSelection = AtomicReference<BackupSelection?>(null)
}

class StowApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Strings.init(this)
        container = AppContainer(this)
        createNotificationChannels()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        Strings.refresh()
        createNotificationChannels()
    }

    /** Also renames the channels when the language changes. */
    fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PROGRESS,
                tr(R.string.channel_progress),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_COMPLETE,
                tr(R.string.channel_done),
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_SCHEDULE,
                tr(R.string.channel_schedule),
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )
    }

    companion object {
        const val CHANNEL_PROGRESS = "stow_progress"
        const val CHANNEL_COMPLETE = "stow_complete"
        const val CHANNEL_SCHEDULE = "stow_schedule"
    }
}

