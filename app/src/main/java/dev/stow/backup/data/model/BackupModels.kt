package dev.stow.backup.data.model

import kotlinx.serialization.Serializable

enum class BackupCategory(
    val id: String,
    val title: String,
    val subtitle: String,
    val folderName: String,
    val requiresAllFiles: Boolean = false,
    val runtimePermissionLabel: String? = null
) {
    PHOTOS_VIDEOS(
        id = "photos_videos",
        title = "Photos & Videos",
        subtitle = "DCIM, Pictures, Movies, Screenshots",
        folderName = "PhotosVideos",
        requiresAllFiles = true
    ),
    DOCUMENTS(
        id = "documents",
        title = "Documents & Downloads",
        subtitle = "Documents, Downloads, PDFs, Archives",
        folderName = "Documents",
        requiresAllFiles = true
    ),
    AUDIO(
        id = "audio",
        title = "Audio & Recordings",
        subtitle = "Music, Voice recordings, Podcasts",
        folderName = "Audio",
        requiresAllFiles = true
    ),
    CONTACTS(
        id = "contacts",
        title = "Contacts",
        subtitle = "Standard vCard (.vcf) export",
        folderName = "Contacts",
        runtimePermissionLabel = "Contacts"
    ),
    SMS(
        id = "sms",
        title = "SMS Messages",
        subtitle = "Readable JSON & XML transcript",
        folderName = "Messages",
        runtimePermissionLabel = "SMS"
    ),
    CALL_LOGS(
        id = "call_logs",
        title = "Call Logs",
        subtitle = "Chronological JSON & CSV log",
        folderName = "CallLogs",
        runtimePermissionLabel = "Call Logs"
    ),
    CALENDAR(
        id = "calendar",
        title = "Calendar Events",
        subtitle = "Standard iCalendar (.ics) export",
        folderName = "Calendar",
        runtimePermissionLabel = "Calendar"
    ),
    APPS(
        id = "apps",
        title = "Installed Apps (APKs)",
        subtitle = "User APKs & package inventory",
        folderName = "Apps"
    ),
    CUSTOM_FOLDERS(
        id = "custom_folders",
        title = "Custom Folders",
        subtitle = "Extra internal storage directories",
        folderName = "CustomFolders",
        requiresAllFiles = true
    );

    companion object {
        fun fromId(id: String): BackupCategory? = entries.firstOrNull { it.id == id }
    }
}

enum class DestinationType(val label: String) {
    USB_OTG("USB-C Drive"),
    MICRO_SD("microSD Card"),
    COMPUTER_WIFI("Wi-Fi Portal"),
    COMPUTER_SMB("Computer SMB"),
    COMPUTER_SFTP("Computer SFTP")
}

enum class ArchivePackaging(val label: String, val shortLabel: String) {
    COMPRESSED_ARCHIVE("Compressed Archive (.zip)", "Zip"),
    FOLDER_MIRROR("Browseable Folder Mirror", "Mirror")
}

enum class CompressionMode(val label: String, val description: String) {
    SMART_AUTO("Smart compression", "Compresses docs, contacts, SMS, logs & text; streams already-compressed photos/videos at full speed"),
    FORCE_ALL("Compress all files", "Applies DEFLATE compression to every file regardless of format")
}

enum class StorageFormat(val label: String, val shortLabel: String) {
    MIRROR("Browseable Folder Mirror", "Mirror"),
    ENCRYPTED_VAULT("AES-256 Encrypted Vault", "Encrypted")
}

enum class BackupMode(val label: String) {
    INCREMENTAL("Incremental (new & changed)"),
    FULL_SNAPSHOT("Full Snapshot");

    companion object {
        /** Recorded for one-time backups of hand-picked items, which must not count as a full backup. */
        const val SELECTIVE = "SELECTIVE"
    }
}

enum class RestoreConflictStrategy(val label: String, val description: String) {
    SKIP_EXISTING("Skip existing", "Keep files already on this phone untouched"),
    OVERWRITE("Overwrite", "Replace existing files with the backup copy"),
    KEEP_BOTH("Keep both", "Save restored duplicates with a suffix")
}

enum class BackupPhase(val label: String) {
    IDLE("Ready"),
    SCANNING("Scanning phone"),
    EXPORTING_DATA("Exporting structured data"),
    TRANSFERRING("Transferring files"),
    VERIFYING("Verifying SHA-256"),
    PAUSED("Paused"),
    COMPLETED("Verified"),
    FAILED("Failed"),
    CANCELLED("Cancelled")
}

enum class RunStatus(val label: String) {
    VERIFIED("Verified"),
    PARTIAL("Completed with issues"),
    FAILED("Failed"),
    CANCELLED("Cancelled")
}

enum class RunDirection(val label: String) {
    BACKUP("Backup"),
    RESTORE("Restore"),
    VERIFY("Verify")
}

data class CategoryScanSummary(
    val category: BackupCategory,
    val itemCount: Int,
    val totalBytes: Long,
    val deltaItemCount: Int,
    val deltaBytes: Long,
    val permissionGranted: Boolean,
    val enabled: Boolean,
    val leftOutCount: Int = 0
)

