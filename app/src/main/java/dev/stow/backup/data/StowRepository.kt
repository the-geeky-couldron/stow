package dev.stow.backup.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import dev.stow.backup.data.db.BackupIssueEntity
import dev.stow.backup.data.db.BackupRunEntity
import dev.stow.backup.data.db.DestinationEntity
import dev.stow.backup.data.db.StowDatabase
import dev.stow.backup.data.model.BackupDestination
import dev.stow.backup.data.model.DestinationType
import dev.stow.backup.engine.DeviceScanner
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class StowRepository(
    private val context: Context,
    private val database: StowDatabase,
    private val scanner: DeviceScanner
) {
    fun observeDestinations(): Flow<List<BackupDestination>> =
        database.destinationDao().observeAll().map { entities ->
            entities.map { toModel(it) }
        }

    fun observeHistory(): Flow<List<BackupRunEntity>> =
        database.backupRunDao().observeAll()

    fun observeLatestBackup(): Flow<BackupRunEntity?> =
        database.backupRunDao().observeLatestBackup()

    fun observeAllIssues(): Flow<Map<String, List<BackupIssueEntity>>> =
        database.backupRunDao().observeAllIssues().map { list ->
            list.groupBy { it.runId }
        }

    suspend fun getAllIndexedFiles() = database.indexedFileDao().getAll()

    suspend fun getIndexedFilesForDestination(destId: String) =
        database.indexedFileDao().getAllForDestination(destId)

    suspend fun saveSafDestination(treeUri: Uri, preferredType: DestinationType): BackupDestination {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        val doc = DocumentFile.fromTreeUri(context, treeUri)
        val rawName = doc?.name?.takeIf { it.isNotBlank() } ?: preferredType.label
        val stats = scanner.getSafTreeStats(treeUri)

        // Reuse existing entry if same URI was previously linked
        val existing = database.destinationDao().getAll().firstOrNull { it.treeUri == treeUri.toString() }
        val entity = DestinationEntity(
            id = existing?.id ?: "saf_${UUID.randomUUID().toString().take(8)}",
            name = rawName,
            type = preferredType.name,
            treeUri = treeUri.toString(),
            lastBackupEpochMs = existing?.lastBackupEpochMs,
            lastFreeBytes = stats?.first ?: existing?.lastFreeBytes,
            lastTotalBytes = stats?.second ?: existing?.lastTotalBytes
        )
        database.destinationDao().upsert(entity)
        return toModel(entity)
    }

    suspend fun saveNetworkDestination(
        id: String? = null,
        name: String,
        type: DestinationType,
        host: String,
        port: Int,
        shareName: String?,
        remotePath: String,
        username: String,
        password: String
    ): BackupDestination {
        val entity = DestinationEntity(
            id = id ?: "net_${UUID.randomUUID().toString().take(8)}",
            name = name.trim().ifBlank { host.trim() },
            type = type.name,
            host = host.trim(),
            port = port,
            shareName = shareName?.trim(),
            remotePath = remotePath.trim().ifBlank { "StowBackups" },
            username = username.trim(),
            password = password
        )
        database.destinationDao().upsert(entity)
        return toModel(entity)
    }

    suspend fun deleteDestination(id: String) {
        val existing = database.destinationDao().getById(id)
        existing?.treeUri?.let { uriStr ->
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.releasePersistableUriPermission(Uri.parse(uriStr), flags)
            }
        }
        database.indexedFileDao().clearForDestination(id)
        database.destinationDao().deleteById(id)
    }

    suspend fun deleteHistoryRun(id: String) {
        database.backupRunDao().deleteById(id)
    }

    fun toModel(entity: DestinationEntity): BackupDestination {
        val type = runCatching { DestinationType.valueOf(entity.type) }.getOrDefault(DestinationType.USB_OTG)
        val isLocal = type == DestinationType.USB_OTG || type == DestinationType.MICRO_SD
        val uri = entity.treeUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val accessible = if (isLocal && uri != null) scanner.isSafTreeAccessible(uri) else true
        val liveStats = if (isLocal && uri != null && accessible) scanner.getSafTreeStats(uri) else null
        return BackupDestination(
            id = entity.id,
            name = entity.name,
            type = type,
            treeUri = entity.treeUri,
            host = entity.host,
            port = entity.port,
            shareName = entity.shareName,
            remotePath = entity.remotePath,
            username = entity.username,
            password = entity.password,
            lastBackupEpochMs = entity.lastBackupEpochMs,
            freeBytes = liveStats?.first ?: entity.lastFreeBytes,
            totalBytes = liveStats?.second ?: entity.lastTotalBytes,
            isAvailable = accessible
        )
    }
}

