package dev.stow.backup.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stow.backup.R
import dev.stow.backup.data.model.ActiveTransferState
import dev.stow.backup.data.model.BackupCategory
import dev.stow.backup.data.model.BackupPhase
import dev.stow.backup.data.model.DestinationType
import dev.stow.backup.data.model.RunStatus
import dev.stow.backup.ui.theme.StowMonoLabel
import dev.stow.backup.ui.theme.StowMonoValue
import dev.stow.backup.util.Formatters
import dev.stow.backup.util.files
import dev.stow.backup.util.tr

fun categoryIcon(category: BackupCategory): ImageVector = when (category) {
    BackupCategory.PHOTOS_VIDEOS -> Icons.Rounded.PhotoLibrary
    BackupCategory.DOCUMENTS -> Icons.Rounded.Description
    BackupCategory.AUDIO -> Icons.Rounded.AudioFile
    BackupCategory.CONTACTS -> Icons.Rounded.Contacts
    BackupCategory.SMS -> Icons.Rounded.Sms
    BackupCategory.CALL_LOGS -> Icons.Rounded.Call
    BackupCategory.CALENDAR -> Icons.Rounded.CalendarMonth
    BackupCategory.APPS -> Icons.Rounded.Apps
    BackupCategory.CUSTOM_FOLDERS -> Icons.Rounded.FolderSpecial
}

fun destinationIcon(type: DestinationType): ImageVector = when (type) {
    DestinationType.USB_OTG -> Icons.Rounded.Usb
    DestinationType.MICRO_SD -> Icons.Rounded.SdStorage
    DestinationType.COMPUTER_WIFI -> Icons.Rounded.Wifi
    DestinationType.COMPUTER_SMB -> Icons.Rounded.Computer
    DestinationType.COMPUTER_SFTP -> Icons.Rounded.Dns
}

/**
 * Clean single-layer archival ledger surface with hairline outline (never nested).
 */
@Composable
fun LedgerSurface(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(content = content)
    }
}