data class StorageVolumeInfo(
    val id: String,
    val label: String,
    val type: DestinationType,
    val mountPath: String?,
    val freeBytes: Long,
    val totalBytes: Long,
    val isMounted: Boolean,
    val isPrimaryInternal: Boolean = false
)

data class BackupDestination(
    val id: String,
    val name: String,
    val type: DestinationType,
    val treeUri: String? = null,
    val host: String? = null,
    val port: Int? = null,
    val shareName: String? = null,
    val remotePath: String = "StowBackups",
    val username: String? = null,
    val password: String? = null,
    val lastBackupEpochMs: Long? = null,
    val freeBytes: Long? = null,
    val totalBytes: Long? = null,
    val isAvailable: Boolean = true
)

data class ActiveTransferState(
    val jobId: String? = null,
    val direction: RunDirection = RunDirection.BACKUP,
    val destinationName: String = "",
    val phase: BackupPhase = BackupPhase.IDLE,
    val currentCategory: BackupCategory? = null,
    val currentItemLabel: String = "",
    val processedFiles: Int = 0,
    val totalFiles: Int = 0,
    val skippedUnchangedFiles: Int = 0,
    val processedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    val verifiedFiles: Int = 0,
    val failedFiles: Int = 0,
    val manifestDigest: String? = null,
    val errorSummary: String? = null,
    val startedAtMs: Long = 0L
) {
    val isActive: Boolean
        get() = phase == BackupPhase.SCANNING ||
            phase == BackupPhase.EXPORTING_DATA ||
            phase == BackupPhase.TRANSFERRING ||
            phase == BackupPhase.VERIFYING ||
            phase == BackupPhase.PAUSED

    val progressFraction: Float
        get() = when {
            totalBytes > 0L -> (processedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            totalFiles > 0 -> (processedFiles.toFloat() / totalFiles.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
}

@Serializable
data class BackupManifest(
    val schemaVersion: Int = 2,
    val snapshotId: String,
    val deviceModel: String,
    val androidVersion: String,
    val createdAtEpochMs: Long,
    val destinationName: String,
    val format: String,
    val mode: String,
    val encrypted: Boolean,
    val totalFiles: Int,
    val totalBytes: Long,
    val archivedBytes: Long = totalBytes,
    val archiveFileName: String? = null,
    val compressionMode: String = CompressionMode.SMART_AUTO.name,
    val copiedFiles: Int,
    val unchangedFiles: Int,
    val failedFiles: Int,
    val verifiedSha256: Boolean,
    val rootDigestSha256: String,
    val categories: List<String>,
    val entries: List<ManifestEntry>,
    val issues: List<ManifestIssue> = emptyList()
)

@Serializable
data class ManifestEntry(
    val categoryId: String,
    val relativePath: String,
    val originalPath: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val sha256: String,
    val encrypted: Boolean,
    val sourceSnapshotId: String? = null
)

@Serializable
data class ManifestIssue(
    val categoryId: String,
    val path: String,
    val reason: String
)

data class SnapshotSummary(
    val snapshotId: String,
    val deviceModel: String,
    val createdAtEpochMs: Long,
    val encrypted: Boolean,
    val totalFiles: Int,
    val totalBytes: Long,
    val archivedBytes: Long = totalBytes,
    val archiveFileName: String? = null,
    val categories: List<BackupCategory>,
    val rootDigestSha256: String,
    val verifiedSha256: Boolean,
    val destinationId: String,
    val destinationName: String,
    val snapshotPath: String,
    val manifest: BackupManifest? = null
)

data class IntegrityAuditResult(
    val snapshotId: String,
    val checkedFiles: Int,
    val verifiedFiles: Int,
    val missingFiles: Int,
    val corruptedFiles: Int,
    val issues: List<ManifestIssue>
)

data class RestoredFilesSummary(
    val fileCount: Int = 0,
    val totalBytes: Long = 0L,
    val apkCount: Int = 0
)

data class DeleteRestoredResult(
    val deletedFiles: Int,
    val failedFiles: Int,
    val freedBytes: Long
)

data class PermissionOverview(
    val hasAllFilesAccess: Boolean,
    val hasMediaPermissions: Boolean,
    val hasContacts: Boolean,
    val hasSms: Boolean,
    val hasCallLogs: Boolean,
    val hasCalendar: Boolean,
    val hasNotifications: Boolean
) {
    val missingCount: Int
        get() = listOf(
            hasAllFilesAccess,
            hasContacts,
            hasSms,
            hasCallLogs,
            hasCalendar,
            hasNotifications
        ).count { !it }
}

data class WiFiPortalState(
    val isRunning: Boolean = false,
    val url: String = "",
    val usbTetherUrl: String? = null,
    val usbAdbCommand: String = "adb forward tcp:8765 tcp:8765",
    val pin: String = "",
    val port: Int = 8765,
    val activeDownloads: Int = 0,
    val activeRestores: Int = 0,
    val totalRequestsServed: Int = 0,
    val lastClientIp: String? = null,
    val lastRestoreSummary: String? = null,
    val errorMessage: String? = null
)
