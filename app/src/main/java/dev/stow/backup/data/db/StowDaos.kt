package dev.stow.backup.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DestinationDao {
    @Query("SELECT * FROM destinations ORDER BY createdAtMs ASC")
    fun observeAll(): Flow<List<DestinationEntity>>

    @Query("SELECT * FROM destinations ORDER BY createdAtMs ASC")
    suspend fun getAll(): List<DestinationEntity>

    @Query("SELECT * FROM destinations WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DestinationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DestinationEntity)

    @Query("UPDATE destinations SET lastBackupEpochMs = :timestampMs, lastFreeBytes = :freeBytes, lastTotalBytes = :totalBytes WHERE id = :id")
    suspend fun updateStats(id: String, timestampMs: Long, freeBytes: Long?, totalBytes: Long?)

    @Query("DELETE FROM destinations WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface BackupRunDao {
    @Query("SELECT * FROM backup_runs ORDER BY startedAtMs DESC")
    fun observeAll(): Flow<List<BackupRunEntity>>

    @Query("SELECT * FROM backup_runs WHERE direction = 'BACKUP' AND status IN ('VERIFIED', 'PARTIAL') ORDER BY startedAtMs DESC LIMIT 1")
    fun observeLatestBackup(): Flow<BackupRunEntity?>

    @Query("SELECT * FROM backup_runs WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): BackupRunEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(run: BackupRunEntity)

    @Query("SELECT * FROM backup_issues WHERE runId = :runId")
    suspend fun getIssuesForRun(runId: String): List<BackupIssueEntity>

    @Query("SELECT * FROM backup_issues")
    fun observeAllIssues(): Flow<List<BackupIssueEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertIssues(issues: List<BackupIssueEntity>)

    @Query("DELETE FROM backup_runs WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface IndexedFileDao {
    @Query("SELECT * FROM indexed_files WHERE destinationId = :destinationId")
    suspend fun getAllForDestination(destinationId: String): List<IndexedFileEntity>

    @Query("SELECT * FROM indexed_files")
    suspend fun getAll(): List<IndexedFileEntity>

    @Query("SELECT * FROM indexed_files WHERE destinationId = :destinationId AND relativePath = :relativePath LIMIT 1")
    suspend fun find(destinationId: String, relativePath: String): IndexedFileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<IndexedFileEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: IndexedFileEntity)

    @Query("DELETE FROM indexed_files WHERE destinationId = :destinationId AND lastSnapshotId = :snapshotId")
    suspend fun clearForSnapshot(destinationId: String, snapshotId: String)

    @Query("DELETE FROM indexed_files WHERE destinationId = :destinationId")
    suspend fun clearForDestination(destinationId: String)
}

@Dao
interface RestoredFileDao {
    @Query("SELECT * FROM restored_files ORDER BY restoredAtMs DESC")
    fun observeAll(): Flow<List<RestoredFileEntity>>

    @Query("SELECT * FROM restored_files")
    suspend fun getAll(): List<RestoredFileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<RestoredFileEntity>)

    @Query("DELETE FROM restored_files WHERE absolutePath IN (:paths)")
    suspend fun deleteByPaths(paths: List<String>)

    @Query("DELETE FROM restored_files")
    suspend fun deleteAll()
}

