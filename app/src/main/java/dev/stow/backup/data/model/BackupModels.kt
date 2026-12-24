package dev.stow.backup.data.model

import androidx.annotation.StringRes
import dev.stow.backup.R
import dev.stow.backup.util.tr
import kotlinx.serialization.Serializable

enum class BackupCategory(
    val id: String,
    @StringRes private val titleRes: Int,
    @StringRes private val subtitleRes: Int,
    val folderName: String,
    val requiresAllFiles: Boolean = false
) {
    PHOTOS_VIDEOS(
        id = "photos_videos",
        titleRes = R.string.cat_photos,
        subtitleRes = R.string.cat_photos_sub,
        folderName = "PhotosVideos",
        requiresAllFiles = true
    ),
    DOCUMENTS(
        id = "documents",
        titleRes = R.string.cat_documents,
        subtitleRes = R.string.cat_documents_sub,
        folderName = "Documents",
        requiresAllFiles = true
    ),
    AUDIO(
        id = "audio",
        titleRes = R.string.cat_audio,
        subtitleRes = R.string.cat_audio_sub,
        folderName = "Audio",
        requiresAllFiles = true
    ),
    CONTACTS(
        id = "contacts",
        titleRes = R.string.cat_contacts,
        subtitleRes = R.string.cat_contacts_sub,
        folderName = "Contacts"
    ),
    SMS(
        id = "sms",
        titleRes = R.string.cat_sms,
        subtitleRes = R.string.cat_sms_sub,
        folderName = "Messages"
    ),
    CALL_LOGS(
        id = "call_logs",
        titleRes = R.string.cat_calls,
        subtitleRes = R.string.cat_calls_sub,
        folderName = "CallLogs"
    ),
    CALENDAR(
        id = "calendar",
        titleRes = R.string.cat_calendar,
        subtitleRes = R.string.cat_calendar_sub,
        folderName = "Calendar"
    ),
    APPS(
        id = "apps",
        titleRes = R.string.cat_apps,
        subtitleRes = R.string.cat_apps_sub,
        folderName = "Apps"
    ),
    CUSTOM_FOLDERS(
        id = "custom_folders",
        titleRes = R.string.cat_custom,
        subtitleRes = R.string.cat_custom_sub,
        folderName = "CustomFolders",
        requiresAllFiles = true
    );

    val title: String get() = tr(titleRes)
    val subtitle: String get() = tr(subtitleRes)

    companion object {
        fun fromId(id: String): BackupCategory? = entries.firstOrNull { it.id == id }
    }
}

enum class DestinationType(@StringRes private val labelRes: Int) {
    USB_OTG(R.string.dest_usb),
    MICRO_SD(R.string.dest_sd),
    COMPUTER_WIFI(R.string.dest_wifi),
    COMPUTER_SMB(R.string.dest_smb),
    COMPUTER_SFTP(R.string.dest_sftp);

    val label: String get() = tr(labelRes)
}

enum class ArchivePackaging(@StringRes private val labelRes: Int) {
    COMPRESSED_ARCHIVE(R.string.pack_zip),
    FOLDER_MIRROR(R.string.pack_mirror);

    val label: String get() = tr(labelRes)
}

enum class CompressionMode(@StringRes private val labelRes: Int, @StringRes private val descriptionRes: Int) {
    SMART_AUTO(R.string.comp_smart, R.string.comp_smart_detail),
    FORCE_ALL(R.string.comp_all, R.string.comp_all_detail);

    val label: String get() = tr(labelRes)
    val description: String get() = tr(descriptionRes)

    /** For manifests and the desktop app, which stay in English. */
    val englishLabel: String get() = if (this == SMART_AUTO) "Smart compression" else "Compress all files"
}

enum class StorageFormat { MIRROR, ENCRYPTED_VAULT }

enum class BackupMode(@StringRes private val labelRes: Int) {
    INCREMENTAL(R.string.mode_incremental),
    FULL_SNAPSHOT(R.string.mode_full);

    val label: String get() = tr(labelRes)


    companion object {
        /** Recorded for one-time backups of hand-picked items, which must not count as a full backup. */
        const val SELECTIVE = "SELECTIVE"
    }
}

enum class RestoreConflictStrategy(@StringRes private val labelRes: Int, @StringRes private val descriptionRes: Int) {
    SKIP_EXISTING(R.string.conflict_skip, R.string.conflict_skip_detail),
    OVERWRITE(R.string.conflict_overwrite, R.string.conflict_overwrite_detail),
    KEEP_BOTH(R.string.conflict_both, R.string.conflict_both_detail);

    val label: String get() = tr(labelRes)
    val description: String get() = tr(descriptionRes)
}

enum class BackupPhase(@StringRes private val labelRes: Int) {
    IDLE(R.string.phase_ready),
    SCANNING(R.string.phase_scanning),
    EXPORTING_DATA(R.string.phase_exporting),
    TRANSFERRING(R.string.phase_transferring),
    VERIFYING(R.string.phase_verifying),
    PAUSED(R.string.phase_paused),
    COMPLETED(R.string.status_verified),
    FAILED(R.string.status_failed),
    CANCELLED(R.string.status_cancelled);

    val label: String get() = tr(labelRes)
}

enum class RunStatus(@StringRes private val labelRes: Int) {
    VERIFIED(R.string.status_verified),
    PARTIAL(R.string.status_partial),
    FAILED(R.string.status_failed),
    CANCELLED(R.string.status_cancelled);

    val label: String get() = tr(labelRes)
}

enum class RunDirection(@StringRes private val labelRes: Int) {
    BACKUP(R.string.direction_backup),
    RESTORE(R.string.direction_restore),
    VERIFY(R.string.direction_verify);

    val label: String get() = tr(labelRes)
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

