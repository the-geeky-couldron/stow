package dev.stow.backup.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stow.backup.data.model.BackupDestination
import dev.stow.backup.data.model.DestinationType
import dev.stow.backup.ui.StowUiState
import dev.stow.backup.ui.components.ActiveTransferBanner
import dev.stow.backup.ui.components.LedgerDivider
import dev.stow.backup.ui.components.LedgerSurface
import dev.stow.backup.ui.components.SectionHeading
import dev.stow.backup.ui.components.StatusPill
import dev.stow.backup.ui.components.destinationIcon
import dev.stow.backup.ui.theme.LinenSurfaceLowest
import dev.stow.backup.ui.theme.StowMonoCode
import dev.stow.backup.ui.theme.StowMonoLabel
import dev.stow.backup.ui.theme.StowMonoValue
import dev.stow.backup.util.Formatters

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TargetsScreen(
    state: StowUiState,
    onLinkUsbDrive: () -> Unit,
    onLinkSdCard: () -> Unit,
    onRefreshVolumes: () -> Unit,
    onSelectDestination: (String) -> Unit,
    onDeleteDestination: (String) -> Unit,
    onToggleWiFiPortal: () -> Unit,
    onSaveNetworkProfile: (
        name: String,
        type: DestinationType,
        host: String,
        port: Int,
        shareName: String?,
        remotePath: String,
        username: String,
        password: String
    ) -> Unit,
    onTestNetworkProfile: (
        type: DestinationType,
        host: String,
        port: Int,
        shareName: String?,
        remotePath: String,
        username: String,
        password: String
    ) -> Unit,
    onClearNetworkTest: () -> Unit,
    onCancelRestore: () -> Unit,
    onDismissRestoreStatus: () -> Unit,
    onCopiedNotice: (String) -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val clipboard = LocalClipboardManager.current
    var showAddNetworkDialog by remember { mutableStateOf(false) }

    val removableDestinations = state.destinations.filter {
        it.type == DestinationType.USB_OTG || it.type == DestinationType.MICRO_SD
    }
    val networkDestinations = state.destinations.filter {
        it.type == DestinationType.COMPUTER_SMB || it.type == DestinationType.COMPUTER_SFTP
    }
    val removableVolumes = state.detectedVolumes.filter { !it.isPrimaryInternal }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 4.dp,
            bottom = contentPadding.calculateBottomPadding() + 32.dp
        )
    ) {
        item(key = "targets_restore_progress") {
            ActiveTransferBanner(
                state = state.activeRestore,
                onTogglePause = null,
                onCancel = onCancelRestore,
                onDismiss = onDismissRestoreStatus
            )
        }

        // Section 1: USB-OTG & microSD Drives
        item(key = "usb_sd_heading") {
            SectionHeading(
                title = "USB-C & microSD storage",
                trailing = {
                    IconButton(onClick = onRefreshVolumes) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Detect attached drives")
                    }
                }
            )
        }

        item(key = "usb_sd_card") {
            LedgerSurface {
                // Detected live hardware volumes
                if (removableVolumes.isNotEmpty()) {
                    removableVolumes.forEach { vol ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = destinationIcon(vol.type),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(vol.label, style = MaterialTheme.typography.titleSmall)
                                if (vol.isMounted && vol.totalBytes > 0L) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "Detected ·",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "${Formatters.bytes(vol.freeBytes)} / ${Formatters.bytes(vol.totalBytes)}",
                                            style = StowMonoLabel,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "Detected · Link folder via Android picker to grant write access",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        LedgerDivider()
                    }
                }

                // Linked persistent SAF destinations
                if (removableDestinations.isEmpty()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "No USB drive or microSD folder linked yet",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Plug in a USB-C flash drive, SSD, or insert a microSD card, then choose its root folder once. Stow keeps persistent write access across reboots.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    removableDestinations.forEachIndexed { idx, dest ->
                        SavedDestinationRow(
                            destination = dest,
                            isSelected = dest.id == state.selectedDestination?.id,
                            onSelect = { onSelectDestination(dest.id) },
                            onDelete = { onDeleteDestination(dest.id) }
                        )
                        if (idx < removableDestinations.lastIndex) {
                            LedgerDivider()
                        }
                    }
                }

                LedgerDivider()

                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(onClick = onLinkUsbDrive) {
                        Icon(Icons.Rounded.Usb, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Link USB-C Drive")
                    }
                    FilledTonalButton(onClick = onLinkSdCard) {
                        Icon(Icons.Rounded.SdStorage, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Link microSD Card")
                    }
                }
            }
        }

        // Section 2: Computer — Direct USB-C Cable (MacBook/Laptop) & Local Wi-Fi Link
        item(key = "wifi_portal_heading") {
            SectionHeading(title = "Computer · USB-C & Wi-Fi link")
        }

        item(key = "wifi_portal_card") {
            val portal = state.wifiPortal
            LedgerSurface {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 68.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Wifi,
                            contentDescription = null,
                            tint = if (portal.isRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = if (portal.isRunning) "Laptop link active (USB-C & Wi-Fi)" else "Start laptop backup & restore link",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Stream smart-compressed backups to any MacBook, Windows, or Linux laptop over USB-C cable (adb) or Wi-Fi—zero temp space on your phone.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = portal.isRunning,
                        onCheckedChange = { onToggleWiFiPortal() }
                    )
                }

                if (portal.errorMessage != null) {
                    LedgerDivider()
                    Text(
                        text = portal.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(16.dp)
                    )
                }

                if (portal.isRunning && portal.url.isNotBlank()) {
                    LedgerDivider()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val fullJoinUrl = "${portal.url}/?pin=${portal.pin}"
                        val qrBitmap = remember(fullJoinUrl) {
                            Formatters.generateQrBitmap(fullJoinUrl, 420)
                        }
                        if (qrBitmap != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(LinenSurfaceLowest)
                                    .padding(10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    bitmap = qrBitmap.asImageBitmap(),
                                    contentDescription = "QR code to open Stow backup portal on your computer",
                                    modifier = Modifier.size(184.dp)
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "MacBook / Laptop over USB-C cable",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = portal.usbAdbCommand,
                                    style = StowMonoLabel,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(portal.usbAdbCommand))
                                    onCopiedNotice("Copied USB-C adb tunnel command")
                                }
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy USB-C command")
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (portal.usbTetherUrl != null) "USB Tether / Wi-Fi address" else "Wi-Fi browser address",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = portal.usbTetherUrl ?: portal.url,
                                    style = StowMonoValue,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = {
                                    val addr = portal.usbTetherUrl ?: portal.url
                                    clipboard.setText(AnnotatedString(addr))
                                    onCopiedNotice("Copied $addr")
                                }
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy portal URL")
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "One-time access PIN",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = portal.pin,
                                    style = StowMonoCode,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            val statusText = when {
                                portal.activeRestores > 0 -> "Restoring"
                                portal.activeDownloads > 0 -> "${portal.activeDownloads} downloading"
                                else -> "Listening"
                            }
                            StatusPill(
                                text = statusText,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                icon = Icons.Rounded.CheckCircle
                            )
                        }

                        if (!portal.lastRestoreSummary.isNullOrBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Last laptop restore: ${portal.lastRestoreSummary}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }

        // Section 3: Computer — Direct Shared Folder Push (SMB2/3 & SFTP)
        item(key = "network_heading") {
            SectionHeading(
                title = "Computer · SMB & SFTP folders",
                trailing = {
                    TextButton(
                        onClick = {
                            onClearNetworkTest()
                            showAddNetworkDialog = true
                        }
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add share")
                    }
                }
            )
        }

        item(key = "network_list") {
            LedgerSurface {
                if (networkDestinations.isEmpty()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "No computer shared folders configured",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Push incremental SHA-256 verified backups directly to macOS File Sharing (SMB), Windows shared folders (SMB), or SSH/SFTP over Wi-Fi or USB tethering.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = {
                                onClearNetworkTest()
                                showAddNetworkDialog = true
                            }
                        ) {
                            Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Configure SMB or SFTP")
                        }
                    }
                } else {
                    networkDestinations.forEachIndexed { idx, dest ->
                        SavedDestinationRow(
                            destination = dest,
                            isSelected = dest.id == state.selectedDestination?.id,
                            onSelect = { onSelectDestination(dest.id) },
                            onDelete = { onDeleteDestination(dest.id) }
                        )
                        if (idx < networkDestinations.lastIndex) {
                            LedgerDivider()
                        }
                    }
                }
            }
        }
    }

    if (showAddNetworkDialog) {
        AddNetworkTargetDialog(
            isTesting = state.isTestingNetwork,
            testStatus = state.networkTestStatus,
            onDismiss = { showAddNetworkDialog = false },
            onTest = onTestNetworkProfile,
            onSave = { name, type, host, port, share, path, user, pass ->
                onSaveNetworkProfile(name, type, host, port, share, path, user, pass)
                showAddNetworkDialog = false
            }
        )
    }
}

