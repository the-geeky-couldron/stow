package dev.stow.backup.ui

import android.app.Application
import android.net.Uri
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.stow.backup.BuildConfig
import dev.stow.backup.R
import dev.stow.backup.StowApplication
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
import dev.stow.backup.engine.ApkInstaller
import dev.stow.backup.engine.ForeignBackup
import dev.stow.backup.engine.MessageImportState
import dev.stow.backup.engine.MessagingRole
import dev.stow.backup.engine.AppUpdateInfo
import dev.stow.backup.engine.BackupForegroundService
import dev.stow.backup.engine.BackupHealth
import dev.stow.backup.engine.BackupSelection
import dev.stow.backup.engine.BackupSinkFactory
import dev.stow.backup.engine.ChecksumMismatchException
import dev.stow.backup.engine.PickerItem
import dev.stow.backup.engine.PickerTree
import dev.stow.backup.engine.RestoredAppPackage
import dev.stow.backup.engine.ScheduledBackupWorker
import dev.stow.backup.engine.SnapshotCleanup
import dev.stow.backup.util.Formatters
import dev.stow.backup.util.files
import dev.stow.backup.util.reason
import dev.stow.backup.util.tr
import dev.stow.backup.util.trn
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val networkTestOk: Boolean = false,
    val isTestingNetwork: Boolean = false,
    /** Everything on the phone that can be picked for a backup; null until it has been read. */
    val backupItems: List<PickerItem>? = null,
    val isDeletingSnapshot: Boolean = false,
    val messageImport: MessageImportState = MessageImportState(),
    /** Backups from other apps, waiting to be put back: where they are and what they are called. */
    val messageFiles: List<Pair<Uri, String>> = emptyList(),
    val restoredMessageFolders: Int = 0,
    /** Stow has temporarily taken over from the phone's messaging app. */
    val isMessagingApp: Boolean = false,
    val previousMessagingApp: String? = null,
    val roleRefused: Boolean = false,
    val canPutMessagesBack: Boolean = true,
    val installedPackages: Set<String> = emptySet()
) {
    val isTransferring: Boolean
        get() = activeTransfer.isActive || activeRestore.isActive || messageImport.isRunning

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

enum class StowScreen { TARGETS, RESTORE, HISTORY, SETUP }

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
            container.messageImporter.state.collect { import ->
                _uiState.update { it.copy(messageImport = import) }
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
        refreshSetup()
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
                    tr(R.string.restored_none)
                } else {
                    tr(R.string.msg_deleted_restored, Formatters.count(result.deletedFiles), Formatters.bytes(result.freedBytes))
                }
                _messages.tryEmit(msg)
            }.onFailure { err ->
                _uiState.update { it.copy(isDeletingRestored = false) }
                _messages.tryEmit(tr(R.string.msg_delete_failed, err.reason))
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
            _messages.tryEmit(tr(R.string.msg_linked, saved.name, saved.type.label))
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
            _messages.tryEmit(tr(R.string.msg_saved, saved.name))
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
                    networkTestOk = result.isSuccess,
                    networkTestStatus = result.fold(
                        onSuccess = { it },
                        onFailure = { it.reason }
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
            _messages.tryEmit(tr(R.string.msg_target_removed))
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
            _messages.tryEmit(tr(R.string.msg_default_saved))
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
                if (cadence == ScheduleCadence.OFF) tr(R.string.msg_schedule_off)
                else tr(R.string.msg_schedule_set, cadence.label)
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
            _messages.tryEmit(tr(R.string.msg_need_target))
            return
        }
        if (dest.type == DestinationType.COMPUTER_WIFI) {
            toggleWiFiPortal()
            return
        }
        if (!dest.isAvailable) {
            _messages.tryEmit(tr(R.string.msg_not_mounted, dest.name))
            return
        }
        val enabled = _uiState.value.categories.filter { it.enabled }
        if (enabled.isEmpty() && onlyThese == null) {
            _messages.tryEmit(tr(R.string.msg_need_category))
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
            _messages.tryEmit(tr(R.string.msg_link_stopped))
        } else {
            val s = _uiState.value.settings
            container.wifiPortalServer.start(s.wifiPortalPort, s.customFolderPaths, s.compressionMode)
            _messages.tryEmit(tr(R.string.msg_link_started))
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
                            snapshotError = err.message ?: tr(R.string.msg_inspect_failed)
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
                            SnapshotCleanup.Check.Safe -> tr(R.string.snapshot_deleted)
                            is SnapshotCleanup.Check.NeededBy -> trn(
                                R.plurals.snapshot_needed, check.snapshotIds.size, check.snapshotIds.size
                            )
                            is SnapshotCleanup.Check.Unreadable ->
                                tr(R.string.snapshot_unreadable, check.snapshotId)
                            SnapshotCleanup.Check.NotABackup -> tr(R.string.snapshot_not_deletable)
                        }
                    },
                    onFailure = { tr(R.string.snapshot_delete_failed, it.message.orEmpty()) }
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
                        tr(R.string.msg_audit_ok, files(audit.verifiedFiles))
                    } else {
                        tr(R.string.msg_audit_bad, Formatters.count(audit.missingFiles), Formatters.count(audit.corruptedFiles))
                    }
                    _messages.tryEmit(summary)
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isAuditing = false) }
                    _messages.tryEmit(tr(R.string.msg_verify_failed, err.reason))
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
                _messages.tryEmit(outcome.run.notes ?: tr(R.string.msg_restore_done))
            }.onFailure { err ->
                if (err !is kotlinx.coroutines.CancellationException) {
                    _messages.tryEmit(tr(R.string.msg_restore_failed, err.reason))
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
                _messages.tryEmit(outcome.run.notes ?: tr(R.string.msg_zip_restored))
            }.onFailure { err ->
                if (err !is kotlinx.coroutines.CancellationException) {
                    _messages.tryEmit(tr(R.string.msg_restore_failed, err.reason))
                }
            }
        }
    }

    // ---- Setting up a new phone ----

    /** Call when the screen comes back: the user may have changed the messaging app or installed something. */
    fun refreshMessagingRole() {
        val app = getApplication<Application>()
        val held = MessagingRole.refresh(app)
        _uiState.update {
            it.copy(
                isMessagingApp = held,
                previousMessagingApp = MessagingRole.previousAppName(app),
                canPutMessagesBack = MessagingRole.isAvailable(app)
            )
        }
        refreshSetup()
    }

    private fun refreshSetup() {
        viewModelScope.launch {
            val (folders, installed) = withContext(Dispatchers.IO) {
                container.messageImporter.restoredFolders().size to
                    getApplication<Application>().packageManager.getInstalledPackages(0).mapTo(mutableSetOf()) { it.packageName }
            }
            _uiState.update { it.copy(restoredMessageFolders = folders, installedPackages = installed) }
        }
    }

    fun addMessageFile(uri: Uri, name: String) {
        viewModelScope.launch {
            when (container.messageImporter.kindOf(uri)) {
                ForeignBackup.MESSAGES -> _uiState.update { s ->
                    s.copy(messageFiles = s.messageFiles.filter { it.first != uri } + (uri to name))
                }
                ForeignBackup.CALLS -> runCatching { container.messageImporter.importCalls(uri) }
                    .onSuccess {
                        _messages.tryEmit(tr(R.string.msg_calls_added, Formatters.count(it.imported), Formatters.count(it.failed)))
                    }
                    .onFailure { _messages.tryEmit(tr(R.string.msg_restore_failed, it.reason)) }
                ForeignBackup.UNKNOWN -> _messages.tryEmit(tr(R.string.msg_file_unknown))
            }
        }
    }

    /** After Android asked whether Stow may take over from the messaging app. */
    fun onMessagingRoleAnswered() {
        refreshMessagingRole()
        val held = _uiState.value.isMessagingApp
        _uiState.update { it.copy(roleRefused = !held) }
        if (held) startMessageImport()
    }

    fun startMessageImport() {
        if (_uiState.value.isTransferring) return
        container.messageImporter.start(_uiState.value.messageFiles.map { it.first })
    }

    fun cancelMessageImport() = container.messageImporter.cancel()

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
            _messages.tryEmit(tr(R.string.msg_entry_removed))
        }
    }

    override fun onCleared() {
        container.wifiPortalServer.stop()
        super.onCleared()
    }
}

private const val UPDATE_CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000

private data class Tuple5<A, B, C, D, E>(val first: A, val second: B, val third: C, val fourth: D, val fifth: E)

