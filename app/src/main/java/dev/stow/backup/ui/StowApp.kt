package dev.stow.backup.ui

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import dev.stow.backup.ui.theme.StowMonoLabel
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.stow.backup.R
import dev.stow.backup.data.model.ArchivePackaging
import dev.stow.backup.data.model.RestoreConflictStrategy
import dev.stow.backup.data.model.StorageFormat
import dev.stow.backup.engine.RestoredAppPackage
import java.io.File
import dev.stow.backup.ui.components.ItemPicker
import dev.stow.backup.ui.components.PassphrasePromptDialog
import dev.stow.backup.ui.screens.BackupScreen
import dev.stow.backup.ui.screens.HistoryScreen
import dev.stow.backup.ui.screens.RestoreScreen
import dev.stow.backup.ui.screens.SettingsScreen
import dev.stow.backup.ui.screens.TargetsScreen
import dev.stow.backup.ui.theme.StowTheme
import dev.stow.backup.util.Formatters
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class StowTab(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    BACKUP("backup", "Backup", Icons.Rounded.Inventory2),
    TARGETS("targets", "Targets", Icons.Rounded.Usb),
    RESTORE("restore", "Restore", Icons.Rounded.Unarchive),
    HISTORY("history", "History", Icons.AutoMirrored.Rounded.ReceiptLong)
}

