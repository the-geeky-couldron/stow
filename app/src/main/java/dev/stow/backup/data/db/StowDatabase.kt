package dev.stow.backup.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        DestinationEntity::class,
        BackupRunEntity::class,
        IndexedFileEntity::class,
        BackupIssueEntity::class,
        RestoredFileEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class StowDatabase : RoomDatabase() {
    abstract fun destinationDao(): DestinationDao
    abstract fun backupRunDao(): BackupRunDao
    abstract fun indexedFileDao(): IndexedFileDao
    abstract fun restoredFileDao(): RestoredFileDao

    companion object {
        @Volatile
        private var instance: StowDatabase? = null

        fun getInstance(context: Context): StowDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    StowDatabase::class.java,
                    "stow_backup_ledger.db"
                ).fallbackToDestructiveMigration().build().also { instance = it }
            }
        }
    }
}

