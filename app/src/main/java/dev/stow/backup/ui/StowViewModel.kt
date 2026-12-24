package dev.stow.backup.ui

import android.app.Application
import android.net.Uri
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.stow.backup.BuildConfig
import dev.stow.backup.R
import dev.stow.backup.StowApplication
import dev.stow.backup.engine.ApkInstaller
import dev.stow.backup.engine.AppUpdateInfo
import dev.stow.backup.engine.RestoredAppPackage
import dev.stow.backup.data.db.BackupIssueEntity
import dev.stow.backup.data.db.BackupRunEntity
import dev.stow.backup.data.model.ActiveTransferState
import dev.stow.backup.data.model.ArchivePackaging
import dev.stow.backup.data.model.BackupCategory
import dev.stow.backup.data.model.BackupDestination
import dev.stow.backup.data.model.BackupMode
import dev.stow.backup.data.model.CategoryScanSummary
import dev.stow.backup.data.model.CompressionMode
import dev.stow.backup.data.model.DestinationType
import dev.stow.backup.data.model.IntegrityAuditResult
import dev.stow.backup.data.model.PermissionOverview
import dev.stow.backup.data.model.RestoreConflictStrategy
import dev.stow.backup.data.model.RestoredFilesSummary
import dev.stow.backup.data.model.SnapshotSummary
import dev.stow.backup.data.model.StorageFormat
import dev.stow.backup.data.model.StorageVolumeInfo
import dev.stow.backup.data.model.WiFiPortalState
import dev.stow.backup.data.prefs.ScheduleCadence
import dev.stow.backup.data.prefs.StowSettings
import dev.stow.backup.data.prefs.ThemePreference
import dev.stow.backup.engine.BackupForegroundService
import dev.stow.backup.engine.BackupHealth
import dev.stow.backup.engine.BackupSelection
import dev.stow.backup.engine.ChecksumMismatchException
import dev.stow.backup.engine.PickerItem
import dev.stow.backup.engine.PickerTree
import dev.stow.backup.engine.SnapshotCleanup
import dev.stow.backup.engine.BackupSinkFactory
import dev.stow.backup.engine.ScheduledBackupWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class StowUiState(
    val settings: StowSettings = StowSettings(),
    val permissions: PermissionOverview = PermissionOverview(false, false, false, false, false, false, false),
    val categories: List<CategoryScanSummary> = emptyList(),
    val isScanning: Boolean = true,
    val detectedVolumes: List<StorageVolumeInfo> = emptyList(),
    val destinations: List<BackupDestination> = emptyList(),
    val latestBackup: BackupRunEntity? = null,
    val history: List<BackupRunEntity> = emptyList(),
    val issuesByRunId: Map<String, List<BackupIssueEntity>> = emptyMap(),
    val activeTransfer: ActiveTransferState = ActiveTransferState(),
    val activeRestore: ActiveTransferState = ActiveTransferState(),
    val wifiPortal: WiFiPortalState = WiFiPortalState(),
    val discoveredSnapshots: List<SnapshotSummary> = emptyList(),
    val isLoadingSnapshots: Boolean = false,
    val snapshotError: String? = null,
    val auditResult: IntegrityAuditResult? = null,
    val isAuditing: Boolean = false,
    val availableCustomFolders: List<File> = emptyList(),
    val restoredApps: List<RestoredAppPackage> = emptyList(),
    val restoredFilesSummary: RestoredFilesSummary = RestoredFilesSummary(),
    val isDeletingRestored: Boolean = false,
    val availableUpdate: AppUpdateInfo? = null,
    val isCheckingUpdate: Boolean = false,
    val isDownloadingUpdate: Boolean = false,
    val updateDownloadPercent: Int = 0,
    val updateCheckMessage: String? = null,
    val updateError: String? = null,
    val networkTestStatus: String? = null,
    val isTestingNetwork: Boolean = false,
    /** Everything on the phone that can be picked for a backup; null until it has been read. */
    val backupItems: List<PickerItem>? = null,
    val isDeletingSnapshot: Boolean = false
) {
    val isTransferring: Boolean
        get() = activeTransfer.isActive || activeRestore.isActive

    val health: BackupHealth
        get() = BackupHealth.of(history, settings.scheduleCadence.intervalHours, System.currentTimeMillis())

    val selectedDestination: BackupDestination?
        get() = destinations.firstOrNull { it.id == settings.selectedDestinationId }
            ?: destinations.firstOrNull { it.isAvailable }
            ?: destinations.firstOrNull()

    val totalEnabledBytes: Long
        get() = categories.filter { it.enabled }.sumOf { it.totalBytes }

    val totalEnabledFiles: Int
        get() = categories.filter { it.enabled }.sumOf { it.itemCount }

    val totalLeftOut: Int
        get() = categories.filter { it.enabled }.sumOf { it.leftOutCount }

    val totalDeltaBytes: Long
        get() = categories.filter { it.enabled }.sumOf { it.deltaBytes }

    val totalDeltaFiles: Int
        get() = categories.filter { it.enabled }.sumOf { it.deltaItemCount }
}