private const val ROUTE_SETTINGS = "settings"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StowApp(
    viewModel: StowViewModel,
    windowWidthSizeClass: WindowWidthSizeClass,
    onRequestLinkUsb: () -> Unit,
    onRequestLinkSd: () -> Unit,
    onRequestImportZip: (RestoreConflictStrategy) -> Unit,
    onInstallRestoredApp: (RestoredAppPackage) -> Unit,
    onInstallSingleApk: (File) -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onRequestRuntimePermissions: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: StowTab.BACKUP.route
    val isSettingsRoute = currentRoute == ROUTE_SETTINGS
    val useRail = windowWidthSizeClass != WindowWidthSizeClass.Compact
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    var showVaultPassphraseDialog by remember { mutableStateOf(false) }
    var showBackupPicker by remember { mutableStateOf(false) }
    var oneTimeItems by remember { mutableStateOf<Set<String>?>(null) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    fun navigateToTab(tab: StowTab) {
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(Unit) {
        navController.currentBackStackEntryFlow.first() // The graph must exist before navigating.
        viewModel.openScreenEvents.collect { screen ->
            navigateToTab(
                when (screen) {
                    StowScreen.TARGETS -> StowTab.TARGETS
                    StowScreen.RESTORE -> StowTab.RESTORE
                    StowScreen.HISTORY -> StowTab.HISTORY
                }
            )
        }
    }

    LaunchedEffect(Unit) {
        viewModel.installApkEvents.collect { apkFile ->
            onInstallSingleApk(apkFile)
        }
    }

    StowTheme(
        themePreference = state.settings.themePreference,
        useDynamicColor = state.settings.useDynamicColor
    ) {
        val activeTab = StowTab.entries.firstOrNull { it.route == currentRoute } ?: StowTab.BACKUP

        Row(modifier = Modifier.fillMaxSize()) {
            if (useRail && !isSettingsRoute) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxHeight()
                ) {
                    Spacer(Modifier.weight(0.15f))
                    StowTab.entries.forEach { tab ->
                        val selected = activeTab == tab
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateToTab(tab) },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
            }

            Scaffold(
                modifier = Modifier
                    .weight(1f)
                    .then(if (!isSettingsRoute) Modifier.nestedScroll(scrollBehavior.nestedScrollConnection) else Modifier),
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    if (!isSettingsRoute) {
                        TopAppBar(
                            scrollBehavior = scrollBehavior,
                            title = {
                                Text(
                                    text = if (activeTab == StowTab.BACKUP) "Stow" else activeTab.label,
                                    style = if (activeTab == StowTab.BACKUP) {
                                        MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold)
                                    } else {
                                        MaterialTheme.typography.headlineSmall
                                    },
                                    color = if (activeTab == StowTab.BACKUP) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onBackground
                                    }
                                )
                            },
                            actions = {
                                if (activeTab == StowTab.BACKUP) {
                                    val isZip = state.settings.archivePackaging == ArchivePackaging.COMPRESSED_ARCHIVE
                                    val isEncrypted = state.settings.encryptBackups
                                    AssistChip(
                                        onClick = {
                                            val next = if (isZip) ArchivePackaging.FOLDER_MIRROR else ArchivePackaging.COMPRESSED_ARCHIVE
                                            viewModel.setArchivePackaging(next)
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Archive packaging: ${next.label}")
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = when {
                                                    isEncrypted -> Icons.Rounded.Lock
                                                    isZip -> Icons.Rounded.FolderZip
                                                    else -> Icons.Rounded.FolderOpen
                                                },
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        label = { Text(state.settings.shortFormatChipLabel) },
                                        colors = AssistChipDefaults.assistChipColors(
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            leadingIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        ),
                                        border = null
                                    )
                                    Spacer(Modifier.width(4.dp))
                                }
                                IconButton(onClick = { navController.navigate(ROUTE_SETTINGS) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Settings,
                                        contentDescription = "Backup settings",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background,
                                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            )
                        )
                    }
                },
                floatingActionButton = {
                    if (!isSettingsRoute && activeTab == StowTab.BACKUP && !state.activeTransfer.isActive) {
                        val hasSelectedDest = state.selectedDestination != null
                        val portalLive = state.wifiPortal.isRunning
                        val ctaText = when {
                            hasSelectedDest && state.totalDeltaBytes > 0L && state.latestBackup != null ->
                                "Back up +${Formatters.bytes(state.totalDeltaBytes)}"
                            hasSelectedDest -> "Back up now"
                            portalLive -> "Open Portal"
                            else -> "Link Target"
                        }
                        val ctaIcon = when {
                            hasSelectedDest -> Icons.Rounded.SaveAlt
                            portalLive -> Icons.Rounded.Wifi
                            else -> Icons.Rounded.AddLink
                        }
                        ExtendedFloatingActionButton(
                            onClick = {
                                if (!hasSelectedDest) {
                                    navigateToTab(StowTab.TARGETS)
                                } else if (state.settings.storageFormat == StorageFormat.ENCRYPTED_VAULT) {
                                    oneTimeItems = null
                                    showVaultPassphraseDialog = true
                                } else {
                                    viewModel.startBackup(null)
                                }
                            },
                            icon = { Icon(ctaIcon, contentDescription = null) },
                            text = { Text(ctaText) },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                },
                bottomBar = {
                    if (!useRail && !isSettingsRoute) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            tonalElevation = 0.dp
                        ) {
                            StowTab.entries.forEach { tab ->
                                val selected = activeTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateToTab(tab) },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label, maxLines = 1) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = StowTab.BACKUP.route,
                        enterTransition = { fadeIn() },
                        exitTransition = { fadeOut() },
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 720.dp)
                    ) {
                        composable(StowTab.BACKUP.route) {
                            BackupScreen(
                                state = state,
                                onRefreshScan = viewModel::refreshDeviceState,
                                onSelectDestination = viewModel::selectDestination,
                                onLinkUsbDrive = onRequestLinkUsb,
                                onLinkSdCard = onRequestLinkSd,
                                onOpenTargets = { navigateToTab(StowTab.TARGETS) },
                                onOpenHistory = { navigateToTab(StowTab.HISTORY) },
                                onToggleCategory = viewModel::toggleCategory,
                                onChooseItems = {
                                    viewModel.loadBackupItems()
                                    showBackupPicker = true
                                },
                                onGrantAllFiles = onRequestAllFilesAccess,
                                onGrantRuntimePermissions = onRequestRuntimePermissions,
                                onTogglePause = viewModel::togglePauseBackup,
                                onCancelTransfer = viewModel::cancelBackup,
                                onCancelRestore = viewModel::cancelRestore,
                                onDismissTransfer = viewModel::dismissCompletedTransfer,
                                contentPadding = innerPadding
                            )
                        }

                        composable(StowTab.TARGETS.route) {
                            TargetsScreen(
                                state = state,
                                onLinkUsbDrive = onRequestLinkUsb,
                                onLinkSdCard = onRequestLinkSd,
                                onRefreshVolumes = viewModel::refreshDeviceState,
                                onSelectDestination = viewModel::selectDestination,
                                onDeleteDestination = viewModel::deleteDestination,
                                onToggleWiFiPortal = viewModel::toggleWiFiPortal,
                                onSaveNetworkProfile = viewModel::saveNetworkProfile,
                                onTestNetworkProfile = viewModel::testNetworkProfile,
                                onClearNetworkTest = viewModel::clearNetworkTestStatus,
                                onCancelRestore = viewModel::cancelRestore,
                                onDismissRestoreStatus = viewModel::dismissCompletedTransfer,
                                onCopiedNotice = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                                contentPadding = innerPadding
                            )
                        }

                        composable(StowTab.RESTORE.route) {
                            RestoreScreen(
                                state = state,
                                onSelectDestination = viewModel::selectDestination,
                                onBrowseFolderViaSaf = onRequestLinkUsb,
                                onImportZipBackup = onRequestImportZip,
                                onInstallRestoredApp = onInstallRestoredApp,
                                onReloadSnapshots = { viewModel.loadSnapshotsForDestination() },
                                onVerifySnapshot = viewModel::auditSnapshot,
                                onStartRestore = viewModel::startRestore,
                                onDeleteSnapshot = viewModel::deleteSnapshot,
                                onCancelRestore = viewModel::cancelRestore,
                                onDismissRestoreStatus = viewModel::dismissCompletedTransfer,
                                onDeleteAllRestoredFiles = viewModel::deleteAllRestoredFiles,
                                contentPadding = innerPadding
                            )
                        }

                        composable(StowTab.HISTORY.route) {
                            HistoryScreen(
                                state = state,
                                onDeleteRun = viewModel::deleteHistoryRun,
                                onCopiedNotice = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                                contentPadding = innerPadding
                            )
                        }

                        composable(ROUTE_SETTINGS) {
                            SettingsScreen(
                                state = state,
                                onBack = { navController.popBackStack() },
                                onSetPackaging = viewModel::setArchivePackaging,
                                onSetCompression = viewModel::setCompressionMode,
                                onSetEncryptBackups = viewModel::setEncryptBackups,
                                onSetMode = viewModel::setBackupMode,
                                onSetVerifySha256 = viewModel::setVerifySha256,
                                onToggleCustomFolder = viewModel::toggleCustomFolder,
                                onSetMaxFileBytes = viewModel::setMaxFileBytes,
                                onSetSchedule = viewModel::setScheduleCadence,
                                onSetWifiOnly = viewModel::setWifiOnlyForNetwork,
                                onSetTheme = viewModel::setThemePreference,
                                onSetDynamicColor = viewModel::setUseDynamicColor,
                                onCheckForUpdates = { viewModel.checkForUpdates(userInitiated = true) },
                                onGrantAllFiles = onRequestAllFilesAccess,
                                onGrantRuntimePermissions = onRequestRuntimePermissions
                            )
                        }
                    }
                }
            }
        }

        state.availableUpdate?.let { update ->
            AlertDialog(
                onDismissRequest = { if (!state.isDownloadingUpdate) viewModel.dismissUpdatePrompt() },
                icon = { Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                title = { Text("Update available: v${update.latestVersion}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Installed: v${update.currentVersion} → New: v${update.latestVersion}" +
                                if (update.apkSizeBytes > 0L) " (${Formatters.bytes(update.apkSizeBytes)})" else "",
                            style = StowMonoLabel,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = update.releaseNotes.take(400),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (state.isDownloadingUpdate) {
                            LinearProgressIndicator(
                                progress = { state.updateDownloadPercent / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(999.dp))
                            )
                            Text(
                                text = "Downloading APK… ${state.updateDownloadPercent}%",
                                style = StowMonoLabel,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        enabled = !state.isDownloadingUpdate && update.apkDownloadUrl != null,
                        onClick = viewModel::downloadAndInstallUpdate
                    ) {
                        Text(if (state.isDownloadingUpdate) "Downloading…" else "Download & Install")
                    }
                },
                dismissButton = {
                    TextButton(
                        enabled = !state.isDownloadingUpdate,
                        onClick = viewModel::dismissUpdatePrompt
                    ) {
                        Text("Later")
                    }
                }
            )
        }

        if (showBackupPicker) {
            val items = state.backupItems
            ItemPicker(
                title = stringResource(R.string.picker_backup_title),
                items = items,
                initiallyTicked = remember(items) { items?.let(viewModel::defaultTicks).orEmpty() },
                onDismiss = { showBackupPicker = false }
            ) { ticked ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = ticked.isNotEmpty() && !state.activeTransfer.isActive,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            showBackupPicker = false
                            if (state.selectedDestination == null) {
                                navigateToTab(StowTab.TARGETS)
                            } else if (state.settings.storageFormat == StorageFormat.ENCRYPTED_VAULT) {
                                oneTimeItems = ticked
                                showVaultPassphraseDialog = true
                            } else {
                                viewModel.startBackup(null, ticked)
                            }
                        }
                    ) { Text(stringResource(R.string.picker_backup_once)) }
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            viewModel.saveDefaultSelection(ticked)
                            showBackupPicker = false
                        }
                    ) { Text(stringResource(R.string.picker_save_default)) }
                    Text(
                        text = stringResource(R.string.picker_backup_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (showVaultPassphraseDialog) {
            PassphrasePromptDialog(
                title = "Encrypt Backup Vault",
                subtitle = "Choose a passphrase for AES-256-GCM encryption. Keep it safe — Stow cannot recover a lost passphrase.",
                confirmPassphrase = true,
                confirmLabel = "Start Encrypted Backup",
                onDismiss = { showVaultPassphraseDialog = false },
                onConfirm = { pass ->
                    showVaultPassphraseDialog = false
                    viewModel.startBackup(pass, oneTimeItems)
                }
            )
        }
    }
}
