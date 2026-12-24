package dev.stow.backup.engine

import dev.stow.backup.R
import dev.stow.backup.data.model.BackupManifest
import dev.stow.backup.util.tr
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.Json

/** Deletes one backup from a destination, but only when nothing else needs it. */
class SnapshotCleanup(private val sink: BackupSink) {

    sealed interface Check {
        data object Safe : Check

        /** Newer incremental backups read unchanged files from this one. */
        data class NeededBy(val snapshotIds: List<String>) : Check

        /** A neighbouring manifest cannot be read, so it is unknown whether it needs this backup. */
        data class Unreadable(val snapshotId: String) : Check
        data object NotABackup : Check
    }

    fun check(snapshotPath: String): Check {
        val (device, snapshotId) = parse(snapshotPath) ?: return Check.NotABackup
        val deviceDir = "$ROOT/$device"
        // Listed strictly: a listing error must stop the deletion, not look like "no other backups".
        val folders = sink.listChildren(deviceDir).filter { it.isDirectory }.map { it.name }
        if (snapshotId !in folders) return Check.NotABackup
        val dependents = mutableListOf<String>()
        for (folder in folders) {
            if (sink.listChildren("$deviceDir/$folder").none { it.name == MANIFEST }) {
                if (folder == snapshotId) return Check.NotABackup
                continue // An interrupted backup: it has no manifest, so nothing can be restored through it.
            }
            val manifest = runCatching { readManifest("$deviceDir/$folder/$MANIFEST") }.getOrNull()
            if (folder == snapshotId) continue
            if (manifest == null) return Check.Unreadable(folder)
            if (manifest.entries.any { it.sourceSnapshotId == snapshotId }) dependents += folder
        }
        return if (dependents.isEmpty()) Check.Safe else Check.NeededBy(dependents.sorted())
    }

    /** Removes the backup. The manifest goes last, so an interrupted deletion can simply be repeated. */
    fun delete(snapshotPath: String) {
        if (check(snapshotPath) != Check.Safe) throw IOException(tr(R.string.err_delete_unsafe))
        val (device, snapshotId) = parse(snapshotPath)!!
        val dir = "$ROOT/$device/$snapshotId"
        for (child in sink.listChildren(dir)) {
            if (child.name != MANIFEST) sink.delete("$dir/${child.name}")
        }
        if (sink.listChildren(dir).any { it.name != MANIFEST }) {
            throw IOException(tr(R.string.err_delete_some))
        }
        sink.delete("$dir/$MANIFEST")
        sink.delete(dir)
    }

    private fun readManifest(path: String): BackupManifest {
        val raw = sink.readFile(path)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IOException(tr(R.string.err_read, path))
        return json.decodeFromString(raw)
    }

    companion object {
        private const val ROOT = "StowBackups"
        private const val MANIFEST = "manifest.json"
        private val json = Json { ignoreUnknownKeys = true }

        /** Held while a backup is written or deleted, so a new backup can never build on one being removed. */
        val destinationLock = Mutex()

        internal fun parse(snapshotPath: String): Pair<String, String>? {
            val parts = snapshotPath.split('/')
            if (parts.size != 3 || parts[0] != ROOT) return null
            if (parts.any { it.isBlank() || it == "." || it == ".." || '\\' in it }) return null
            return parts[1] to parts[2]
        }

        /** Space a backup takes up itself, without files it only references from older backups. */
        fun storedBytes(manifest: BackupManifest): Long =
            if (!manifest.archiveFileName.isNullOrBlank()) manifest.archivedBytes
            else manifest.entries.filter { it.sourceSnapshotId.isNullOrBlank() || it.sourceSnapshotId == manifest.snapshotId }
                .sumOf { it.sizeBytes }
    }
}

