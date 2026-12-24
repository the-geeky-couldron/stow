package dev.stow.backup.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.stow.backup.R
import dev.stow.backup.data.model.BackupCategory
import dev.stow.backup.data.model.BackupDestination
import dev.stow.backup.data.model.RestoreConflictStrategy
import dev.stow.backup.data.model.RunDirection
import dev.stow.backup.data.model.RunStatus
import dev.stow.backup.data.model.SnapshotSummary
import dev.stow.backup.engine.RestoredAppPackage
import dev.stow.backup.ui.StowUiState
import dev.stow.backup.ui.components.ActiveTransferBanner
import dev.stow.backup.ui.components.LedgerDivider
import dev.stow.backup.ui.components.LedgerSurface
import dev.stow.backup.ui.components.PassphrasePromptDialog
import dev.stow.backup.util.Formatters
import dev.stow.backup.util.tr

private val BY_HAND = listOf(
    R.string.setup_manual_accounts,
    R.string.setup_manual_bank,
    R.string.setup_manual_chats,
    R.string.setup_manual_wifi,
    R.string.setup_manual_sim
)

/** Brings a new or wiped phone back, one step after the other. Every step can be skipped or repeated. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SetupScreen(
    state: StowUiState,
    onBack: () -> Unit,
    onGrantAllFiles: () -> Unit,
    onGrantRuntimePermissions: () -> Unit,
    onSelectDestination: (String) -> Unit,
    onLinkFolder: () -> Unit,
    onImportZip: (RestoreConflictStrategy) -> Unit,
    onOpenRestore: () -> Unit,
    onOpenComputerLink: () -> Unit,
    onReloadSnapshots: () -> Unit,
    onStartRestore: (BackupDestination, SnapshotSummary, Set<BackupCategory>, RestoreConflictStrategy, String?, Set<String>?) -> Unit,
    onCancelRestore: () -> Unit,
    onDismissRestoreStatus: () -> Unit,
    onAddMessageFile: () -> Unit,
    onStartMessages: () -> Unit,
    onCancelMessages: () -> Unit,
    onSwitchBack: () -> Unit,
    onInstallApp: (RestoredAppPackage) -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val destination = state.selectedDestination
    var unlocking by remember { mutableStateOf<SnapshotSummary?>(null) }
    var ticked by rememberSaveable { mutableStateOf(listOf<Int>()) }

    LaunchedEffect(destination?.id) {
        if (destination != null) onReloadSnapshots()
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                scrollBehavior = scrollBehavior,
                title = { Text(tr(R.string.setup_title)) },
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = innerPadding.calculateTopPadding() + 4.dp,
                bottom = innerPadding.calculateBottomPadding() + 32.dp
            )
        ) {
            // Until this is done the phone can't send or download messages, so it comes before everything else.
            if (state.isMessagingApp && !state.messageImport.isRunning) {
                item(key = "switch_back") {
                    LedgerSurface {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                tr(R.string.setup_switch_back),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.semantics { heading() }
                            )
                            Hint(
                                state.previousMessagingApp?.let { tr(R.string.setup_switch_back_named, it) }
                                    ?: tr(R.string.setup_switch_back_hint)
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = onSwitchBack) { Text(tr(R.string.setup_switch_action)) }
                        }
                    }
                }
            }

            item(key = "access") {
                val p = state.permissions
                val data = p.hasContacts && p.hasSms && p.hasCallLogs && p.hasCalendar
                Step(1, R.string.setup_access, done = p.hasAllFilesAccess && data) {
                    Hint(tr(R.string.setup_access_hint))
                    if (!p.hasAllFilesAccess || !data) {
                        Actions {
                            if (!p.hasAllFilesAccess) Button(onClick = onGrantAllFiles) { Text(tr(R.string.access_allow_files)) }
                            if (!data) FilledTonalButton(onClick = onGrantRuntimePermissions) { Text(tr(R.string.access_grant_data)) }
                        }
                    }
                }
            }

            item(key = "restore") {
                val restored = state.history.any {
                    it.direction == RunDirection.RESTORE.name &&
                        (it.status == RunStatus.VERIFIED.name || it.status == RunStatus.PARTIAL.name)
                }
                Step(2, R.string.setup_restore, done = restored) {
                    Hint(tr(R.string.setup_restore_hint))
                    ActiveTransferBanner(
                        state = state.activeRestore,
                        onCancel = onCancelRestore,
                        onDismiss = onDismissRestoreStatus,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                    if (state.destinations.size > 1) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.destinations.forEach { d ->
                                FilterChip(
                                    selected = d.id == destination?.id,
                                    onClick = { onSelectDestination(d.id) },
                                    label = { Text(d.name) }
                                )
                            }
                        }
                    }
                    val newest = state.discoveredSnapshots.firstOrNull()
                    val busy = state.isTransferring
                    if (state.isLoadingSnapshots) {
                        Spacer(Modifier.height(12.dp))
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    } else if (destination != null && newest != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            tr(R.string.setup_restore_newest, Formatters.timestamp(newest.createdAtEpochMs), Formatters.bytes(newest.totalBytes)),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Hint(listOf(newest.deviceModel, destination.name).filter { it.isNotBlank() }.joinToString(" · "))
                        Actions {
                            Button(
                                enabled = !busy,
                                onClick = {
                                    if (newest.encrypted) unlocking = newest
                                    else onStartRestore(
                                        destination, newest, newest.categories.toSet(), RestoreConflictStrategy.SKIP_EXISTING, null, null
                                    )
                                }
                            ) { Text(tr(R.string.setup_restore_action)) }
                            OutlinedButton(onClick = onOpenRestore) { Text(tr(R.string.setup_other_backup)) }
                        }
                    }
                    Actions {
                        OutlinedButton(enabled = !busy, onClick = onLinkFolder) { Text(tr(R.string.restore_pick_folder)) }
                        OutlinedButton(
                            enabled = !busy,
                            onClick = { onImportZip(RestoreConflictStrategy.SKIP_EXISTING) }
                        ) { Text(tr(R.string.restore_zip_archive)) }
                        OutlinedButton(onClick = onOpenComputerLink) { Text(tr(R.string.link_start)) }
                    }
                }
            }

            item(key = "messages") {
                MessagesStep(state, onAddMessageFile, onStartMessages, onCancelMessages)
            }

            item(key = "apps") {
                val missing = state.restoredApps.filter { it.packageName !in state.installedPackages }
                Step(4, R.string.setup_apps, done = state.restoredApps.isNotEmpty() && missing.isEmpty()) {
                    if (state.restoredApps.isEmpty()) Hint(tr(R.string.setup_apps_none))
                    missing.forEachIndexed { i, app ->
                        if (i > 0) LedgerDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(app.displayName, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            FilledTonalButton(onClick = { onInstallApp(app) }) { Text(tr(R.string.restore_install)) }
                        }
                    }
                }
            }

            item(key = "by_hand") {
                Step(5, R.string.setup_manual, done = ticked.containsAll(BY_HAND.indices.toList())) {
                    Hint(tr(R.string.setup_manual_hint))
                    BY_HAND.forEachIndexed { i, text ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .toggleable(value = i in ticked, role = Role.Checkbox) { ticked = if (it) ticked + i else ticked - i },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = i in ticked, onCheckedChange = null)
                            Spacer(Modifier.width(12.dp))
                            Text(tr(text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    val locked = unlocking
    if (locked != null && destination != null) {
        PassphrasePromptDialog(
            title = tr(R.string.unlock_restore),
            subtitle = tr(R.string.unlock_hint, locked.snapshotId),
            confirmPassphrase = false,
            confirmLabel = tr(R.string.unlock_restore_action),
            onDismiss = { unlocking = null },
            onConfirm = { pass ->
                unlocking = null
                onStartRestore(destination, locked, locked.categories.toSet(), RestoreConflictStrategy.SKIP_EXISTING, pass, null)
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessagesStep(state: StowUiState, onAddFile: () -> Unit, onStart: () -> Unit, onCancel: () -> Unit) {
    val import = state.messageImport
    val result = import.result
    Step(3, R.string.setup_messages, done = result != null && result.stopped == null && result.failed == 0) {
        if (!state.canPutMessagesBack) {
            Hint(tr(R.string.setup_role_unavailable))
            return@Step
        }
        Hint(tr(R.string.setup_messages_hint))
        if (import.isRunning) {
            Spacer(Modifier.height(12.dp))
            if (import.total > 0) {
                LinearProgressIndicator(progress = { import.done.toFloat() / import.total }, modifier = Modifier.fillMaxWidth())
                Hint(tr(R.string.setup_messages_progress, Formatters.count(import.done), Formatters.count(import.total)))
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            TextButton(onClick = onCancel) { Text(tr(R.string.action_cancel)) }
            return@Step
        }
        result?.let {
            Spacer(Modifier.height(10.dp))
            Text(
                tr(
                    R.string.setup_messages_done,
                    Formatters.count(it.added), Formatters.count(it.alreadyThere), Formatters.count(it.failed)
                ),
                style = MaterialTheme.typography.bodyMedium
            )
            it.stopped?.let { why -> Text(why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
        if (state.roleRefused) {
            Spacer(Modifier.height(10.dp))
            Text(tr(R.string.setup_role_refused), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        val sources = List(state.restoredMessageFolders) { "Stow" }.distinct() + state.messageFiles.map { it.second }
        if (sources.isEmpty()) Hint(tr(R.string.setup_messages_none))
        else Hint(tr(R.string.setup_messages_found, sources.joinToString(", ")))
        Actions {
            Button(enabled = sources.isNotEmpty() && !state.isTransferring, onClick = onStart) {
                Text(tr(R.string.setup_messages))
            }
            OutlinedButton(onClick = onAddFile) { Text(tr(R.string.setup_messages_add)) }
        }
        Hint(tr(R.string.setup_messages_formats))
    }
}

@Composable
private fun Step(number: Int, @StringRes title: Int, done: Boolean, content: @Composable ColumnScope.() -> Unit) {
    LedgerSurface {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${Formatters.count(number)}. ${tr(title)}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).semantics { heading() }
                )
                if (done) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = tr(R.string.setup_step_done),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(content: @Composable () -> Unit) {
    FlowRow(
        modifier = Modifier.padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) { content() }
}

/** The way in, shown where people with a new phone look first. */
@Composable
fun SetupCard(onOpen: () -> Unit, switchBack: Boolean = false) {
    LedgerSurface {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    tr(if (switchBack) R.string.setup_switch_back else R.string.setup_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (switchBack) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
                Hint(tr(if (switchBack) R.string.msg_no_send else R.string.setup_card))
            }
            Spacer(Modifier.width(10.dp))
            FilledTonalButton(onClick = onOpen) { Text(tr(R.string.setup_open)) }
        }
    }
}
