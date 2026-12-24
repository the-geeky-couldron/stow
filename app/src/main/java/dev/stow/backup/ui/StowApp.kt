package dev.stow.backup.ui

import androidx.annotation.StringRes
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.style.TextOverflow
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
import dev.stow.backup.ui.components.ItemPicker
import dev.stow.backup.ui.components.PassphrasePromptDialog
import dev.stow.backup.ui.components.UpdateDialog
import dev.stow.backup.ui.screens.BackupScreen
import dev.stow.backup.ui.screens.HistoryScreen
import dev.stow.backup.ui.screens.RestoreScreen
import dev.stow.backup.ui.screens.SettingsScreen
import dev.stow.backup.ui.screens.SetupScreen
import dev.stow.backup.ui.screens.TargetsScreen
import dev.stow.backup.ui.theme.StowTheme
import dev.stow.backup.util.Formatters
import dev.stow.backup.util.tr
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class StowTab(
    val route: String,
    @StringRes private val labelRes: Int,
    val icon: ImageVector
) {
    BACKUP("backup", R.string.direction_backup, Icons.Rounded.Inventory2),
    TARGETS("targets", R.string.tab_targets, Icons.Rounded.Usb),
    RESTORE("restore", R.string.direction_restore, Icons.Rounded.Unarchive),
    HISTORY("history", R.string.shortcut_history, Icons.AutoMirrored.Rounded.ReceiptLong);

    val label: String get() = tr(labelRes)
}

private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_SETUP = "setup"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StowApp(
    viewModel: StowViewModel,
    windowWidthSizeClass: WindowWidthSizeClass,
    onRequestLinkUsb: () -> Unit,
    onRequestLinkSd: () -> Unit,
    onRequestImportZip: (RestoreConflictStrategy) -> Unit,
    onInstallRestoredApp: (RestoredAppPackage) -> Unit,
    onAddMessageFile: () -> Unit,
    onStartMessages: () -> Unit,
    onSwitchMessagingAppBack: () -> Unit,
    onInstallSingleApk: (File) -> Unit,
    onChooseLanguage: (String?) -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onRequestRuntimePermissions: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: StowTab.BACKUP.route
    // These two bring their own top bar with a way back.
    val isSettingsRoute = currentRoute == ROUTE_SETTINGS || currentRoute == ROUTE_SETUP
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

    fun openSetup() {
        navController.navigate(ROUTE_SETUP) { launchSingleTop = true }
    }

    LaunchedEffect(Unit) {
        navController.currentBackStackEntryFlow.first() // The graph must exist before navigating.
        viewModel.openScreenEvents.collect { screen ->
            when (screen) {
                StowScreen.TARGETS -> navigateToTab(StowTab.TARGETS)
                StowScreen.RESTORE -> navigateToTab(StowTab.RESTORE)
                StowScreen.HISTORY -> navigateToTab(StowTab.HISTORY)
                StowScreen.SETUP -> openSetup()
            }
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
                                                snackbarHostState.showSnackbar(tr(R.string.packaging_changed, next.label))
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
                                        contentDescription = tr(R.string.settings_title),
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
                                tr(R.string.cta_backup_new, Formatters.bytes(state.totalDeltaBytes))
                            hasSelectedDest -> tr(R.string.cta_backup)
                            portalLive -> tr(R.string.cta_portal)
                            else -> tr(R.string.cta_link)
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
                                    label = {
                                        // Four tabs share the width, so long names in some languages get smaller letters.
                                        Text(
                                            text = tab.label,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontSize = if (tab.label.length > 12) 10.sp else TextUnit.Unspecified,
                                            letterSpacing = if (tab.label.length > 12) 0.sp else TextUnit.Unspecified
                                        )
                                    },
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
                                onOpenSetup = ::openSetup,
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
                                onOpenSetup = ::openSetup,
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

                        composable(ROUTE_SETUP) {
                            SetupScreen(
                                state = state,
                                onBack = { navController.popBackStack() },
                                onGrantAllFiles = onRequestAllFilesAccess,
                                onGrantRuntimePermissions = onRequestRuntimePermissions,
                                onSelectDestination = viewModel::selectDestination,
                                onLinkFolder = onRequestLinkUsb,
                                onImportZip = onRequestImportZip,
                                onOpenRestore = { navigateToTab(StowTab.RESTORE) },
                                onOpenComputerLink = { navigateToTab(StowTab.TARGETS) },
                                onReloadSnapshots = { viewModel.loadSnapshotsForDestination() },
                                onStartRestore = viewModel::startRestore,
                                onCancelRestore = viewModel::cancelRestore,
                                onDismissRestoreStatus = viewModel::dismissCompletedTransfer,
                                onAddMessageFile = onAddMessageFile,
                                onStartMessages = onStartMessages,
                                onCancelMessages = viewModel::cancelMessageImport,
                                onSwitchBack = onSwitchMessagingAppBack,
                                onInstallApp = onInstallRestoredApp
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
                                onChooseLanguage = onChooseLanguage,
                                onCheckForUpdates = { viewModel.checkForUpdates() },
                                onSetAutoUpdateCheck = viewModel::setAutoUpdateCheck,
                                onGrantAllFiles = onRequestAllFilesAccess,
                                onGrantRuntimePermissions = onRequestRuntimePermissions
                            )
                        }
                    }
                }
            }
        }

        state.availableUpdate?.let { update ->
            UpdateDialog(
                state = state,
                update = update,
                onInstall = viewModel::downloadAndInstallUpdate,
                onCancelDownload = viewModel::cancelUpdateDownload,
                onSkip = viewModel::skipUpdate,
                onLater = viewModel::dismissUpdatePrompt
            )
        }

        if (showBackupPicker) {
            val items = state.backupItems
            ItemPicker(
                title = tr(R.string.picker_backup_title),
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
                    ) { Text(tr(R.string.picker_backup_once)) }
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            viewModel.saveDefaultSelection(ticked)
                            showBackupPicker = false
                        }
                    ) { Text(tr(R.string.picker_save_default)) }
                    Text(
                        text = tr(R.string.picker_backup_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (showVaultPassphraseDialog) {
            PassphrasePromptDialog(
                title = tr(R.string.encrypt_title),
                subtitle = tr(R.string.encrypt_hint),
                confirmPassphrase = true,
                confirmLabel = tr(R.string.encrypt_start),
                onDismiss = { showVaultPassphraseDialog = false },
                onConfirm = { pass ->
                    showVaultPassphraseDialog = false
                    viewModel.startBackup(pass, oneTimeItems)
                }
            )
        }
    }
}

