package dev.stow.backup.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stow.backup.R
import dev.stow.backup.data.model.BackupCategory
import dev.stow.backup.data.model.BackupDestination
import dev.stow.backup.data.model.CategoryScanSummary
import dev.stow.backup.data.model.DestinationType
import dev.stow.backup.engine.BackupHealth
import dev.stow.backup.titleRes
import dev.stow.backup.ui.StowUiState
import dev.stow.backup.ui.components.ActiveTransferBanner
import dev.stow.backup.ui.components.LedgerDivider
import dev.stow.backup.ui.components.LedgerSurface
import dev.stow.backup.ui.components.SectionHeading
import dev.stow.backup.ui.components.StatusPill
import dev.stow.backup.ui.components.categoryIcon
import dev.stow.backup.ui.components.destinationIcon
import dev.stow.backup.ui.theme.LocalStowColors
import dev.stow.backup.ui.theme.StowMonoLabel
import dev.stow.backup.ui.theme.StowMonoValue
import dev.stow.backup.util.Formatters

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupScreen(
    state: StowUiState,
    onRefreshScan: () -> Unit,
    onSelectDestination: (String) -> Unit,
    onLinkUsbDrive: () -> Unit,
    onLinkSdCard: () -> Unit,
    onOpenTargets: () -> Unit,
    onOpenHistory: () -> Unit,
    onToggleCategory: (BackupCategory, Boolean) -> Unit,
    onChooseItems: () -> Unit,
    onGrantAllFiles: () -> Unit,
    onGrantRuntimePermissions: () -> Unit,
    onTogglePause: () -> Unit,
    onCancelTransfer: () -> Unit,
    onCancelRestore: () -> Unit,
    onDismissTransfer: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val stowColors = LocalStowColors.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 6.dp,
            bottom = contentPadding.calculateBottomPadding() + 96.dp
        )
    ) {
        // Active backup transfer telemetry (shown only when running / finished)
        item(key = "active_transfer") {
            ActiveTransferBanner(
                state = state.activeTransfer,
                onTogglePause = onTogglePause,
                onCancel = onCancelTransfer,
                onDismiss = onDismissTransfer
            )
        }

        // Active restore telemetry (e.g. triggered from laptop over USB-C)
        item(key = "active_restore_on_backup") {
            ActiveTransferBanner(
                state = state.activeRestore,
                onTogglePause = null,
                onCancel = onCancelRestore,
                onDismiss = onDismissTransfer
            )
        }

        // Committed oxidized pine-teal Archival Protection Panel
        item(key = "protection_panel") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = stowColors.heroSurface
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val heroHeadline = when {
                                state.isScanning && state.categories.isEmpty() -> "Scanning device…"
                                state.totalEnabledBytes > 0L -> "${Formatters.bytes(state.totalEnabledBytes)} selected"
                                else -> "Ready to archive"
                            }
                            Text(
                                text = heroHeadline,
                                style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                                color = stowColors.heroOnPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            val itemWord = if (state.totalEnabledFiles == 1) "item" else "items"
                            val lastSummary = state.latestBackup?.let {
                                "Last backup ${Formatters.timestamp(it.finishedAtMs)} · ${it.destinationName}"
                            } ?: "No verified snapshot yet · ${Formatters.count(state.totalEnabledFiles)} $itemWord on phone"
                            Text(
                                text = lastSummary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = stowColors.heroOnMuted
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        IconButton(
                            onClick = onRefreshScan,
                            modifier = Modifier.semantics { contentDescription = "Rescan device storage" }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Rescan storage",
                                tint = stowColors.heroOnPrimary
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    val deltaLabel = when {
                        state.latestBackup == null && state.totalEnabledFiles > 0 -> {
                            val w = if (state.totalEnabledFiles == 1) "item" else "items"
                            "${Formatters.count(state.totalEnabledFiles)} $w awaiting first backup"
                        }
                        state.totalDeltaBytes > 0L ->
                            "+${Formatters.bytes(state.totalDeltaBytes)} new (${Formatters.count(state.totalDeltaFiles)})"
                        state.latestBackup != null -> "No new changes"
                        else -> "Grant storage access to scan"
                    }
                    val needsAttention = state.totalDeltaBytes > 0L || state.latestBackup == null
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (needsAttention) stowColors.deltaAccent else Color.White.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = deltaLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (needsAttention) stowColors.deltaOnAccent else stowColors.heroOnPrimary,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // Proportional segmented storage strip
                    StorageAllocationStrip(
                        categories = state.categories,
                        trackBackground = stowColors.heroTrackBackground,
                        photosColor = stowColors.stripPhotos,
                        docsColor = stowColors.stripDocs,
                        commsColor = stowColors.stripComms,
                        otherColor = stowColors.stripOther,
                        legendTextColor = stowColors.heroOnMuted
                    )
                }
            }
        }

        // Inline non-blocking permission readiness strip (only when needed)
        if (!state.permissions.hasAllFilesAccess || !state.permissions.hasContacts || !state.permissions.hasSms) {
            item(key = "permissions_strip") {
                Spacer(Modifier.height(14.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = stowColors.deltaContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = stowColors.deltaOnContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Finish device access for full backups",
                                style = MaterialTheme.typography.titleSmall,
                                color = stowColors.deltaOnContainer
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (!state.permissions.hasAllFilesAccess) {
                                "Grant All Files Access so Stow can back up photos, documents, downloads, and custom folders offline."
                            } else {
                                "Enable Contacts, SMS, Call Logs, and Calendar access to include them in your snapshot."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = stowColors.deltaOnContainer
                        )
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!state.permissions.hasAllFilesAccess) {
                                FilledTonalButton(onClick = onGrantAllFiles) {
                                    Text("Allow All Files")
                                }
                            }
                            if (!state.permissions.hasContacts || !state.permissions.hasSms ||
                                !state.permissions.hasCallLogs || !state.permissions.hasCalendar
                            ) {
                                FilledTonalButton(onClick = onGrantRuntimePermissions) {
                                    Text("Grant Data Permissions")
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "health") { HealthCard(state) }

        // Always-visible three-target destination selector (USB-C, microSD, Computer)
        item(key = "destinations_heading") {
            SectionHeading(
                title = "Destination",
                trailing = {
                    TextButton(onClick = onOpenTargets) {
                        Text("Manage")
                    }
                }
            )
        }

        item(key = "destinations_strip") {
            ThreeTargetSelector(
                state = state,
                onSelectDestination = onSelectDestination,
                onLinkUsbDrive = onLinkUsbDrive,
                onLinkSdCard = onLinkSdCard,
                onOpenTargets = onOpenTargets
            )
        }

        // Phone Inventory Ledger
        item(key = "inventory_heading") {
            SectionHeading(
                title = "Phone inventory",
                trailing = {
                    val itemWord = if (state.totalEnabledFiles == 1) "item" else "items"
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = Formatters.count(state.totalEnabledFiles),
                            style = StowMonoLabel,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = itemWord,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }

        item(key = "inventory_ledger") {
            LedgerSurface {
                state.categories.forEachIndexed { idx, summary ->
                    CategoryLedgerRow(
                        summary = summary,
                        onToggle = { enabled -> onToggleCategory(summary.category, enabled) }
                    )
                    if (idx < state.categories.lastIndex) {
                        LedgerDivider()
                    }
                }
            }
        }

        item(key = "inventory_choose") {
            Column(Modifier.padding(top = 10.dp)) {
                OutlinedButton(onClick = onChooseItems, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.picker_backup_title))
                }
                if (state.totalLeftOut > 0) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.inventory_left_out, state.totalLeftOut, Formatters.count(state.totalLeftOut)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, start = 2.dp)
                    )
                }
            }
        }

        // Inspectable Archival Manifest Receipt Strip
        item(key = "manifest_heading") {
            SectionHeading(title = "Latest verification receipt")
        }

        item(key = "manifest_receipt") {
            val latest = state.latestBackup
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenHistory),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        if (latest != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Manifest",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = Formatters.shortDigest(latest.rootDigestSha256),
                                    style = StowMonoValue,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "${latest.destinationName} · ${Formatters.count(latest.totalFiles)} files · ${Formatters.timestamp(latest.finishedAtMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = "No manifest recorded yet",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "Every backup writes a verifiable SHA-256 manifest.json beside your files.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    if (latest != null) {
                        StatusPill(
                            text = if (latest.verifiedSha256 && latest.failedFiles == 0) "Verified" else "${latest.failedFiles} issues",
                            containerColor = if (latest.verifiedSha256 && latest.failedFiles == 0) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                stowColors.deltaContainer
                            },
                            contentColor = if (latest.verifiedSha256 && latest.failedFiles == 0) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                stowColors.deltaOnContainer
                            },
                            icon = if (latest.verifiedSha256 && latest.failedFiles == 0) {
                                Icons.Rounded.Verified
                            } else {
                                Icons.Rounded.WarningAmber
                            }
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = "Open history",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThreeTargetSelector(
    state: StowUiState,
    onSelectDestination: (String) -> Unit,
    onLinkUsbDrive: () -> Unit,
    onLinkSdCard: () -> Unit,
    onOpenTargets: () -> Unit
) {
    val usbDest = state.destinations.firstOrNull { it.type == DestinationType.USB_OTG }
    val sdDest = state.destinations.firstOrNull { it.type == DestinationType.MICRO_SD }
    val computerDest = state.destinations.firstOrNull {
        it.type == DestinationType.COMPUTER_SMB || it.type == DestinationType.COMPUTER_SFTP
    }
    val detectedUsb = state.detectedVolumes.firstOrNull { !it.isPrimaryInternal && it.type == DestinationType.USB_OTG }
    val detectedSd = state.detectedVolumes.firstOrNull { !it.isPrimaryInternal && it.type == DestinationType.MICRO_SD }

    val extraDestinations = state.destinations.filter {
        it.id != usbDest?.id && it.id != sdDest?.id && it.id != computerDest?.id
    }

    val usbTitle = usbDest?.name ?: "USB-C"
    val usbDetail = when {
        usbDest != null && !usbDest.isAvailable -> "Disconnected"
        usbDest?.freeBytes != null && usbDest.freeBytes > 0L -> "${Formatters.bytes(usbDest.freeBytes)} free"
        usbDest != null -> "Linked"
        detectedUsb != null && detectedUsb.freeBytes > 0L -> "${Formatters.bytes(detectedUsb.freeBytes)} · Link"
        detectedUsb != null -> "Detected · Link"
        else -> "Link drive"
    }
    val usbError = usbDest != null && !usbDest.isAvailable

    val sdTitle = sdDest?.name ?: "microSD"
    val sdDetail = when {
        sdDest != null && !sdDest.isAvailable -> "Disconnected"
        sdDest?.freeBytes != null && sdDest.freeBytes > 0L -> "${Formatters.bytes(sdDest.freeBytes)} free"
        sdDest != null -> "Linked"
        detectedSd != null && detectedSd.freeBytes > 0L -> "${Formatters.bytes(detectedSd.freeBytes)} · Link"
        detectedSd != null -> "Detected · Link"
        else -> "Link card"
    }
    val sdError = sdDest != null && !sdDest.isAvailable

    val portal = state.wifiPortal
    val compTitle = when {
        portal.isRunning -> "Laptop Link"
        computerDest != null -> computerDest.name
        else -> "Computer"
    }
    val compDetail = when {
        portal.isRunning -> "PIN ${portal.pin}"
        computerDest != null -> "${if (computerDest.type == DestinationType.COMPUTER_SMB) "SMB" else "SFTP"} · ${computerDest.host.orEmpty()}"
        else -> "USB-C / Wi-Fi"
    }
    val compSelected = (computerDest != null && computerDest.id == state.selectedDestination?.id) ||
        (state.selectedDestination == null && portal.isRunning)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TargetSlotTile(
            title = usbTitle,
            detail = usbDetail,
            icon = Icons.Rounded.Usb,
            selected = usbDest != null && usbDest.id == state.selectedDestination?.id,
            isError = usbError,
            isNumericDetail = usbDest?.freeBytes != null && usbDest.freeBytes > 0L,
            onClick = { if (usbDest != null) onSelectDestination(usbDest.id) else onLinkUsbDrive() },
            modifier = Modifier.weight(1f)
        )
        TargetSlotTile(
            title = sdTitle,
            detail = sdDetail,
            icon = Icons.Rounded.SdStorage,
            selected = sdDest != null && sdDest.id == state.selectedDestination?.id,
            isError = sdError,
            isNumericDetail = sdDest?.freeBytes != null && sdDest.freeBytes > 0L,
            onClick = { if (sdDest != null) onSelectDestination(sdDest.id) else onLinkSdCard() },
            modifier = Modifier.weight(1f)
        )
        TargetSlotTile(
            title = compTitle,
            detail = compDetail,
            icon = if (portal.isRunning) Icons.Rounded.Wifi else Icons.Rounded.Computer,
            selected = compSelected,
            isError = false,
            isNumericDetail = portal.isRunning,
            onClick = {
                if (computerDest != null && !portal.isRunning) onSelectDestination(computerDest.id)
                else onOpenTargets()
            },
            modifier = Modifier.weight(1f)
        )
    }

    if (extraDestinations.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(extraDestinations, key = { it.id }) { dest ->
                val selected = dest.id == state.selectedDestination?.id
                DestinationChipCard(
                    destination = dest,
                    selected = selected,
                    onClick = { onSelectDestination(dest.id) }
                )
            }
        }
    }
}

@Composable
private fun TargetSlotTile(
    title: String,
    detail: String,
    icon: ImageVector,
    selected: Boolean,
    isError: Boolean,
    isNumericDetail: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .heightIn(min = 84.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = detail,
                style = if (isNumericDetail) StowMonoLabel else MaterialTheme.typography.bodySmall,
                color = when {
                    isError -> MaterialTheme.colorScheme.error
                    selected -> MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.86f)
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DestinationChipCard(
    destination: BackupDestination,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .width(168.dp)
            .heightIn(min = 76.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = destinationIcon(destination.type),
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(17.dp)
                )
                Text(
                    text = destination.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(4.dp))
            val detail = when {
                !destination.isAvailable -> "Disconnected"
                destination.freeBytes != null && destination.freeBytes > 0L -> "${Formatters.bytes(destination.freeBytes)} free"
                destination.type == DestinationType.COMPUTER_SMB -> "SMB · ${destination.host.orEmpty()}"
                destination.type == DestinationType.COMPUTER_SFTP -> "SFTP · ${destination.host.orEmpty()}"
                else -> destination.type.label
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = if (!destination.isAvailable) MaterialTheme.colorScheme.error
                else if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HealthCard(state: StowUiState) {
    val health = state.health
    val stowColors = LocalStowColors.current
    val (container, content) = when (health.level) {
        BackupHealth.Level.FRESH ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        BackupHealth.Level.DUE -> stowColors.deltaContainer to stowColors.deltaOnContainer
        else -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }
    LedgerSurface(Modifier.padding(top = 14.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.health_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(
                    text = stringResource(health.level.titleRes),
                    containerColor = container,
                    contentColor = content
                )
            }
            val last = health.lastBackup
            Text(
                text = when {
                    last == null -> stringResource(R.string.health_none_detail)
                    health.ageDays == 0 -> stringResource(R.string.health_today)
                    else -> pluralStringResource(R.plurals.health_age, health.ageDays, health.ageDays)
                },
                style = MaterialTheme.typography.bodyMedium
            )
            if (last != null && last.failedFiles > 0) {
                Text(
                    pluralStringResource(R.plurals.health_failed, last.failedFiles, last.failedFiles),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (last != null && state.totalDeltaFiles > 0) {
                Text(
                    pluralStringResource(
                        R.plurals.health_changed, state.totalDeltaFiles,
                        Formatters.count(state.totalDeltaFiles), Formatters.bytes(state.totalDeltaBytes)
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            val off = state.categories.filter { !it.enabled && it.itemCount > 0 }.map { it.category.title }
            if (off.isNotEmpty()) {
                Text(
                    stringResource(R.string.health_not_covered, off.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Text(
                stringResource(R.string.health_computer_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CategoryLedgerRow(
    summary: CategoryScanSummary,
    onToggle: (Boolean) -> Unit
) {
    val stowColors = LocalStowColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 66.dp)
            .toggleable(
                value = summary.enabled,
                role = Role.Switch,
                onValueChange = onToggle
            )
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = categoryIcon(summary.category),
            contentDescription = null,
            tint = if (summary.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = summary.category.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (summary.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val countWord = if (summary.itemCount == 1) "item" else "items"
            val subtitle = when {
                !summary.permissionGranted -> "Permission needed · ${summary.category.subtitle}"
                summary.itemCount == 0 -> summary.category.subtitle
                summary.deltaItemCount > 0 -> "${Formatters.count(summary.itemCount)} $countWord · +${Formatters.count(summary.deltaItemCount)} new"
                else -> "${Formatters.count(summary.itemCount)} $countWord · Synced"
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (!summary.permissionGranted) stowColors.deltaAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = Formatters.bytes(summary.totalBytes),
                style = StowMonoValue,
                color = if (summary.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (summary.deltaBytes > 0L && summary.enabled) {
                Text(
                    text = "+${Formatters.bytes(summary.deltaBytes)}",
                    style = StowMonoLabel,
                    color = stowColors.deltaAccent
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = summary.enabled,
            onCheckedChange = null
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageAllocationStrip(
    categories: List<CategoryScanSummary>,
    trackBackground: Color,
    photosColor: Color,
    docsColor: Color,
    commsColor: Color,
    otherColor: Color,
    legendTextColor: Color
) {
    val enabled = categories.filter { it.enabled }
    val photos = enabled.filter { it.category == BackupCategory.PHOTOS_VIDEOS }.sumOf { it.totalBytes }
    val docs = enabled.filter { it.category == BackupCategory.DOCUMENTS }.sumOf { it.totalBytes }
    val comms = enabled.filter {
        it.category in listOf(BackupCategory.CONTACTS, BackupCategory.SMS, BackupCategory.CALL_LOGS, BackupCategory.CALENDAR)
    }.sumOf { it.totalBytes }
    val other = enabled.filter {
        it.category in listOf(BackupCategory.AUDIO, BackupCategory.APPS, BackupCategory.CUSTOM_FOLDERS)
    }.sumOf { it.totalBytes }
    val total = (photos + docs + comms + other).coerceAtLeast(1L)

    val a11yBreakdown = "Storage breakdown: Media ${Formatters.bytes(photos)}, Documents ${Formatters.bytes(docs)}, Communications ${Formatters.bytes(comms)}, Apps and Audio ${Formatters.bytes(other)}"

    Column(
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = a11yBreakdown
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(9.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(trackBackground)
        ) {
            if (photos > 0L) {
                Box(Modifier.weight((photos.toFloat() / total).coerceAtLeast(0.03f)).height(9.dp).background(photosColor))
            }
            if (docs > 0L) {
                Box(Modifier.weight((docs.toFloat() / total).coerceAtLeast(0.03f)).height(9.dp).background(docsColor))
            }
            if (comms > 0L) {
                Box(Modifier.weight((comms.toFloat() / total).coerceAtLeast(0.03f)).height(9.dp).background(commsColor))
            }
            if (other > 0L) {
                Box(Modifier.weight((other.toFloat() / total).coerceAtLeast(0.03f)).height(9.dp).background(otherColor))
            }
        }

        Spacer(Modifier.height(10.dp))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LegendDot(photosColor, "Media", Formatters.bytes(photos), legendTextColor)
            LegendDot(docsColor, "Docs", Formatters.bytes(docs), legendTextColor)
            LegendDot(commsColor, "Comms", Formatters.bytes(comms), legendTextColor)
            LegendDot(otherColor, "Apps & Audio", Formatters.bytes(other), legendTextColor)
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String, value: String, textColor: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = textColor)
        Text(text = value, style = StowMonoLabel, color = textColor)
    }
}