enum class StowScreen { TARGETS, RESTORE, HISTORY }

class StowViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as StowApplication).container

    private val _uiState = MutableStateFlow(StowUiState())
    val uiState: StateFlow<StowUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    // Buffered until the UI is ready, so a shortcut that cold-starts the app is not lost.
    private val _openScreenEvents = Channel<StowScreen>(Channel.BUFFERED)
    val openScreenEvents: Flow<StowScreen> = _openScreenEvents.receiveAsFlow()

    fun openScreen(screen: StowScreen) {
        _openScreenEvents.trySend(screen)
    }

    private val _installApkEvents = MutableSharedFlow<File>(extraBufferCapacity = 2)
    val installApkEvents: SharedFlow<File> = _installApkEvents.asSharedFlow()

    private var updateJob: Job? = null

    init {
        observeCoreFlows()
        refreshDeviceState()
        checkForUpdatesAutomatically()
    }

    private fun observeCoreFlows() {
        viewModelScope.launch {
            combine(
                container.preferences.settingsFlow,
                container.repository.observeDestinations(),
                container.repository.observeLatestBackup(),
                container.repository.observeHistory(),
                container.repository.observeAllIssues()
            ) { settings, dests, latest, history, issues ->
                Tuple5(settings, dests, latest, history, issues)
            }.collect { (settings, dests, latest, history, issues) ->
                val prevSelected = _uiState.value.settings.selectedDestinationId
                val prevEnabled = _uiState.value.settings.enabledCategories
                val prevSelection = _uiState.value.settings.selection
                _uiState.update {
                    it.copy(
                        settings = settings,
                        destinations = dests,
                        latestBackup = latest,
                        history = history,
                        issuesByRunId = issues
                    )
                }
                if (prevSelected != settings.selectedDestinationId || prevEnabled != settings.enabledCategories ||
                    prevSelection != settings.selection
                ) {
                    rescanCategoriesOnly(settings)
                }
            }
        }

        viewModelScope.launch {
            container.backupEngine.transferState.collect { transfer ->
                val wasActive = _uiState.value.activeTransfer.isActive
                _uiState.update { it.copy(activeTransfer = transfer) }
                if (wasActive && !transfer.isActive) {
                    refreshDeviceState()
                }
            }
        }

        viewModelScope.launch {
            container.restoreEngine.restoreState.collect { restore ->
                val wasActive = _uiState.value.activeRestore.isActive
                _uiState.update { it.copy(activeRestore = restore) }
                if (wasActive && !restore.isActive) {
                    refreshRestoredFilesSummary()
                }
            }
        }

        viewModelScope.launch {
            container.database.restoredFileDao().observeAll().collect {
                refreshRestoredFilesSummary()
            }
        }

        viewModelScope.launch {
            ApkInstaller.installEvents.collect { msg ->
                _messages.tryEmit(msg)
            }
        }

        viewModelScope.launch {
            container.wifiPortalServer.state.collect { portal ->
                _uiState.update { it.copy(wifiPortal = portal) }
            }
        }
    }

    fun refreshDeviceState() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true) }
            val perms = container.scanner.checkPermissions()
            val volumes = container.scanner.detectStorageVolumes()
            val folders = withContext(Dispatchers.IO) { container.scanner.listTopLevelInternalFolders() }
            val settings = _uiState.value.settings
            val indexed = settings.selectedDestinationId?.let {
                container.repository.getIndexedFilesForDestination(it)
            } ?: container.repository.getAllIndexedFiles()
            val categories = container.scanner.scanAllCategories(
                enabledCategoryIds = settings.enabledCategories,
                customFolders = settings.customFolderPaths,
                indexedFiles = indexed,
                selection = settings.selection
            )
            val restoredSummary = container.restoreEngine.getRestoredFilesSummary()
            val discoveredApps = withContext(Dispatchers.IO) {
                ApkInstaller.discoverRestoredApps(
                    Environment.getExternalStorageDirectory(),
                    getApplication<Application>().packageManager
                )
            }
            _uiState.update {
                it.copy(
                    permissions = perms,
                    detectedVolumes = volumes,
                    availableCustomFolders = folders,
                    categories = categories,
                    restoredApps = discoveredApps,
                    restoredFilesSummary = restoredSummary,
                    isScanning = false
                )
            }
        }
    }

    fun refreshRestoredFilesSummary() {
        viewModelScope.launch {
            val summary = container.restoreEngine.getRestoredFilesSummary()
            val discoveredApps = withContext(Dispatchers.IO) {
                ApkInstaller.discoverRestoredApps(
                    Environment.getExternalStorageDirectory(),
                    getApplication<Application>().packageManager
                )
            }
            _uiState.update { it.copy(restoredFilesSummary = summary, restoredApps = discoveredApps) }
        }
    }

    fun deleteAllRestoredFiles() {
        viewModelScope.launch {
            _uiState.update { it.copy(isDeletingRestored = true) }
            runCatching {
                container.restoreEngine.deleteAllRestoredFiles()
            }.onSuccess { result ->
                _uiState.update {
                    it.copy(
                        isDeletingRestored = false,
                        restoredApps = emptyList(),
                        restoredFilesSummary = RestoredFilesSummary()
                    )
                }
                refreshDeviceState()
                val msg = if (result.deletedFiles == 0) {
                    "No restored files found on this phone"
                } else {
                    "Deleted ${dev.stow.backup.util.Formatters.count(result.deletedFiles)} restored file(s) · freed ${dev.stow.backup.util.Formatters.bytes(result.freedBytes)}"
                }
                _messages.tryEmit(msg)
            }.onFailure { err ->
                _uiState.update { it.copy(isDeletingRestored = false) }
                _messages.tryEmit("Delete failed: ${err.message ?: "unexpected error"}")
            }
        }
    }

    private fun rescanCategoriesOnly(settings: StowSettings) {
        viewModelScope.launch {
            val indexed = settings.selectedDestinationId?.let {
                container.repository.getIndexedFilesForDestination(it)
            } ?: container.repository.getAllIndexedFiles()
            val categories = container.scanner.scanAllCategories(
                enabledCategoryIds = settings.enabledCategories,
                customFolders = settings.customFolderPaths,
                indexedFiles = indexed,
                selection = settings.selection
            )
            _uiState.update { it.copy(categories = categories, isScanning = false) }
        }
    }

    fun selectDestination(destinationId: String) {
        viewModelScope.launch {
            container.preferences.setSelectedDestinationId(destinationId)
            val dest = _uiState.value.destinations.firstOrNull { it.id == destinationId }
            if (dest != null) {
                loadSnapshotsForDestination(dest)
            }
        }
    }

    fun onSafFolderLinked(uri: Uri, type: DestinationType) {
        viewModelScope.launch {
            val saved = container.repository.saveSafDestination(uri, type)
            container.preferences.setSelectedDestinationId(saved.id)
            refreshDeviceState()
            loadSnapshotsForDestination(saved)
            _messages.tryEmit("Linked ${saved.name} (${saved.type.label})")
        }
    }

    fun saveNetworkProfile(
        name: String,
        type: DestinationType,
        host: String,
        port: Int,
        shareName: String?,
        remotePath: String,
        username: String,
        password: String
    ) {
        viewModelScope.launch {
            val saved = container.repository.saveNetworkDestination(
                name = name,
                type = type,
                host = host,
                port = port,
                shareName = shareName,
                remotePath = remotePath,
                username = username,
                password = password
            )
            container.preferences.setSelectedDestinationId(saved.id)
            _uiState.update { it.copy(networkTestStatus = null) }
            _messages.tryEmit("Saved ${saved.name}")
        }
    }

    fun testNetworkProfile(
        type: DestinationType,
        host: String,
        port: Int,
        shareName: String?,
        remotePath: String,
        username: String,
        password: String
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingNetwork = true, networkTestStatus = null) }
            val probe = BackupDestination(
                id = "probe",
                name = host,
                type = type,
                host = host,
                port = port,
                shareName = shareName,
                remotePath = remotePath,
                username = username,
                password = password
            )
            val result = withContext(Dispatchers.IO) {
                BackupSinkFactory.testNetworkConnection(probe)
            }
            _uiState.update {
                it.copy(
                    isTestingNetwork = false,
                    networkTestStatus = result.fold(
                        onSuccess = { msg -> "Success: $msg" },
                        onFailure = { err -> "Failed: ${err.message ?: "Unable to reach host"}" }
                    )
                )
            }
        }
    }

    fun clearNetworkTestStatus() {
        _uiState.update { it.copy(networkTestStatus = null) }
    }

    fun deleteDestination(id: String) {
        viewModelScope.launch {
            container.repository.deleteDestination(id)
            if (_uiState.value.settings.selectedDestinationId == id) {
                container.preferences.setSelectedDestinationId(null)
            }
            _messages.tryEmit("Destination removed")
        }
    }

    fun toggleCategory(category: BackupCategory, enabled: Boolean) {
        viewModelScope.launch {
            container.preferences.setCategoryEnabled(category, enabled)
        }
    }

    fun loadBackupItems() {
        _uiState.update { it.copy(backupItems = null) }
        viewModelScope.launch {
            val folders = _uiState.value.settings.customFolderPaths
            val items = withContext(Dispatchers.IO) {
                val summaries = container.scanner.scanAllCategories(emptySet(), folders, emptyList())
                val exports = summaries
                    .filter { it.category in PickerTree.STRUCTURED && it.permissionGranted && it.itemCount > 0 }
                    .map {
                        val key = it.category.folderName
                        PickerItem(it.category, key, it.category.title, it.totalBytes, listOf(key))
                    }
                val perms = container.scanner.checkPermissions()
                val files = BackupCategory.entries.filter { it !in PickerTree.STRUCTURED }
                    .flatMap { container.scanner.collectCategoryFiles(it, folders, perms) }
                PickerTree.fromScan(files) + exports
            }
            _uiState.update { it.copy(backupItems = items) }
        }
    }

    /** What the saved settings back up today, as ticks in the picker. */
    fun defaultTicks(items: List<PickerItem>): Set<String> {
        val settings = _uiState.value.settings
        val rules = BackupSelection(excluded = settings.excludedItems)
        return items
            .filter { it.category.id in settings.enabledCategories && rules.includes(it.key, it.sizeBytes) }
            .mapTo(mutableSetOf()) { it.key }
    }

    fun saveDefaultSelection(ticked: Set<String>) {
        val items = _uiState.value.backupItems ?: return
        val settings = _uiState.value.settings
        val present = items.groupBy { it.category }
        // Categories with nothing on the phone right now keep whatever setting they had.
        val enabled = BackupCategory.entries.filterTo(mutableSetOf()) { cat ->
            present[cat]?.any { it.key in ticked } ?: (cat.id in settings.enabledCategories)
        }
        val excluded = BackupSelection.exclusionsFrom(items, ticked, settings.excludedItems)
        viewModelScope.launch {
            container.preferences.setDefaultSelection(enabled, excluded)
            _messages.tryEmit("Saved. Every backup will use this choice.")
        }
    }

    fun setMaxFileBytes(limit: Long?) {
        viewModelScope.launch { container.preferences.setMaxFileBytes(limit) }
    }

    fun setArchivePackaging(packaging: ArchivePackaging) {
        viewModelScope.launch { container.preferences.setArchivePackaging(packaging) }
    }

    fun setCompressionMode(mode: CompressionMode) {
        viewModelScope.launch { container.preferences.setCompressionMode(mode) }
    }

    fun setEncryptBackups(encrypted: Boolean) {
        viewModelScope.launch { container.preferences.setEncryptBackups(encrypted) }
    }

    fun setStorageFormat(format: StorageFormat) {
        viewModelScope.launch {
            container.preferences.setEncryptBackups(format == StorageFormat.ENCRYPTED_VAULT)
        }
    }

    fun setBackupMode(mode: BackupMode) {
        viewModelScope.launch { container.preferences.setBackupMode(mode) }
    }

    fun setVerifySha256(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setVerifySha256(enabled) }
    }

    fun toggleCustomFolder(path: String) {
        viewModelScope.launch {
            val current = _uiState.value.settings.customFolderPaths
            if (path in current) container.preferences.removeCustomFolder(path)
            else container.preferences.addCustomFolder(path)
            refreshDeviceState()
        }
    }

    fun setThemePreference(pref: ThemePreference) {
        viewModelScope.launch { container.preferences.setThemePreference(pref) }
    }

    fun setUseDynamicColor(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setUseDynamicColor(enabled) }
    }

    fun setScheduleCadence(cadence: ScheduleCadence) {
        viewModelScope.launch {
            container.preferences.setScheduleCadence(cadence)
            ScheduledBackupWorker.schedule(getApplication(), cadence, _uiState.value.settings.wifiOnlyForNetwork)
            _messages.tryEmit(
                if (cadence == ScheduleCadence.OFF) "Scheduled backups turned off"
                else "Scheduled backup set: ${cadence.label}"
            )
        }
    }

    fun setWifiOnlyForNetwork(enabled: Boolean) {
        viewModelScope.launch {
            container.preferences.setWifiOnlyForNetwork(enabled)
            ScheduledBackupWorker.schedule(getApplication(), _uiState.value.settings.scheduleCadence, enabled)
        }
    }

    fun startBackup(passphrase: String? = null, onlyThese: Set<String>? = null) {
        val dest = _uiState.value.selectedDestination
        if (dest == null) {
            _messages.tryEmit("Link a USB drive, microSD card, or Computer folder first.")
            return
        }
        if (dest.type == DestinationType.COMPUTER_WIFI) {
            toggleWiFiPortal()
            return
        }
        if (!dest.isAvailable) {
            _messages.tryEmit("${dest.name} is not currently mounted. Reconnect it and try again.")
            return
        }
        val enabled = _uiState.value.categories.filter { it.enabled }
        if (enabled.isEmpty() && onlyThese == null) {
            _messages.tryEmit("Enable at least one category to back up.")
            return
        }
        BackupForegroundService.startBackup(
            getApplication(), dest.id, passphrase, onlyThese?.let { BackupSelection(only = it) }
        )
    }

    fun togglePauseBackup() {
        container.backupEngine.togglePause()
    }

    fun cancelBackup() {
        container.backupEngine.requestCancel()
    }

    fun cancelRestore() {
        container.restoreEngine.requestCancel()
    }

    fun dismissCompletedTransfer() {
        container.backupEngine.resetIdle()
        container.restoreEngine.resetIdle()
    }

    fun toggleWiFiPortal() {
        val current = _uiState.value.wifiPortal
        if (current.isRunning) {
            container.wifiPortalServer.stop()
            _messages.tryEmit("Computer Link stopped")
        } else {
            val s = _uiState.value.settings
            container.wifiPortalServer.start(s.wifiPortalPort, s.customFolderPaths, s.compressionMode)
            _messages.tryEmit("Computer Link active (USB-C & Wi-Fi)")
        }
    }

    fun activateComputerLinkForUsbBridge() {
        val s = _uiState.value.settings
        if (!_uiState.value.wifiPortal.isRunning) {
            container.wifiPortalServer.start(s.wifiPortalPort, s.customFolderPaths, s.compressionMode)
        }
        openScreen(StowScreen.TARGETS)
    }

    fun loadSnapshotsForDestination(destination: BackupDestination? = _uiState.value.selectedDestination) {
        if (destination == null) {
            _uiState.update { it.copy(discoveredSnapshots = emptyList(), snapshotError = null) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingSnapshots = true, snapshotError = null, auditResult = null) }
            val result = container.restoreEngine.listSnapshots(destination)
            result.fold(
                onSuccess = { list ->
                    _uiState.update {
                        it.copy(
                            discoveredSnapshots = list,
                            isLoadingSnapshots = false,
                            snapshotError = null
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            discoveredSnapshots = emptyList(),
                            isLoadingSnapshots = false,
                            snapshotError = err.message ?: "Could not inspect destination"
                        )
                    }
                }
            )
        }
    }

    fun deleteSnapshot(destination: BackupDestination, snapshot: SnapshotSummary) {
        if (_uiState.value.isDeletingSnapshot) return
        viewModelScope.launch {
            _uiState.update { it.copy(isDeletingSnapshot = true) }
            val result = container.restoreEngine.deleteSnapshot(destination, snapshot)
            _uiState.update { it.copy(isDeletingSnapshot = false) }
            val app = getApplication<Application>()
            _messages.tryEmit(
                result.fold(
                    onSuccess = { check ->
                        when (check) {
                            SnapshotCleanup.Check.Safe -> app.getString(R.string.snapshot_deleted)
                            is SnapshotCleanup.Check.NeededBy -> app.resources.getQuantityString(
                                R.plurals.snapshot_needed, check.snapshotIds.size, check.snapshotIds.size
                            )
                            is SnapshotCleanup.Check.Unreadable ->
                                app.getString(R.string.snapshot_unreadable, check.snapshotId)
                            SnapshotCleanup.Check.NotABackup -> app.getString(R.string.snapshot_not_deletable)
                        }
                    },
                    onFailure = { app.getString(R.string.snapshot_delete_failed, it.message.orEmpty()) }
                )
            )
            loadSnapshotsForDestination(destination)
            refreshDeviceState()
        }
    }

    fun auditSnapshot(destination: BackupDestination, snapshot: SnapshotSummary, passphrase: String? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAuditing = true, auditResult = null) }
            val result = container.restoreEngine.verifySnapshotIntegrity(
                destination = destination,
                snapshot = snapshot,
                passphrase = passphrase?.toCharArray()
            )
            result.fold(
                onSuccess = { audit ->
                    _uiState.update { it.copy(isAuditing = false, auditResult = audit) }
                    val summary = if (audit.corruptedFiles == 0 && audit.missingFiles == 0) {
                        "SHA-256 verified: all ${audit.verifiedFiles} files intact"
                    } else {
                        "Audit found ${audit.missingFiles} missing, ${audit.corruptedFiles} mismatched"
                    }
                    _messages.tryEmit(summary)
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isAuditing = false) }
                    _messages.tryEmit("Verification failed: ${err.message ?: "check passphrase or connection"}")
                }
            )
        }
    }

    fun startRestore(
        destination: BackupDestination,
        snapshot: SnapshotSummary,
        categories: Set<BackupCategory>,
        conflictStrategy: RestoreConflictStrategy,
        passphrase: String? = null,
        selectedPaths: Set<String>? = null
    ) {
        viewModelScope.launch {
            runCatching {
                container.restoreEngine.restoreSnapshot(
                    destination = destination,
                    snapshot = snapshot,
                    selectedCategories = categories,
                    conflictStrategy = conflictStrategy,
                    passphrase = passphrase?.toCharArray(),
                    selectedPaths = selectedPaths
                )
            }.onSuccess { outcome ->
                refreshDeviceState()
                _messages.tryEmit(outcome.run.notes ?: "Restore completed")
            }.onFailure { err ->
                if (err !is kotlinx.coroutines.CancellationException) {
                    _messages.tryEmit("Restore failed: ${err.message ?: "unexpected error"}")
                }
            }
        }
    }

    fun restoreFromZip(uri: Uri, conflictStrategy: RestoreConflictStrategy) {
        viewModelScope.launch {
            runCatching {
                container.restoreEngine.restoreFromZipUri(uri, conflictStrategy)
            }.onSuccess { outcome ->
                refreshDeviceState()
                _messages.tryEmit(outcome.run.notes ?: "ZIP archive restored")
            }.onFailure { err ->
                if (err !is kotlinx.coroutines.CancellationException) {
                    _messages.tryEmit("ZIP restore failed: ${err.message ?: "unexpected error"}")
                }
            }
        }
    }

    /** At launch: at most once a day, only if allowed, and never for a version the user skipped. */
    private fun checkForUpdatesAutomatically() {
        viewModelScope.launch {
            val settings = container.preferences.settingsFlow.first()
            val sinceLast = System.currentTimeMillis() - settings.lastUpdateCheckMs
            if (!settings.autoUpdateCheck || sinceLast in 0 until UPDATE_CHECK_INTERVAL_MS) return@launch
            container.updateChecker.checkForUpdate(BuildConfig.VERSION_NAME).onSuccess { info ->
                container.preferences.setLastUpdateCheck(System.currentTimeMillis())
                if (info != null && info.latestVersion != settings.skippedUpdate) {
                    _uiState.update { it.copy(availableUpdate = info) }
                }
            }
        }
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingUpdate = true, updateCheckMessage = text(R.string.update_checking)) }
            val result = container.updateChecker.checkForUpdate(BuildConfig.VERSION_NAME)
            val message = result.fold(
                onSuccess = { info ->
                    container.preferences.setLastUpdateCheck(System.currentTimeMillis())
                    if (info != null) text(R.string.update_available, info.latestVersion)
                    else text(R.string.update_none, BuildConfig.VERSION_NAME)
                },
                onFailure = { text(R.string.update_check_failed) }
            )
            _uiState.update {
                it.copy(isCheckingUpdate = false, updateCheckMessage = message, availableUpdate = result.getOrNull())
            }
        }
    }

    private fun text(id: Int, vararg args: Any): String = getApplication<Application>().getString(id, *args)

    fun setAutoUpdateCheck(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setAutoUpdateCheck(enabled) }
    }

    fun dismissUpdatePrompt() {
        updateJob?.cancel()
        _uiState.update { it.copy(availableUpdate = null, updateError = null) }
    }

    fun skipUpdate() {
        val version = _uiState.value.availableUpdate?.latestVersion ?: return
        dismissUpdatePrompt()
        viewModelScope.launch { container.preferences.setSkippedUpdate(version) }
    }

    fun cancelUpdateDownload() {
        updateJob?.cancel()
    }

    fun downloadAndInstallUpdate() {
        val update = _uiState.value.availableUpdate ?: return
        if (_uiState.value.isDownloadingUpdate || _uiState.value.isTransferring) return
        updateJob = viewModelScope.launch {
            _uiState.update { it.copy(isDownloadingUpdate = true, updateDownloadPercent = 0, updateError = null) }
            try {
                val result = container.updateChecker.downloadApk(update) { done, total ->
                    val pct = if (total > 0L) ((done * 100L) / total).toInt().coerceIn(0, 100) else 0
                    _uiState.update { it.copy(updateDownloadPercent = pct) }
                }
                val file = result.getOrNull()
                when {
                    file == null -> {
                        val mismatch = result.exceptionOrNull() is ChecksumMismatchException
                        val reason = if (mismatch) R.string.update_bad_checksum else R.string.update_download_failed
                        _uiState.update { it.copy(updateError = text(reason)) }
                    }
                    // A backup may have started meanwhile. The verified file is kept for the next try.
                    _uiState.value.isTransferring -> _uiState.update { it.copy(updateError = text(R.string.update_busy)) }
                    else -> {
                        _uiState.update { it.copy(availableUpdate = null) }
                        _installApkEvents.tryEmit(file)
                    }
                }
            } finally {
                _uiState.update { it.copy(isDownloadingUpdate = false) }
            }
        }
    }

    fun deleteHistoryRun(id: String) {
        viewModelScope.launch {
            container.repository.deleteHistoryRun(id)
            _messages.tryEmit("History entry removed")
        }
    }

    override fun onCleared() {
        container.wifiPortalServer.stop()
        super.onCleared()
    }
}

private const val UPDATE_CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000

private data class Tuple5<A, B, C, D, E>(val first: A, val second: B, val third: C, val fourth: D, val fifth: E)
