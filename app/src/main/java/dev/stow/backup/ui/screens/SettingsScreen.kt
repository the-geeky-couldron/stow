package dev.stow.backup.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stow.backup.R
import dev.stow.backup.BuildConfig
import dev.stow.backup.data.model.ArchivePackaging
import dev.stow.backup.data.model.BackupMode
import dev.stow.backup.data.model.CompressionMode
import dev.stow.backup.data.prefs.ScheduleCadence
import dev.stow.backup.data.prefs.ThemePreference
import dev.stow.backup.ui.StowUiState
import dev.stow.backup.ui.components.LedgerDivider
import dev.stow.backup.ui.components.LedgerSurface
import dev.stow.backup.ui.components.SectionHeading

private const val MB = 1024L * 1024L
private val MAX_FILE_CHOICES =
    listOf(null to "", 100 * MB to "100 MB", 500 * MB to "500 MB", 1024 * MB to "1 GB", 4096 * MB to "4 GB")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: StowUiState,
    onBack: () -> Unit,
    onSetPackaging: (ArchivePackaging) -> Unit,
    onSetCompression: (CompressionMode) -> Unit,
    onSetEncryptBackups: (Boolean) -> Unit,
    onSetMode: (BackupMode) -> Unit,
    onSetVerifySha256: (Boolean) -> Unit,
    onToggleCustomFolder: (String) -> Unit,
    onSetMaxFileBytes: (Long?) -> Unit,
    onSetSchedule: (ScheduleCadence) -> Unit,
    onSetWifiOnly: (Boolean) -> Unit,
    onSetTheme: (ThemePreference) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onCheckForUpdates: () -> Unit,
    onSetAutoUpdateCheck: (Boolean) -> Unit,
    onGrantAllFiles: () -> Unit,
    onGrantRuntimePermissions: () -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                scrollBehavior = scrollBehavior,
                title = { Text("Backup Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = innerPadding.calculateTopPadding(),
                bottom = innerPadding.calculateBottomPadding() + 32.dp
            )
        ) {
            item(key = "engine_heading") {
                SectionHeading(title = "Archive format & verification")
            }

            item(key = "engine_card") {
                LedgerSurface {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Archive packaging", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                            ArchivePackaging.entries.forEach { pkg ->
                                FilterChip(
                                    selected = state.settings.archivePackaging == pkg,
                                    onClick = { onSetPackaging(pkg) },
                                    label = { Text(pkg.label) }
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (state.settings.archivePackaging == ArchivePackaging.COMPRESSED_ARCHIVE) {
                                "Streams directly to your USB drive, microSD, or laptop as a single compressed archive using zero temp space on your phone."
                            } else {
                                "Writes clean uncompressed folders directly readable in Finder or Explorer without extracting."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (state.settings.archivePackaging == ArchivePackaging.COMPRESSED_ARCHIVE) {
                        LedgerDivider()
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Compression policy", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(4.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(0.dp)
                            ) {
                                CompressionMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = state.settings.compressionMode == mode,
                                        onClick = { onSetCompression(mode) },
                                        label = { Text(mode.label) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = state.settings.compressionMode.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    LedgerDivider()

                    SettingsSwitchRow(
                        title = "AES-256-GCM Vault Encryption",
                        subtitle = "Encrypts archives or mirrored files on the fly with your passphrase before writing to the destination.",
                        checked = state.settings.encryptBackups,
                        onCheckedChange = onSetEncryptBackups
                    )

                    LedgerDivider()

                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Mirror copy mode", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                            BackupMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = state.settings.backupMode == mode,
                                    onClick = { onSetMode(mode) },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                    }

                    LedgerDivider()

                    SettingsSwitchRow(
                        title = "Verify SHA-256 after every copy",
                        subtitle = "Streams back each written file or archive entry to prove zero bit-rot or dropped bytes.",
                        checked = state.settings.verifySha256AfterCopy,
                        onCheckedChange = onSetVerifySha256
                    )
                }
            }

            item(key = "custom_folders_heading") {
                SectionHeading(title = "Extra internal folders")
            }

            item(key = "custom_folders_card") {
                LedgerSurface {
                    if (state.availableCustomFolders.isEmpty()) {
                        Text(
                            text = if (state.permissions.hasAllFilesAccess) {
                                "No extra folders found beyond DCIM, Pictures, Documents, Downloads, and Music."
                            } else {
                                "Grant All Files Access to discover extra folders (WhatsApp, Telegram, Obsidian, etc.)."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else {
                        state.availableCustomFolders.forEachIndexed { idx, dir ->
                            val included = dir.absolutePath in state.settings.customFolderPaths
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .toggleable(
                                        value = included,
                                        role = Role.Checkbox,
                                        onValueChange = { onToggleCustomFolder(dir.absolutePath) }
                                    )
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = included,
                                    onCheckedChange = null
                                )
                                Icon(Icons.Rounded.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Text(dir.name, style = MaterialTheme.typography.bodyLarge)
                            }
                            if (idx < state.availableCustomFolders.lastIndex) LedgerDivider()
                        }
                    }
                }
            }

            item(key = "max_file_heading") {
                SectionHeading(title = stringResource(R.string.max_file_title))
            }

            item(key = "max_file_card") {
                LedgerSurface {
                    Column(modifier = Modifier.padding(16.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MAX_FILE_CHOICES.forEach { (limit, size) ->
                                FilterChip(
                                    selected = state.settings.maxFileBytes == limit,
                                    onClick = { onSetMaxFileBytes(limit) },
                                    label = {
                                        Text(
                                            if (limit == null) stringResource(R.string.max_file_off)
                                            else stringResource(R.string.max_file_over, size)
                                        )
                                    }
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.max_file_detail),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item(key = "schedule_heading") {
                SectionHeading(title = "Schedule & reminders")
            }

            item(key = "schedule_card") {
                LedgerSurface {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Automatic schedule", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                            ScheduleCadence.entries.forEach { cadence ->
                                FilterChip(
                                    selected = state.settings.scheduleCadence == cadence,
                                    onClick = { onSetSchedule(cadence) },
                                    label = { Text(cadence.label) }
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "SMB/SFTP folders run automatically in Mirror mode; removable USB/SD targets send a reminder notification.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LedgerDivider()
                    SettingsSwitchRow(
                        title = "Wi-Fi only for scheduled network sync",
                        subtitle = "Avoids metered cellular data for SMB/SFTP runs.",
                        checked = state.settings.wifiOnlyForNetwork,
                        onCheckedChange = onSetWifiOnly
                    )
                }
            }

            item(key = "appearance_heading") {
                SectionHeading(title = "Appearance")
            }

            item(key = "appearance_card") {
                LedgerSurface {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Color theme", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                            ThemePreference.entries.forEach { pref ->
                                FilterChip(
                                    selected = state.settings.themePreference == pref,
                                    onClick = { onSetTheme(pref) },
                                    label = { Text(pref.label) }
                                )
                            }
                        }
                    }
                    LedgerDivider()
                    SettingsSwitchRow(
                        title = "Android Dynamic Color (Material You)",
                        subtitle = "Match your wallpaper colors on Android 12+ instead of Stow's linen and pine-teal palette.",
                        checked = state.settings.useDynamicColor,
                        onCheckedChange = onSetDynamicColor
                    )
                }
            }

            item(key = "permissions_heading") {
                SectionHeading(title = "Device permissions")
            }

            item(key = "permissions_card") {
                val p = state.permissions
                LedgerSurface {
                    PermissionRow("All Files Access", p.hasAllFilesAccess)
                    LedgerDivider()
                    PermissionRow("Contacts", p.hasContacts)
                    LedgerDivider()
                    PermissionRow("SMS Messages", p.hasSms)
                    LedgerDivider()
                    PermissionRow("Call Logs", p.hasCallLogs)
                    LedgerDivider()
                    PermissionRow("Calendar Events", p.hasCalendar)
                    LedgerDivider()
                    PermissionRow("Notifications", p.hasNotifications)
                    LedgerDivider()
                    FlowRow(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(onClick = onGrantAllFiles) {
                            Text("All Files Settings")
                        }
                        FilledTonalButton(onClick = onGrantRuntimePermissions) {
                            Text("Request Data Access")
                        }
                    }
                }
            }

            item(key = "updates_heading") {
                SectionHeading(title = "App updates")
            }

            item(key = "updates_card") {
                LedgerSurface {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Stow v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = state.updateCheckMessage ?: stringResource(R.string.update_source),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        FilledTonalButton(
                            enabled = !state.isCheckingUpdate,
                            onClick = onCheckForUpdates
                        ) {
                            if (state.isCheckingUpdate) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Text(stringResource(R.string.update_check_now))
                            }
                        }
                    }
                    LedgerDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = state.settings.autoUpdateCheck,
                                role = Role.Switch,
                                onValueChange = onSetAutoUpdateCheck
                            )
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.update_auto), style = MaterialTheme.typography.titleSmall)
                            Text(
                                stringResource(R.string.update_auto_detail),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(checked = state.settings.autoUpdateCheck, onCheckedChange = null)
                    }
                }
            }

            item(key = "scope_note") {
                Spacer(Modifier.height(16.dp))
                LedgerSurface {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Non-root Android scope: Stow backs up all user files, photos, videos, documents, downloads, custom shared folders, contacts, SMS, call logs, calendar events, and user APK installers. Private /data/data app databases remain sandboxed by Android unless rooted.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean) {
    val deltaAccent = dev.stow.backup.ui.theme.LocalStowColors.current.deltaAccent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (granted) MaterialTheme.colorScheme.primary else deltaAccent,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = if (granted) "Granted" else "Not granted",
                style = MaterialTheme.typography.labelLarge,
                color = if (granted) MaterialTheme.colorScheme.primary else deltaAccent
            )
        }
    }
}
