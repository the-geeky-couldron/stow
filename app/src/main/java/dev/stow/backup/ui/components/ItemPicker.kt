package dev.stow.backup.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.stow.backup.R
import dev.stow.backup.engine.PickerItem
import dev.stow.backup.engine.PickerRow
import dev.stow.backup.engine.PickerTree
import dev.stow.backup.ui.theme.StowMonoLabel
import dev.stow.backup.util.Formatters

/**
 * Full-screen tick list of folders, files and apps, shared by "choose what to back up" and
 * "choose files to restore". [items] is null while the phone is still being read.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemPicker(
    title: String,
    items: List<PickerItem>?,
    initiallyTicked: Set<String>,
    onDismiss: () -> Unit,
    actions: @Composable (ticked: Set<String>) -> Unit
) {
    var ticked by remember(items) { mutableStateOf(initiallyTicked) }
    var folder by remember(items) { mutableStateOf("") }
    var query by remember(items) { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(folder, query) { listState.scrollToItem(0) }

    fun goBack() {
        when {
            query.isNotEmpty() -> query = ""
            folder.isNotEmpty() -> folder = folder.substringBeforeLast('/', "")
            else -> onDismiss()
        }
    }

    Dialog(
        onDismissRequest = ::goBack,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize().imePadding(),
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = if (folder.isEmpty()) title else folderTitle(folder, items.orEmpty()),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = ::goBack) {
                            Icon(
                                if (folder.isEmpty() && query.isEmpty()) Icons.Rounded.Close
                                else Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.action_back)
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (!items.isNullOrEmpty()) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                            val chosen = remember(items, ticked) { items.filter { it.key in ticked } }
                            Text(
                                text = pluralStringResource(
                                    R.plurals.picker_selected, chosen.size, Formatters.count(chosen.size)
                                ) + " · " + Formatters.bytes(chosen.sumOf { it.sizeBytes }),
                                style = StowMonoLabel,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.size(10.dp))
                            actions(ticked)
                        }
                    }
                }
            }
        ) { padding ->
            when {
                items == null -> Column(
                    Modifier.fillMaxSize().padding(padding),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) { CircularProgressIndicator() }

                items.isEmpty() -> Text(
                    text = stringResource(R.string.picker_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(padding).padding(24.dp)
                )

                else -> {
                    val rows = remember(items, folder, ticked, query) {
                        PickerTree.rows(items, folder, ticked, query)
                    }
                    Column(Modifier.fillMaxSize().padding(padding)) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text(stringResource(R.string.picker_search)) },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                        )
                        val shown = remember(rows, items) {
                            rows.flatMapTo(mutableSetOf()) { PickerTree.keysUnder(items, it) }
                        }
                        Row(Modifier.padding(horizontal = 8.dp)) {
                            TextButton(onClick = { ticked = ticked + shown }) {
                                Text(stringResource(R.string.picker_select_all))
                            }
                            TextButton(onClick = { ticked = ticked - shown }) {
                                Text(stringResource(R.string.picker_select_none))
                            }
                        }
                        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
                            items(rows, key = { it.key }) { row ->
                                PickerRowView(
                                    row = row,
                                    onOpen = { if (row is PickerRow.Folder) folder = row.key },
                                    onToggle = { tick ->
                                        val keys = PickerTree.keysUnder(items, row)
                                        ticked = if (tick) ticked + keys else ticked - keys
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun folderTitle(folder: String, items: List<PickerItem>): String =
    if ('/' in folder) folder.substringAfterLast('/')
    else items.firstOrNull { it.key.startsWith("$folder/") }?.category?.title ?: folder

@Composable
private fun PickerRowView(row: PickerRow, onOpen: () -> Unit, onToggle: (Boolean) -> Unit) {
    val state = when (row) {
        is PickerRow.Leaf -> if (row.ticked) ToggleableState.On else ToggleableState.Off
        is PickerRow.Folder -> when (row.tickedCount) {
            0 -> ToggleableState.Off
            row.itemCount -> ToggleableState.On
            else -> ToggleableState.Indeterminate
        }
    }
    val toggle = { onToggle(state != ToggleableState.On) }
    val isCategory = row is PickerRow.Folder && '/' !in row.key
    val name = if (isCategory) (row as PickerRow.Folder).category.title else row.title
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable(onClick = if (row is PickerRow.Folder) onOpen else toggle)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TriStateCheckbox(
            state = state,
            onClick = toggle,
            modifier = Modifier.semantics { contentDescription = name }
        )
        Icon(
            imageVector = when {
                isCategory -> categoryIcon((row as PickerRow.Folder).category)
                row is PickerRow.Folder -> Icons.Rounded.Folder
                row is PickerRow.Leaf && '/' !in row.key.removePrefix("Apps/") -> categoryIcon(row.item.category)
                else -> Icons.AutoMirrored.Rounded.InsertDriveFile
            },
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val detail = if (row is PickerRow.Folder) {
                stringResource(
                    R.string.picker_folder_detail, Formatters.count(row.tickedCount), Formatters.count(row.itemCount)
                ) + " · " + Formatters.bytes(row.sizeBytes)
            } else {
                Formatters.bytes(row.sizeBytes)
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (row is PickerRow.Folder) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
