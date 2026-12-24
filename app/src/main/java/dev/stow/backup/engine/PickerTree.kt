package dev.stow.backup.engine

import dev.stow.backup.data.model.BackupCategory
import dev.stow.backup.data.model.ManifestEntry

/**
 * One tickable thing in the backup and restore pickers: a file, a whole app, or a data export such
 * as Contacts. [members] are the underlying paths it stands for.
 */
data class PickerItem(
    val category: BackupCategory,
    val key: String,
    val title: String,
    val sizeBytes: Long,
    val members: List<String>
) {
    fun segment(depth: Int): String = key.split('/').getOrElse(depth) { "" }

    /** The folder containing this item at [depth], or null when the item itself sits at that level. */
    fun ancestor(depth: Int): String? {
        val parts = key.split('/')
        return if (depth >= parts.size - 1) null else parts.take(depth + 1).joinToString("/")
    }
}

sealed interface PickerRow {
    val key: String
    val title: String
    val sizeBytes: Long

    data class Folder(
        override val key: String,
        override val title: String,
        override val sizeBytes: Long,
        val category: BackupCategory,
        val itemCount: Int,
        val tickedCount: Int
    ) : PickerRow

    data class Leaf(val item: PickerItem, val ticked: Boolean) : PickerRow {
        override val key get() = item.key
        override val title get() = item.title
        override val sizeBytes get() = item.sizeBytes
    }
}

object PickerTree {
    /** Categories saved as a single export; picking half of one would make no sense. */
    val STRUCTURED = setOf(
        BackupCategory.CONTACTS, BackupCategory.SMS, BackupCategory.CALL_LOGS, BackupCategory.CALENDAR
    )

    private const val APPS_ROOT = "Apps"

    fun fromScan(files: List<ScannedFileItem>): List<PickerItem> =
        group(files.map { Source(it.category, it.relativePath, it.selectionKey, it.sizeBytes, it.selectionKey) })

    fun fromManifest(entries: List<ManifestEntry>): List<PickerItem> =
        group(
            entries.mapNotNull { e ->
                val category = BackupCategory.fromId(e.categoryId) ?: return@mapNotNull null
                val path = e.relativePath.removeSuffix(".stowenc")
                Source(category, path, path, e.sizeBytes, e.relativePath)
            }
        )

    /** Folders first, then files, both alphabetical. With a [query], matching items from everywhere below. */
    fun rows(items: List<PickerItem>, folder: String, ticked: Set<String>, query: String = ""): List<PickerRow> {
        val inside = if (folder.isEmpty()) items else items.filter { it.key.startsWith("$folder/") }
        if (query.isNotBlank()) {
            val q = query.trim()
            return inside
                .filter { it.title.contains(q, ignoreCase = true) || it.key.contains(q, ignoreCase = true) }
                .sortedBy { it.title.lowercase() }
                .map { PickerRow.Leaf(it, it.key in ticked) }
        }
        val depth = if (folder.isEmpty()) 0 else folder.count { it == '/' } + 1
        val folders = LinkedHashMap<String, FolderTotals>()
        val leaves = mutableListOf<PickerRow.Leaf>()
        for (item in inside) {
            val parent = item.ancestor(depth)
            if (parent == null) {
                leaves += PickerRow.Leaf(item, item.key in ticked)
            } else {
                folders.getOrPut(parent) { FolderTotals(item.category) }.add(item, item.key in ticked)
            }
        }
        return folders.map { (key, t) ->
            PickerRow.Folder(key, key.substringAfterLast('/'), t.bytes, t.category, t.count, t.ticked)
        }.sortedBy { if (folder.isEmpty()) it.category.ordinal.toString().padStart(2, '0') else it.title.lowercase() } +
            leaves.sortedBy { if (folder.isEmpty()) it.item.category.ordinal.toString().padStart(2, '0') else it.title.lowercase() }
    }

    /** Every item a row stands for: itself, or everything inside the folder. */
    fun keysUnder(items: List<PickerItem>, row: PickerRow): Set<String> = when (row) {
        is PickerRow.Leaf -> setOf(row.item.key)
        is PickerRow.Folder -> items.filter { it.key.startsWith("${row.key}/") }.mapTo(mutableSetOf()) { it.key }
    }

    private class FolderTotals(val category: BackupCategory) {
        var bytes = 0L
        var count = 0
        var ticked = 0
        fun add(item: PickerItem, isTicked: Boolean) {
            bytes += item.sizeBytes
            count++
            if (isTicked) ticked++
        }
    }

    private data class Source(
        val category: BackupCategory,
        val path: String,
        val key: String,
        val sizeBytes: Long,
        val member: String
    )

    private fun group(sources: List<Source>): List<PickerItem> =
        sources.groupBy { itemKey(it) }.map { (key, parts) ->
            val first = parts.first()
            PickerItem(
                category = first.category,
                key = key,
                title = if (first.category in STRUCTURED) first.category.title else title(first, key),
                sizeBytes = parts.sumOf { it.sizeBytes },
                members = parts.map { it.member }.distinct()
            )
        }

    private fun itemKey(source: Source): String = when {
        source.category in STRUCTURED -> source.category.folderName
        // A Play Store app is several APKs that only install together.
        source.category == BackupCategory.APPS -> source.key.split('/').take(2).joinToString("/")
        else -> source.key
    }

    private fun title(source: Source, key: String): String {
        if (source.category != BackupCategory.APPS) return key.substringAfterLast('/')
        // Apps are stored as Label_com.package.name.apk or .apks/
        val stored = source.path.removePrefix("$APPS_ROOT/").substringBefore('/')
        return stored.removeSuffix(".apks").removeSuffix(".apk")
            .replace(Regex("_[A-Za-z][A-Za-z0-9]*(\\.[A-Za-z0-9_]+)+$"), "")
            .replace('_', ' ').trim().ifBlank { stored }
    }
}

