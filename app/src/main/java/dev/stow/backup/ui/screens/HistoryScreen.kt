package dev.stow.backup.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stow.backup.data.db.BackupIssueEntity
import dev.stow.backup.data.db.BackupRunEntity
import dev.stow.backup.data.model.RunDirection
import dev.stow.backup.data.model.RunStatus
import dev.stow.backup.data.model.StorageFormat
import dev.stow.backup.ui.StowUiState
import dev.stow.backup.ui.components.LedgerDivider
import dev.stow.backup.ui.components.LedgerSurface
import dev.stow.backup.ui.components.RunStatusPill
import dev.stow.backup.ui.components.SectionHeading
import dev.stow.backup.ui.theme.StowMonoLabel
import dev.stow.backup.ui.theme.StowMonoValue
import dev.stow.backup.util.Formatters

private enum class HistoryFilter(val label: String) {
    ALL("All"),
    BACKUPS("Backups"),
    RESTORES("Restores"),
    ISSUES("With issues")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryScreen(
    state: StowUiState,
    onDeleteRun: (String) -> Unit,
    onCopiedNotice: (String) -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val clipboard = LocalClipboardManager.current
    var filter by remember { mutableStateOf(HistoryFilter.ALL) }
    var expandedRunId by remember { mutableStateOf<String?>(null) }

    val filtered = remember(state.history, filter) {
        state.history.filter { run ->
            when (filter) {
                HistoryFilter.ALL -> true
                HistoryFilter.BACKUPS -> run.direction == RunDirection.BACKUP.name
                HistoryFilter.RESTORES -> run.direction == RunDirection.RESTORE.name
                HistoryFilter.ISSUES -> run.failedFiles > 0 || run.status != RunStatus.VERIFIED.name
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 4.dp,
            bottom = contentPadding.calculateBottomPadding() + 32.dp
        )
    ) {
        item(key = "history_heading") {
            SectionHeading(
                title = "Verification ledger",
                trailing = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = Formatters.count(state.history.size),
                            style = StowMonoLabel,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "recorded",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }

        item(key = "history_filters") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 14.dp)
            ) {
                HistoryFilter.entries.forEach { f ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text(f.label) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "empty_history") {
                LedgerSurface {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = if (state.history.isEmpty()) "No backup receipts yet" else "No matching entries",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Every backup and restore records its SHA-256 manifest digest, transfer speed, exact file counts, and any skipped items here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { run ->
                val expanded = expandedRunId == run.id
                val issues = state.issuesByRunId[run.id].orEmpty()
                HistoryReceiptItem(
                    run = run,
                    issues = issues,
                    expanded = expanded,
                    onToggleExpand = { expandedRunId = if (expanded) null else run.id },
                    onCopyDigest = {
                        clipboard.setText(AnnotatedString(run.rootDigestSha256))
                        onCopiedNotice("Copied SHA-256 digest")
                    },
                    onDelete = { onDeleteRun(run.id) }
                )
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun HistoryReceiptItem(
    run: BackupRunEntity,
    issues: List<BackupIssueEntity>,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onCopyDigest: () -> Unit,
    onDelete: () -> Unit
) {
    val status = runCatching { RunStatus.valueOf(run.status) }.getOrDefault(RunStatus.VERIFIED)
    val direction = runCatching { RunDirection.valueOf(run.direction) }.getOrDefault(RunDirection.BACKUP)
    val encrypted = run.format == StorageFormat.ENCRYPTED_VAULT.name || run.format == "COMPRESSED_ENCRYPTED"
    val formatLabel = when (run.format) {
        "COMPRESSED_ZIP" -> "Compressed Archive (.zip)"
        "COMPRESSED_ENCRYPTED" -> "Compressed AES-256 Vault"
        StorageFormat.ENCRYPTED_VAULT.name -> "Encrypted Folder Mirror"
        else -> "Browseable Mirror"
    }
    val savedPct = dev.stow.backup.engine.CompressionPolicy.percentSaved(run.totalBytes, run.archivedBytes)

    LedgerSurface {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${direction.label} · ${run.destinationName}",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (encrypted) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Encrypted vault",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = Formatters.exactTimestamp(run.startedAtMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                RunStatusPill(status = status)
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${Formatters.count(run.totalFiles)} files · ${Formatters.bytes(run.totalBytes)}",
                    style = StowMonoValue,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = Formatters.shortDigest(run.rootDigestSha256),
                        style = StowMonoLabel,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse receipt" else "Expand receipt",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column {
                LedgerDivider()
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReceiptDetailRow("Snapshot ID", run.snapshotId, isTelemetry = true)
                    ReceiptDetailRow("Copied / Unchanged", "${Formatters.count(run.copiedFiles)} copied · ${Formatters.count(run.skippedUnchangedFiles)} unchanged", isTelemetry = true)
                    if (run.archivedBytes > 0L && run.archivedBytes != run.totalBytes) {
                        val pctText = if (savedPct > 0) " ($savedPct% saved)" else ""
                        ReceiptDetailRow("Compressed size", "${Formatters.bytes(run.archivedBytes)}$pctText", isTelemetry = true)
                    }
                    ReceiptDetailRow("Transferred", "${Formatters.bytes(run.transferredBytes)} (${Formatters.speed(run.avgBytesPerSec)})", isTelemetry = true)
                    ReceiptDetailRow("Duration", Formatters.duration(((run.finishedAtMs - run.startedAtMs).coerceAtLeast(0L)) / 1000L), isTelemetry = true)
                    ReceiptDetailRow("Format", formatLabel, isTelemetry = false)
                    ReceiptDetailRow("SHA-256 Check", if (run.verifiedSha256) "Verified on read-back" else "Not verified", isTelemetry = false)
                    if (!run.notes.isNullOrBlank()) {
                        ReceiptDetailRow("Summary", run.notes, isTelemetry = false)
                    }

                    if (run.rootDigestSha256.isNotBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Root SHA-256 Digest",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = run.rootDigestSha256,
                                    style = StowMonoLabel,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            IconButton(onClick = onCopyDigest) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy SHA-256")
                            }
                        }
                    }

                    if (issues.isNotEmpty()) {
                        LedgerDivider()
                        Text(
                            text = "Skipped or failed items (${issues.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        issues.take(15).forEach { issue ->
                            Column(modifier = Modifier.padding(vertical = 2.dp)) {
                                Text(
                                    text = issue.path,
                                    style = StowMonoLabel,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = issue.reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        if (issues.size > 15) {
                            Text(
                                text = "…and ${issues.size - 15} more recorded in manifest.json",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = onDelete) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Remove from ledger")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReceiptDetailRow(label: String, value: String, isTelemetry: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = if (isTelemetry) StowMonoLabel else MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
