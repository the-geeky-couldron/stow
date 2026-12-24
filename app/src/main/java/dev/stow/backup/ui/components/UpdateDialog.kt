package dev.stow.backup.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stow.backup.R
import dev.stow.backup.engine.AppUpdateInfo
import dev.stow.backup.ui.StowUiState
import dev.stow.backup.ui.theme.StowMonoLabel
import dev.stow.backup.util.Formatters

@Composable
fun UpdateDialog(
    state: StowUiState,
    update: AppUpdateInfo,
    onInstall: () -> Unit,
    onCancelDownload: () -> Unit,
    onSkip: () -> Unit,
    onLater: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    val downloading = state.isDownloadingUpdate
    val installable = update.apkDownloadUrl != null && update.apkSha256 != null
    AlertDialog(
        onDismissRequest = { if (!downloading) onLater() },
        icon = { Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(stringResource(R.string.update_available, update.latestVersion)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val size = if (update.apkSizeBytes > 0L) " · " + Formatters.bytes(update.apkSizeBytes) else ""
                Text(
                    text = stringResource(R.string.update_versions, update.currentVersion, update.latestVersion) + size,
                    style = StowMonoLabel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (update.releaseNotes.isNotBlank()) {
                    Text(
                        text = update.releaseNotes,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())
                    )
                }
                val notice = when {
                    downloading -> null
                    !installable -> stringResource(R.string.update_no_checksum)
                    state.isTransferring -> stringResource(R.string.update_busy)
                    else -> state.updateError
                }
                if (notice != null) {
                    Text(notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                if (downloading) {
                    LinearProgressIndicator(
                        progress = { state.updateDownloadPercent / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(stringResource(R.string.update_downloading, state.updateDownloadPercent), style = StowMonoLabel)
                }
            }
        },
        confirmButton = {
            when {
                downloading -> TextButton(onClick = onCancelDownload) { Text(stringResource(R.string.action_cancel)) }
                installable -> Button(enabled = !state.isTransferring, onClick = onInstall) {
                    Text(stringResource(if (state.updateError == null) R.string.update_install else R.string.update_retry))
                }
                else -> Button(onClick = { runCatching { uriHandler.openUri(update.releasePageUrl) } }) {
                    Text(stringResource(R.string.update_open_page))
                }
            }
        },
        dismissButton = {
            if (!downloading) {
                TextButton(onClick = onSkip) { Text(stringResource(R.string.update_skip)) }
                TextButton(onClick = onLater) { Text(stringResource(R.string.update_later)) }
            }
        }
    )
}
