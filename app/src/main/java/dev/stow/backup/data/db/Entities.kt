package dev.stow.backup.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "destinations")
data class DestinationEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: String,
    val treeUri: String? = null,
    val host: String? = null,
    val port: Int? = null,
    val shareName: String? = null,
    val remotePath: String = "StowBackups",
    val username: String? = null,
    val password: String? = null,
    val lastBackupEpochMs: Long? = null,
    val lastFreeBytes: Long? = null,
    val lastTotalBytes: Long? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "backup_runs")
data class BackupRunEntity(
    @PrimaryKey val id: String,
    val snapshotId: String,
    val direction: String,
    val destinationId: String,
    val destinationName: String,
    val destinationType: String,
    val format: String,
    val mode: String,
    val status: String,
    val startedAtMs: Long,
    val finishedAtMs: Long,
    val totalFiles: Int,
    val copiedFiles: Int,
    val skippedUnchangedFiles: Int,
    val failedFiles: Int,
    val totalBytes: Long,
    val archivedBytes: Long = 0L,
    val transferredBytes: Long,
    val avgBytesPerSec: Long,
    val verifiedSha256: Boolean,
    val rootDigestSha256: String,
    val categoriesCsv: String,
    val notes: String? = null
)

@Entity(
    tableName = "indexed_files",
    indices = [Index(value = ["destinationId", "relativePath"], unique = true)]
)
data class IndexedFileEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val destinationId: String,
    val categoryId: String,
    val relativePath: String,
    val originalPath: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val sha256: String,
    val lastSnapshotId: String,
    val encrypted: Boolean
)

@Entity(
    tableName = "backup_issues",
    foreignKeys = [
        ForeignKey(
            entity = BackupRunEntity::class,
            parentColumns = ["id"],
            childColumns = ["runId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("runId")]
)
data class BackupIssueEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val runId: String,
    val categoryId: String,
    val path: String,
    val reason: String
)

@Entity(
    tableName = "restored_files",
    indices = [Index(value = ["absolutePath"], unique = true)]
)
data class RestoredFileEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val runId: String,
    val snapshotId: String,
    val categoryId: String,
    val absolutePath: String,
    val sizeBytes: Long,
    val restoredAtMs: Long = System.currentTimeMillis()
)

