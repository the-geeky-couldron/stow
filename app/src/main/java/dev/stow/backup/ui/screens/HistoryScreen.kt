package dev.stow.backup.ui.screens

import android.content.Context
import android.content.Intent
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
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.stow.backup.data.db.BackupIssueEntity
import dev.stow.backup.data.db.BackupRunEntity
import dev.stow.backup.data.model.RunDirection
import dev.stow.backup.data.model.RunStatus
import dev.stow.backup.data.model.StorageFormat
import dev.stow.backup.R
import dev.stow.backup.ui.StowUiState
import dev.stow.backup.ui.components.LedgerDivider
import dev.stow.backup.ui.components.LedgerSurface
import dev.stow.backup.ui.components.RunStatusPill
import dev.stow.backup.ui.components.SectionHeading
import dev.stow.backup.ui.theme.StowMonoLabel
import dev.stow.backup.ui.theme.StowMonoValue
import dev.stow.backup.util.Formatters
import dev.stow.backup.util.HistoryExport
import java.io.File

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

    var query by remember { mutableStateOf("") }
    val context = LocalContext.current
    val totals = remember(state.history) { HistoryExport.totals(state.history) }

    val filtered = remember(state.history, state.issuesByRunId, filter, query) {
        state.history.filter { run ->
            HistoryExport.matches(run, state.issuesByRunId[run.id].orEmpty(), query) &&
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

        if (state.history.isNotEmpty()) {
            item(key = "history_tools") {
                Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.history_totals, totals.backups, Formatters.count(totals.backups),
                            Formatters.bytes(totals.bytesProtected), Formatters.bytes(totals.bytesSaved)
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.history_search)) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        enabled = filtered.isNotEmpty(),
                        onClick = { if (!shareCsv(context, filtered)) onCopiedNotice(context.getString(R.string.share_failed)) }
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.history_export))
                    }
                }
            }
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
                    onShare = { shareReceipt(context, run) },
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
    onShare: () -> Unit,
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
                        TextButton(onClick = onShare) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.history_share_receipt))
                        }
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

private fun shareReceipt(context: Context, run: BackupRunEntity) {
    val text = buildString {
        appendLine("Stow · ${run.destinationName}")
        appendLine(Formatters.exactTimestamp(run.startedAtMs))
        appendLine("${Formatters.count(run.totalFiles)} · ${Formatters.bytes(run.totalBytes)}")
        run.notes?.let { appendLine(it) }
        if (run.rootDigestSha256.isNotBlank()) appendLine("SHA-256 ${run.rootDigestSha256}")
    }
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text.trim())
    context.startActivity(Intent.createChooser(send, null))
}

private fun shareCsv(context: Context, runs: List<BackupRunEntity>): Boolean = runCatching {
    val file = File(context.cacheDir, "share/stow-history.csv")
    file.parentFile?.mkdirs()
    file.writeText(HistoryExport.csv(runs))
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).setType("text/csv")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, null))
}.isSuccess
