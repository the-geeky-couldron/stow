package dev.stow.backup

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.stow.backup.engine.BackupHealth
import dev.stow.backup.util.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Quick Settings tile that shows how fresh the last backup is and opens Stow. */
class StowTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var refresh: Job? = null

    override fun onStartListening() {
        refresh?.cancel()
        refresh = scope.launch {
            val container = (application as StowApplication).container
            val runs = container.repository.observeHistory().first()
            val cadence = container.preferences.settingsFlow.first().scheduleCadence
            val health = BackupHealth.of(runs, cadence.intervalHours, System.currentTimeMillis())
            val tile = qsTile ?: return@launch
            val status = getString(health.level.titleRes)
            tile.state = if (health.level == BackupHealth.Level.FRESH) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            tile.label = tr(R.string.app_name)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = status
            tile.contentDescription = "${tr(R.string.app_name)}, $status"
            tile.updateTile()
        }
    }

    override fun onStopListening() {
        refresh?.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

val BackupHealth.Level.titleRes: Int
    get() = when (this) {
        BackupHealth.Level.NEVER -> R.string.health_never
        BackupHealth.Level.OVERDUE -> R.string.health_overdue
        BackupHealth.Level.DUE -> R.string.health_due
        BackupHealth.Level.FRESH -> R.string.health_fresh
    }