@Composable
private fun SavedDestinationRow(
    destination: BackupDestination,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = destinationIcon(destination.type),
                contentDescription = null,
                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = destination.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isSelected) {
                        StatusPill(
                            text = "Active",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            icon = Icons.Rounded.CheckCircle
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                val meta = when (destination.type) {
                    DestinationType.COMPUTER_SMB ->
                        "SMB · //${destination.host}/${destination.shareName}/${destination.remotePath}"
                    DestinationType.COMPUTER_SFTP ->
                        "SFTP · ${destination.username}@${destination.host}:${destination.port ?: 22}/${destination.remotePath}"
                    else -> {
                        val avail = if (destination.isAvailable) "Mounted" else "Disconnected"
                        "$avail · Last backup ${Formatters.timestamp(destination.lastBackupEpochMs)}"
                    }
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (!destination.isAvailable) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Remove ${destination.name}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (destination.freeBytes != null && destination.totalBytes != null && destination.totalBytes > 0L) {
            val used = (destination.totalBytes - destination.freeBytes).coerceAtLeast(0L)
            val fraction = (used.toFloat() / destination.totalBytes.toFloat()).coerceIn(0f, 1f)
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${Formatters.bytes(destination.freeBytes)} free of ${Formatters.bytes(destination.totalBytes)}",
                style = StowMonoLabel,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AddNetworkTargetDialog(
    isTesting: Boolean,
    testStatus: String?,
    onDismiss: () -> Unit,
    onTest: (DestinationType, String, Int, String?, String, String, String) -> Unit,
    onSave: (String, DestinationType, String, Int, String?, String, String, String) -> Unit
) {
    var type by remember { mutableStateOf(DestinationType.COMPUTER_SMB) }
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("445") }
    var shareName by remember { mutableStateOf("") }
    var remotePath by remember { mutableStateOf("StowBackups") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Computer Folder") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = type == DestinationType.COMPUTER_SMB,
                        onClick = { type = DestinationType.COMPUTER_SMB; port = "445" },
                        label = { Text("SMB (Mac / Win)") }
                    )
                    FilterChip(
                        selected = type == DestinationType.COMPUTER_SFTP,
                        onClick = { type = DestinationType.COMPUTER_SFTP; port = "22" },
                        label = { Text("SFTP (SSH)") }
                    )
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Label (e.g. MacBook Pro)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it; validationError = null },
                        label = { Text("IP or Hostname") },
                        singleLine = true,
                        modifier = Modifier.weight(2f)
                    )
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Port") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (type == DestinationType.COMPUTER_SMB) {
                    OutlinedTextField(
                        value = shareName,
                        onValueChange = { shareName = it; validationError = null },
                        label = { Text("Shared folder name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = remotePath,
                    onValueChange = { remotePath = it },
                    label = { Text("Subfolder path") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Username") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        enabled = !isTesting && host.isNotBlank(),
                        onClick = {
                            onTest(
                                type,
                                host,
                                port.toIntOrNull() ?: if (type == DestinationType.COMPUTER_SMB) 445 else 22,
                                shareName.ifBlank { null },
                                remotePath,
                                username,
                                password
                            )
                        }
                    ) {
                        if (isTesting) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("Test Connection")
                    }
                }

                if (testStatus != null) {
                    Text(
                        text = testStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (testStatus.startsWith("Success")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
                if (validationError != null) {
                    Text(
                        text = validationError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (host.isBlank()) {
                        validationError = "Enter your computer's local IP or hostname."
                    } else if (type == DestinationType.COMPUTER_SMB && shareName.isBlank()) {
                        validationError = "Enter the SMB shared folder name."
                    } else {
                        onSave(
                            name.ifBlank { host },
                            type,
                            host,
                            port.toIntOrNull() ?: if (type == DestinationType.COMPUTER_SMB) 445 else 22,
                            shareName.ifBlank { null },
                            remotePath.ifBlank { "StowBackups" },
                            username,
                            password
                        )
                    }
                }
            ) {
                Text("Save Target")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