@Composable
fun SectionHeading(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 20.dp, bottom = 8.dp, start = 2.dp, end = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun RunStatusPill(status: RunStatus, modifier: Modifier = Modifier) {
    val stowColors = dev.stow.backup.ui.theme.LocalStowColors.current
    val (bg, fg, icon) = when (status) {
        RunStatus.VERIFIED -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.Rounded.CheckCircle
        )
        RunStatus.PARTIAL -> Triple(
            stowColors.deltaContainer,
            stowColors.deltaOnContainer,
            Icons.Rounded.WarningAmber
        )
        RunStatus.FAILED -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Rounded.ErrorOutline
        )
        RunStatus.CANCELLED -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Rounded.Close
        )
    }
    StatusPill(text = status.label, containerColor = bg, contentColor = fg, icon = icon, modifier = modifier)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActiveTransferBanner(
    state: ActiveTransferState,
    onTogglePause: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visible = state.phase != BackupPhase.IDLE
    AnimatedVisibility(visible = visible, modifier = modifier) {
        val isError = state.phase == BackupPhase.FAILED
        val isDone = state.phase == BackupPhase.COMPLETED
        val bg = when {
            isError -> MaterialTheme.colorScheme.errorContainer
            isDone -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerLowest
        }
        val border = when {
            isError -> MaterialTheme.colorScheme.error
            isDone -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.primary
        }
        val fg = when {
            isError -> MaterialTheme.colorScheme.onErrorContainer
            isDone -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> MaterialTheme.colorScheme.onSurface
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 14.dp),
            shape = RoundedCornerShape(18.dp),
            color = bg,
            border = BorderStroke(1.5.dp, border)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${state.direction.label}: ${state.phase.label}",
                            style = MaterialTheme.typography.titleMedium,
                            color = fg
                        )
                        if (state.destinationName.isNotBlank()) {
                            Text(
                                text = state.destinationName,
                                style = MaterialTheme.typography.bodySmall,
                                color = fg.copy(alpha = 0.8f)
                            )
                        }
                    }
                    if (state.isActive && (state.totalBytes > 0L || state.totalFiles > 0)) {
                        val pct = (state.progressFraction * 100f).toInt().coerceIn(0, 100)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (!state.isActive) {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = tr(R.string.banner_dismiss), tint = fg)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                if (state.isActive) {
                    if (state.totalBytes > 0L || state.totalFiles > 0) {
                        LinearProgressIndicator(
                            progress = { state.progressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // Pipeline phase indicators
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val phases = listOf(
                            BackupPhase.SCANNING to tr(R.string.stage_scan),
                            BackupPhase.EXPORTING_DATA to tr(R.string.stage_export),
                            BackupPhase.TRANSFERRING to tr(R.string.stage_copy),
                            BackupPhase.VERIFYING to "SHA-256"
                        )
                        phases.forEach { (p, label) ->
                            val active = state.phase == p
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (active) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outlineVariant
                                        )
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Text(
                        text = state.currentItemLabel,
                        style = StowMonoLabel,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(Modifier.height(6.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (state.totalBytes > 0L) {
                            Text(
                                text = "${Formatters.bytes(state.processedBytes)} / ${Formatters.bytes(state.totalBytes)}",
                                style = StowMonoValue,
                                color = fg
                            )
                        } else if (state.processedBytes > 0L) {
                            Text(
                                text = Formatters.bytes(state.processedBytes),
                                style = StowMonoValue,
                                color = fg
                            )
                        }
                        if (state.totalFiles > 0) {
                            Text(
                                text = "${Formatters.count(state.processedFiles)}/${files(state.totalFiles)}",
                                style = StowMonoValue,
                                color = fg
                            )
                        } else if (state.processedFiles > 0) {
                            Text(
                                text = files(state.processedFiles),
                                style = StowMonoValue,
                                color = fg
                            )
                        }
                        if (state.speedBytesPerSec > 0L) {
                            Text(
                                text = Formatters.speed(state.speedBytesPerSec),
                                style = StowMonoLabel,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        state.etaSeconds?.let {
                            Text(
                                text = tr(R.string.eta, Formatters.duration(it)),
                                style = StowMonoLabel,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (onTogglePause != null || onCancel != null) {
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (onTogglePause != null) {
                                FilledTonalButton(onClick = onTogglePause) {
                                    Icon(
                                        imageVector = if (state.phase == BackupPhase.PAUSED) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (state.phase == BackupPhase.PAUSED) tr(R.string.action_resume) else tr(R.string.action_pause))
                                }
                            }
                            if (onCancel != null) {
                                OutlinedButton(onClick = onCancel) {
                                    Text(tr(R.string.action_cancel))
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        text = state.errorSummary ?: state.currentItemLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = fg
                    )
                    if (!state.manifestDigest.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${Formatters.shortDigest(state.manifestDigest)} · ${files(state.processedFiles)} · ${Formatters.bytes(state.totalBytes)}",
                            style = StowMonoLabel,
                            color = fg.copy(alpha = 0.85f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PassphrasePromptDialog(
    title: String,
    subtitle: String,
    confirmPassphrase: Boolean,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var pass by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it; error = null },
                    label = { Text(tr(R.string.pass_label)) },
                    singleLine = true,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (visible) tr(R.string.pass_hide) else tr(R.string.pass_show)
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (confirmPassphrase) {
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { confirm = it; error = null },
                        label = { Text(tr(R.string.pass_confirm)) },
                        singleLine = true,
                        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (error != null) {
                    Text(
                        text = error!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        pass.length < 6 -> error = tr(R.string.pass_short)
                        confirmPassphrase && pass != confirm -> error = tr(R.string.pass_mismatch)
                        else -> onConfirm(pass)
                    }
                }
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr(R.string.action_cancel)) }
        }
    )
}

@Composable
fun LedgerDivider() {
    HorizontalDivider(
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

