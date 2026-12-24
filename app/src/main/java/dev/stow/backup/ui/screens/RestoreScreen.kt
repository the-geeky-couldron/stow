package dev.stow.backup.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import java.io.File
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stow.backup.data.model.BackupCategory
import dev.stow.backup.data.model.BackupDestination
import dev.stow.backup.data.model.RestoreConflictStrategy
import dev.stow.backup.data.model.SnapshotSummary
import dev.stow.backup.R
import dev.stow.backup.engine.PickerTree
import dev.stow.backup.engine.RestoredAppPackage
import dev.stow.backup.engine.SnapshotCleanup
import dev.stow.backup.ui.StowUiState
import dev.stow.backup.ui.components.ActiveTransferBanner
import dev.stow.backup.ui.components.ItemPicker
import dev.stow.backup.ui.components.LedgerDivider
import dev.stow.backup.ui.components.LedgerSurface
import dev.stow.backup.ui.components.PassphrasePromptDialog
import dev.stow.backup.ui.components.SectionHeading
import dev.stow.backup.ui.components.StatusPill
import dev.stow.backup.ui.components.categoryIcon
import dev.stow.backup.ui.components.destinationIcon
import dev.stow.backup.ui.theme.StowMonoLabel
import dev.stow.backup.ui.theme.StowMonoValue
import dev.stow.backup.util.Formatters

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RestoreScreen(
    state: StowUiState,
    onSelectDestination: (String) -> Unit,
    onBrowseFolderViaSaf: () -> Unit,
    onImportZipBackup: (RestoreConflictStrategy) -> Unit,
    onInstallRestoredApp: (RestoredAppPackage) -> Unit,
    onReloadSnapshots: () -> Unit,
    onVerifySnapshot: (BackupDestination, SnapshotSummary, String?) -> Unit,
    onStartRestore: (BackupDestination, SnapshotSummary, Set<BackupCategory>, RestoreConflictStrategy, String?, Set<String>?) -> Unit,
    onDeleteSnapshot: (BackupDestination, SnapshotSummary) -> Unit,
    onCancelRestore: () -> Unit,
    onDismissRestoreStatus: () -> Unit,
    onDeleteAllRestoredFiles: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val activeDest = state.selectedDestination
    var selectedSnapshotId by remember { mutableStateOf<String?>(null) }
    var selectedCategories by remember { mutableStateOf<Set<BackupCategory>>(emptySet()) }
    var conflictStrategy by remember { mutableStateOf(RestoreConflictStrategy.SKIP_EXISTING) }
    var pendingAction by remember { mutableStateOf<String?>(null) } // "verify" or "restore"
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var snapshotToDelete by remember { mutableStateOf<SnapshotSummary?>(null) }
    var showFilePicker by remember { mutableStateOf(false) }
    var pickedPaths by remember { mutableStateOf<Set<String>?>(null) }

    LaunchedEffect(activeDest?.id) {
        if (activeDest != null) onReloadSnapshots()
    }

    val chosenSnapshot = state.discoveredSnapshots.firstOrNull { it.snapshotId == selectedSnapshotId }
        ?: state.discoveredSnapshots.firstOrNull()

    LaunchedEffect(chosenSnapshot?.snapshotId) {
        if (chosenSnapshot != null) {
            selectedSnapshotId = chosenSnapshot.snapshotId
            selectedCategories = chosenSnapshot.categories.toSet()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 4.dp,
            bottom = contentPadding.calculateBottomPadding() + 36.dp
        )
    ) {
        item(key = "restore_progress") {
            ActiveTransferBanner(
                state = state.activeRestore,
                onTogglePause = null,
                onCancel = onCancelRestore,
                onDismiss = onDismissRestoreStatus
            )
        }

        item(key = "source_heading") {
            SectionHeading(
                title = "Restore source",
                trailing = {
                    IconButton(onClick = onReloadSnapshots) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reload snapshots")
                    }
                }
            )
        }

        item(key = "source_picker") {
            if (state.destinations.isEmpty()) {
                LedgerSurface {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Connect a drive or backup folder",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Plug in a USB-C drive, insert a microSD card, or pick a backup folder containing a Stow manifest.json to inspect and restore snapshots.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(onClick = onBrowseFolderViaSaf) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Pick Backup Folder")
                            }
                            OutlinedButton(onClick = { onImportZipBackup(conflictStrategy) }) {
                                Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Restore ZIP Archive")
                            }
                        }
                    }
                }
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.destinations, key = { it.id }) { dest ->
                        FilterChip(
                            selected = dest.id == activeDest?.id,
                            onClick = { onSelectDestination(dest.id) },
                            leadingIcon = {
                                Icon(destinationIcon(dest.type), contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            label = { Text(dest.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                    item(key = "browse_saf") {
                        FilterChip(
                            selected = false,
                            onClick = onBrowseFolderViaSaf,
                            leadingIcon = {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            label = { Text("Browse folder") }
                        )
                    }
                    item(key = "import_zip") {
                        FilterChip(
                            selected = false,
                            onClick = { onImportZipBackup(conflictStrategy) },
                            leadingIcon = {
                                Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            label = { Text("Restore ZIP") }
                        )
                    }
                }
            }
        }

        item(key = "snapshots_heading") {
            SectionHeading(title = "Available snapshots")
        }

        item(key = "snapshots_list") {
            when {
                state.isLoadingSnapshots -> {
                    LedgerSurface {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            Text("Inspecting manifests on ${activeDest?.name.orEmpty()}…", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                state.snapshotError != null -> {
                    LedgerSurface {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "Could not read backup source",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = state.snapshotError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                state.discoveredSnapshots.isEmpty() -> {
                    LedgerSurface {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "No snapshots found on this source",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Stow looks for StowBackups/<Device>/<Snapshot>/manifest.json. Run a backup first or pick the folder containing your archive.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                else -> {
                    LedgerSurface {
                        state.discoveredSnapshots.forEachIndexed { idx, snap ->
                            val selected = snap.snapshotId == chosenSnapshot?.snapshotId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedSnapshotId = snap.snapshotId }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = selected, onClick = { selectedSnapshotId = snap.snapshotId })
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${snap.deviceModel} · ${Formatters.timestamp(snap.createdAtEpochMs)}",
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${Formatters.count(snap.totalFiles)} files · ${Formatters.bytes(snap.totalBytes)} · ${Formatters.shortDigest(snap.rootDigestSha256)}",
                                        style = StowMonoLabel,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    snap.manifest?.let { manifest ->
                                        Text(
                                            text = stringResource(
                                                R.string.snapshot_uses, Formatters.bytes(SnapshotCleanup.storedBytes(manifest))
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (snap.encrypted) {
                                    Spacer(Modifier.width(8.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = "Encrypted snapshot",
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    enabled = !state.isDeletingSnapshot && !state.activeTransfer.isActive &&
                                        !state.activeRestore.isActive && !state.isAuditing,
                                    onClick = { snapshotToDelete = snap }
                                ) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = stringResource(
                                            R.string.snapshot_delete_named, Formatters.timestamp(snap.createdAtEpochMs)
                                        )
                                    )
                                }
                            }
                            if (idx < state.discoveredSnapshots.lastIndex) LedgerDivider()
                        }
                    }
                }
            }
        }

        if (chosenSnapshot != null && activeDest != null) {
            item(key = "integrity_heading") {
                SectionHeading(title = "Verify & choose items to restore")
            }

            item(key = "restore_controls") {
                LedgerSurface {
                    // Pre-restore SHA-256 verification row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Pre-restore integrity audit", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Recompute SHA-256 on every file in this snapshot before writing to your phone.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        OutlinedButton(
                            enabled = !state.isAuditing,
                            onClick = {
                                if (chosenSnapshot.encrypted) {
                                    pendingAction = "verify"
                                } else {
                                    onVerifySnapshot(activeDest, chosenSnapshot, null)
                                }
                            }
                        ) {
                            if (state.isAuditing) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Verify")
                            }
                        }
                    }

                    state.auditResult?.takeIf { it.snapshotId == chosenSnapshot.snapshotId }?.let { audit ->
                        LedgerDivider()
                        val clean = audit.missingFiles == 0 && audit.corruptedFiles == 0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${audit.verifiedFiles}/${audit.checkedFiles} verified · ${audit.missingFiles} missing · ${audit.corruptedFiles} mismatched",
                                style = StowMonoLabel,
                                color = if (clean) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            StatusPill(
                                text = if (clean) "Intact" else "Issues",
                                containerColor = if (clean) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                                contentColor = if (clean) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                                icon = if (clean) Icons.Rounded.VerifiedUser else Icons.Rounded.WarningAmber
                            )
                        }
                    }

                    LedgerDivider()

                    // Category checklist from this snapshot
                    chosenSnapshot.categories.forEachIndexed { idx, cat ->
                        val checked = cat in selectedCategories
                        val catEntries = chosenSnapshot.manifest?.entries?.filter { it.categoryId == cat.id }.orEmpty()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .toggleable(
                                    value = checked,
                                    role = Role.Checkbox,
                                    onValueChange = {
                                        selectedCategories = if (it) selectedCategories + cat else selectedCategories - cat
                                    }
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = null
                            )
                            Icon(
                                imageVector = categoryIcon(cat),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(cat.title, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    text = "${Formatters.count(catEntries.size)} file(s)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = Formatters.bytes(catEntries.sumOf { it.sizeBytes }),
                                style = StowMonoValue,
                                modifier = Modifier.padding(end = 6.dp)
                            )
                        }
                        if (idx < chosenSnapshot.categories.lastIndex) LedgerDivider()
                    }

                    LedgerDivider()

                    // Conflict resolution strategy
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("If a file already exists on this phone", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                            RestoreConflictStrategy.entries.forEach { strat ->
                                FilterChip(
                                    selected = conflictStrategy == strat,
                                    onClick = { conflictStrategy = strat },
                                    label = { Text(strat.label) }
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = conflictStrategy.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (BackupCategory.SMS in selectedCategories) {
                        LedgerDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Contacts, Call Logs, Calendar events, and all media/documents restore directly onto your phone. Because Android restricts SMS database writes to the default messaging app, SMS transcripts restore cleanly to Documents/StowRestored/.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    LedgerDivider()

                    Column(modifier = Modifier.padding(16.dp)) {
                        Button(
                            enabled = selectedCategories.isNotEmpty() && !state.activeRestore.isActive,
                            onClick = {
                                pickedPaths = null
                                if (chosenSnapshot.encrypted) {
                                    pendingAction = "restore"
                                } else {
                                    onStartRestore(activeDest, chosenSnapshot, selectedCategories, conflictStrategy, null, null)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                        ) {
                            Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Restore ${selectedCategories.size} Selected Categories")
                        }
                        if (chosenSnapshot.manifest?.entries?.isNotEmpty() == true) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                enabled = !state.activeRestore.isActive,
                                onClick = { showFilePicker = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.picker_restore_title))
                            }
                        }
                    }
                }
            }
        }

        if (state.restoredApps.isNotEmpty()) {
            item(key = "restored_apks_heading") {
                SectionHeading(
                    title = "Restored app installers",
                    trailing = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = Formatters.count(state.restoredApps.size),
                                style = StowMonoLabel,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (state.restoredApps.size == 1) "app" else "apps",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )
            }
            item(key = "restored_apks_card") {
                LedgerSurface {
                    state.restoredApps.forEachIndexed { idx, appPkg ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 64.dp)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Apps,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = appPkg.displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val metaParts = buildList {
                                        appPkg.versionName?.takeIf { it.isNotBlank() }?.let { add("v$it") }
                                        if (appPkg.isSplitBundle) add("${appPkg.apkFiles.size} splits")
                                        add(Formatters.bytes(appPkg.totalBytes))
                                    }
                                    Text(
                                        text = metaParts.joinToString(" · "),
                                        style = StowMonoLabel,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            FilledTonalButton(onClick = { onInstallRestoredApp(appPkg) }) {
                                Text("Install")
                            }
                        }
                        if (idx < state.restoredApps.lastIndex) LedgerDivider()
                    }
                }
            }
        }

        // Bulk delete all files written by Stow restores on this phone
        item(key = "restored_cleanup_heading") {
            SectionHeading(title = "Restored files on this phone")
        }

        item(key = "restored_cleanup_card") {
            val summary = state.restoredFilesSummary
            LedgerSurface {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (summary.fileCount > 0) "Tracked restored files" else "No restored files on phone",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (summary.fileCount > 0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = Formatters.count(summary.fileCount),
                                    style = StowMonoLabel,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = if (summary.fileCount == 1) "file ·" else "files ·",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = Formatters.bytes(summary.totalBytes),
                                    style = StowMonoValue,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (summary.fileCount > 0) {
                            "Removes every file Stow restored onto this phone (including Documents/StowRestored and restored APKs) at once. Does not delete your backups on USB, microSD, or MacBook."
                        } else {
                            "Files written by future USB, microSD, ZIP, or MacBook restores are tracked here so you can remove them all in one tap."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (summary.fileCount > 0) {
                        Spacer(Modifier.height(14.dp))
                        OutlinedButton(
                            enabled = !state.isDeletingRestored && !state.activeRestore.isActive,
                            onClick = { showDeleteConfirm = true },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            if (state.isDeletingRestored) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Deleting restored files…")
                            } else {
                                Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Delete All Restored Files")
                            }
                        }
                    }
                }
            }
        }
    }

    val doomed = snapshotToDelete
    if (doomed != null && activeDest != null) {
        AlertDialog(
            onDismissRequest = { snapshotToDelete = null },
            icon = {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            },
            title = { Text(stringResource(R.string.snapshot_delete_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(
                            R.string.snapshot_delete_body,
                            Formatters.timestamp(doomed.createdAtEpochMs),
                            Formatters.bytes(doomed.manifest?.let(SnapshotCleanup::storedBytes) ?: doomed.archivedBytes),
                            activeDest.name
                        )
                    )
                    if (state.discoveredSnapshots.size == 1) {
                        Text(
                            stringResource(R.string.snapshot_delete_last),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        snapshotToDelete = null
                        onDeleteSnapshot(activeDest, doomed)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) { Text(stringResource(R.string.snapshot_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { snapshotToDelete = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (showDeleteConfirm) {
        val summary = state.restoredFilesSummary
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.DeleteSweep,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("Delete all restored files?") },
            text = {
                Text(
                    text = "This permanently removes ${Formatters.count(summary.fileCount)} restored file(s) (${Formatters.bytes(summary.totalBytes)}) from this phone, including staged APKs and Documents/StowRestored. Your backups on USB, microSD, or MacBook stay untouched.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteAllRestoredFiles()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showFilePicker && chosenSnapshot != null && activeDest != null) {
        val items = remember(chosenSnapshot.snapshotId) {
            PickerTree.fromManifest(chosenSnapshot.manifest?.entries.orEmpty())
        }
        ItemPicker(
            title = stringResource(R.string.picker_restore_title),
            items = items,
            initiallyTicked = emptySet(),
            onDismiss = { showFilePicker = false }
        ) { ticked ->
            Button(
                enabled = ticked.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val chosen = items.filter { it.key in ticked }
                    val paths = chosen.flatMapTo(mutableSetOf()) { it.members }
                    showFilePicker = false
                    if (chosenSnapshot.encrypted) {
                        pickedPaths = paths
                        pendingAction = "restore"
                    } else {
                        onStartRestore(
                            activeDest, chosenSnapshot, BackupCategory.entries.toSet(), conflictStrategy, null, paths
                        )
                    }
                }
            ) {
                Text(stringResource(R.string.picker_restore_action))
            }
        }
    }

    if (pendingAction != null && chosenSnapshot != null && activeDest != null) {
        PassphrasePromptDialog(
            title = if (pendingAction == "verify") "Unlock Vault to Verify" else "Unlock Vault to Restore",
            subtitle = "Enter the AES-256 passphrase used when snapshot ${chosenSnapshot.snapshotId} was created.",
            confirmPassphrase = false,
            confirmLabel = if (pendingAction == "verify") "Verify SHA-256" else "Decrypt & Restore",
            onDismiss = { pendingAction = null },
            onConfirm = { pass ->
                val action = pendingAction
                pendingAction = null
                if (action == "verify") {
                    onVerifySnapshot(activeDest, chosenSnapshot, pass)
                } else {
                    val categories = if (pickedPaths != null) BackupCategory.entries.toSet() else selectedCategories
                    onStartRestore(activeDest, chosenSnapshot, categories, conflictStrategy, pass, pickedPaths)
                }
            }
        )
    }
}
