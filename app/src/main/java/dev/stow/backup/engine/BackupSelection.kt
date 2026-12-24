package dev.stow.backup.engine

import dev.stow.backup.data.model.BackupCategory

/**
 * What a backup should leave out, or, for a one-time backup, the only things it should include.
 *
 * Keys are category-relative paths such as `PhotosVideos/DCIM/Screenshots`. A key covers the item
 * itself and everything below it, so skipping a folder also skips files added to it later.
 */
data class BackupSelection(
    val excluded: Set<String> = emptySet(),
    val maxFileBytes: Long? = null,
    val only: Set<String>? = null
) {
    val isOneTime: Boolean get() = only != null

    fun includes(item: ScannedFileItem): Boolean = includes(item.selectionKey, item.sizeBytes)

    fun includes(key: String, sizeBytes: Long): Boolean {
        // A one-time backup is an explicit pick, so the everyday skip rules do not apply to it.
        if (only != null) return coveredBy(key, only)
        if (maxFileBytes != null && sizeBytes > maxFileBytes) return false
        return excluded.isEmpty() || !coveredBy(key, excluded)
    }

    companion object {
        private fun coveredBy(key: String, set: Set<String>): Boolean {
            var end = key.length
            while (end > 0) {
                if (key.substring(0, end) in set) return true
                end = key.lastIndexOf('/', end - 1)
            }
            return false
        }

        /**
         * The smallest set of folders and files that describes everything left unticked.
         * Rules for things that are not in [items] right now (for example an unplugged app folder)
         * are carried over from [previous] instead of being forgotten.
         */
        fun exclusionsFrom(items: List<PickerItem>, ticked: Set<String>, previous: Set<String>): Set<String> {
            val result = previous.filterTo(mutableSetOf()) { old ->
                items.none { it.key == old || it.key.startsWith("$old/") || old.startsWith("${it.key}/") }
            }
            fun visit(level: List<PickerItem>, depth: Int) {
                for ((_, group) in level.groupBy { it.segment(depth) }) {
                    if (group.all { it.key in ticked }) continue
                    val folder = group.first().ancestor(depth)
                    when {
                        folder == null -> result += group.filter { it.key !in ticked }.map { it.key }
                        group.none { it.key in ticked } -> result += folder
                        else -> visit(group, depth + 1)
                    }
                }
            }
            visit(items, 0)
            // A category with nothing ticked is switched off as a whole, not listed as a skipped folder.
            return result - BackupCategory.entries.map { it.folderName }.toSet()
        }
    }
}

