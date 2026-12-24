package dev.stow.backup.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.stow.backup.BuildConfig
import dev.stow.backup.R
import dev.stow.backup.data.model.ArchivePackaging
import dev.stow.backup.data.model.BackupMode
import dev.stow.backup.data.model.CompressionMode
import dev.stow.backup.data.prefs.ScheduleCadence
import dev.stow.backup.data.prefs.ThemePreference
import dev.stow.backup.ui.StowUiState
import dev.stow.backup.ui.components.LedgerDivider
import dev.stow.backup.ui.components.LedgerSurface
import dev.stow.backup.ui.components.SectionHeading
import dev.stow.backup.util.Strings
import dev.stow.backup.util.tr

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
    onChooseLanguage: (String?) -> Unit,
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
                title = { Text(tr(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = tr(R.string.action_back))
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
                SectionHeading(title = tr(R.string.settings_archive))
            }

            item(key = "engine_card") {
                LedgerSurface {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(tr(R.string.settings_packaging), style = MaterialTheme.typography.titleSmall)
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
                                tr(R.string.settings_zip_hint)
                            } else {
                                tr(R.string.settings_mirror_hint)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (state.settings.archivePackaging == ArchivePackaging.COMPRESSED_ARCHIVE) {
                        LedgerDivider()
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(tr(R.string.settings_compression), style = MaterialTheme.typography.titleSmall)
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
                        title = tr(R.string.settings_encrypt),
                        subtitle = tr(R.string.settings_encrypt_hint),
                        checked = state.settings.encryptBackups,
                        onCheckedChange = onSetEncryptBackups
                    )

                    LedgerDivider()

                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(tr(R.string.settings_mirror_mode), style = MaterialTheme.typography.titleSmall)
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
                        title = tr(R.string.settings_verify),
                        subtitle = tr(R.string.settings_verify_hint),
                        checked = state.settings.verifySha256AfterCopy,
                        onCheckedChange = onSetVerifySha256
                    )
                }
            }

            item(key = "custom_folders_heading") {
                SectionHeading(title = tr(R.string.settings_folders))
            }

            item(key = "custom_folders_card") {
                LedgerSurface {
                    if (state.availableCustomFolders.isEmpty()) {
                        Text(
                            text = if (state.permissions.hasAllFilesAccess) {
                                tr(R.string.settings_folders_none)
                            } else {
                                tr(R.string.settings_folders_grant)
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
                SectionHeading(title = tr(R.string.max_file_title))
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
                                            if (limit == null) tr(R.string.max_file_off)
                                            else tr(R.string.max_file_over, size)
                                        )
                                    }
                                )
                            }
                        }
                        Text(
                            text = tr(R.string.max_file_detail),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item(key = "schedule_heading") {
                SectionHeading(title = tr(R.string.settings_schedule))
            }

            item(key = "schedule_card") {
                LedgerSurface {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(tr(R.string.settings_auto), style = MaterialTheme.typography.titleSmall)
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
                            text = tr(R.string.settings_auto_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LedgerDivider()
                    SettingsSwitchRow(
                        title = tr(R.string.settings_wifi_only),
                        subtitle = tr(R.string.settings_wifi_only_hint),
                        checked = state.settings.wifiOnlyForNetwork,
                        onCheckedChange = onSetWifiOnly
                    )
                }
            }

            item(key = "appearance_heading") {
                SectionHeading(title = tr(R.string.settings_appearance))
            }

            item(key = "appearance_card") {
                LedgerSurface {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(tr(R.string.settings_theme), style = MaterialTheme.typography.titleSmall)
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
                        title = tr(R.string.settings_dynamic),
                        subtitle = tr(R.string.settings_dynamic_hint),
                        checked = state.settings.useDynamicColor,
                        onCheckedChange = onSetDynamicColor
                    )
                    LedgerDivider()
                    LanguageRow(onChooseLanguage)
                }
            }

            item(key = "permissions_heading") {
                SectionHeading(title = tr(R.string.settings_permissions))
            }

            item(key = "permissions_card") {
                val p = state.permissions
                LedgerSurface {
                    PermissionRow(tr(R.string.perm_files), p.hasAllFilesAccess)
                    LedgerDivider()
                    PermissionRow(tr(R.string.cat_contacts), p.hasContacts)
                    LedgerDivider()
                    PermissionRow(tr(R.string.cat_sms), p.hasSms)
                    LedgerDivider()
                    PermissionRow(tr(R.string.cat_calls), p.hasCallLogs)
                    LedgerDivider()
                    PermissionRow(tr(R.string.cat_calendar), p.hasCalendar)
                    LedgerDivider()
                    PermissionRow(tr(R.string.perm_notifications), p.hasNotifications)
                    LedgerDivider()
                    FlowRow(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(onClick = onGrantAllFiles) {
                            Text(tr(R.string.perm_open_settings))
                        }
                        FilledTonalButton(onClick = onGrantRuntimePermissions) {
                            Text(tr(R.string.perm_request))
                        }
                    }
                }
            }

            item(key = "updates_heading") {
                SectionHeading(title = tr(R.string.settings_updates))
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
                                text = state.updateCheckMessage ?: tr(R.string.update_source),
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
                                Text(tr(R.string.update_check_now))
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
                            Text(tr(R.string.update_auto), style = MaterialTheme.typography.titleSmall)
                            Text(
                                tr(R.string.update_auto_detail),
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
                            text = tr(R.string.settings_scope),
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

/** Each language is listed in its own script, so it can be found from any other one. */
@Composable
private fun LanguageRow(onChoose: (String?) -> Unit) {
    val chosen = Strings.chosen(LocalContext.current)
    var open by remember { mutableStateOf(false) }
    Column(modifier = Modifier.padding(16.dp)) {
        Text(tr(R.string.settings_language), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Box {
            FilledTonalButton(onClick = { open = true }) {
                Text(Strings.LANGUAGES.firstOrNull { it.first == chosen }?.second ?: tr(R.string.settings_language_system))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                (listOf(null to tr(R.string.settings_language_system)) + Strings.LANGUAGES).forEach { (tag, name) ->
                    DropdownMenuItem(
                        text = { Text(name) },
                        onClick = {
                            open = false
                            onChoose(tag)
                        }
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            tr(R.string.settings_language_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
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
                text = if (granted) tr(R.string.perm_granted) else tr(R.string.perm_denied),
                style = MaterialTheme.typography.labelLarge,
                color = if (granted) MaterialTheme.colorScheme.primary else deltaAccent
            )
        }
    }
}

