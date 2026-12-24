package dev.stow.backup.engine

import dev.stow.backup.data.db.IndexedFileEntity

/**
 * Decides whether an incremental Mirror backup may reference a file already stored by an earlier
 * snapshot instead of copying it again.
 *
 * The phone's index alone is not proof: it also records files that were written inside a `.zip`
 * archive, and it survives a wiped drive or a deleted snapshot. A file is only reused when a loose
 * copy of the expected size is really present on the destination.
 */
class MirrorReuse(
    private val sink: BackupSink,
    private val deviceFolder: String
) {
    private val listings = HashMap<String, Map<String, Long>>()

    fun isStoredOnDestination(prev: IndexedFileEntity): Boolean {
        if (prev.lastSnapshotId.isBlank()) return false
        val storedName = if (prev.encrypted) "${prev.relativePath}.stowenc" else prev.relativePath
        val fullPath = "StowBackups/$deviceFolder/${prev.lastSnapshotId}/$storedName"
        val directory = fullPath.substringBeforeLast('/')
        // One listing per folder: probing files one by one is far too slow over SAF and SMB.
        val sizes = listings.getOrPut(directory) {
            runCatching {
                sink.listChildren(directory).filter { !it.isDirectory }.associate { it.name to it.sizeBytes }
            }.getOrDefault(emptyMap())
        }
        val storedSize = sizes[fullPath.substringAfterLast('/')] ?: return false
        // Encrypted copies are larger than the original, so only the lower bound is known.
        return if (prev.encrypted) storedSize > prev.sizeBytes else storedSize == prev.sizeBytes
    }
}

