package dev.stow.backup.engine

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.CalendarContract
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Telephony
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import dev.stow.backup.R
import dev.stow.backup.data.db.IndexedFileEntity
import dev.stow.backup.data.model.BackupCategory
import dev.stow.backup.data.model.CategoryScanSummary
import dev.stow.backup.data.model.DestinationType
import dev.stow.backup.data.model.PermissionOverview
import dev.stow.backup.data.model.StorageVolumeInfo
import dev.stow.backup.util.tr
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ScannedFileItem(
    val category: BackupCategory,
    val file: File,
    val relativePath: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    /** Identifies the item in a [BackupSelection]; apps use their package name, which never changes. */
    val selectionKey: String = relativePath,
    /** Where the bytes come from when they aren't an ordinary file, such as MMS attachments. */
    val source: (() -> InputStream)? = null
) {
    fun open(): InputStream = source?.invoke() ?: FileInputStream(file)
}

class DeviceScanner(private val context: Context) {

    fun checkPermissions(): PermissionOverview {
        val hasAllFiles = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            hasPerm(Manifest.permission.READ_EXTERNAL_STORAGE) &&
                hasPerm(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        val hasMedia = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPerm(Manifest.permission.READ_MEDIA_IMAGES) ||
                hasPerm(Manifest.permission.READ_MEDIA_VIDEO) ||
                hasAllFiles
        } else {
            hasPerm(Manifest.permission.READ_EXTERNAL_STORAGE) || hasAllFiles
        }
        val hasNotifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPerm(Manifest.permission.POST_NOTIFICATIONS)
        } else true

        return PermissionOverview(
            hasAllFilesAccess = hasAllFiles,
            hasMediaPermissions = hasMedia,
            hasContacts = hasPerm(Manifest.permission.READ_CONTACTS),
            hasSms = hasPerm(Manifest.permission.READ_SMS),
            hasCallLogs = hasPerm(Manifest.permission.READ_CALL_LOG),
            hasCalendar = hasPerm(Manifest.permission.READ_CALENDAR),
            hasNotifications = hasNotifications
        )
    }

    private fun hasPerm(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    suspend fun detectStorageVolumes(): List<StorageVolumeInfo> = withContext(Dispatchers.IO) {
        val result = mutableListOf<StorageVolumeInfo>()
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        val volumes = sm?.storageVolumes.orEmpty()

        for (vol in volumes) {
            val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) vol.directory else null
            val path = dir?.absolutePath ?: if (vol.isPrimary) Environment.getExternalStorageDirectory().absolutePath else null
            val mounted = vol.state == Environment.MEDIA_MOUNTED
            val (free, total) = if (mounted && path != null) readStatFs(path) else (0L to 0L)
            val desc = vol.getDescription(context).orEmpty().ifBlank {
                if (vol.isPrimary) tr(R.string.vol_internal) else tr(R.string.vol_removable)
            }
            val type = when {
                vol.isPrimary -> DestinationType.MICRO_SD
                desc.contains("usb", ignoreCase = true) ||
                    desc.contains("otg", ignoreCase = true) ||
                    desc.contains("sandisk", ignoreCase = true) ||
                    desc.contains("samsung", ignoreCase = true) ||
                    desc.contains("ssd", ignoreCase = true) ||
                    desc.contains("flash", ignoreCase = true) -> DestinationType.USB_OTG
                else -> DestinationType.MICRO_SD
            }
            result += StorageVolumeInfo(
                id = vol.uuid ?: if (vol.isPrimary) "primary" else desc,
                label = desc,
                type = type,
                mountPath = path,
                freeBytes = free,
                totalBytes = total,
                isMounted = mounted,
                isPrimaryInternal = vol.isPrimary
            )
        }
        result
    }

    fun getSafTreeStats(treeUri: Uri): Pair<Long, Long>? {
        return runCatching {
            val doc = DocumentFile.fromTreeUri(context, treeUri)
            if (doc == null || !doc.exists()) return null
            val pfd = context.contentResolver.openFileDescriptor(doc.uri, "r")
            pfd?.use {
                val stat = android.system.Os.fstatvfs(it.fileDescriptor)
                val free = stat.f_bavail * stat.f_frsize
                val total = stat.f_blocks * stat.f_frsize
                if (total > 0L) return free to total
            }
            null
        }.getOrNull()
    }

    fun isSafTreeAccessible(treeUri: Uri): Boolean {
        return runCatching {
            val persisted = context.contentResolver.persistedUriPermissions
                .any { it.uri == treeUri && it.isReadPermission && it.isWritePermission }
            if (!persisted) return false
            val doc = DocumentFile.fromTreeUri(context, treeUri)
            doc != null && doc.exists() && doc.canWrite()
        }.getOrDefault(false)
    }

    suspend fun scanAllCategories(
        enabledCategoryIds: Set<String>,
        customFolders: Set<String>,
        indexedFiles: List<IndexedFileEntity>,
        selection: BackupSelection = BackupSelection()
    ): List<CategoryScanSummary> = withContext(Dispatchers.IO) {
        val perms = checkPermissions()
        val indexMap = indexedFiles.associateBy { it.relativePath }

        BackupCategory.entries.map { category ->
            val enabled = category.id in enabledCategoryIds
            when (category) {
                BackupCategory.PHOTOS_VIDEOS -> {
                    val files = collectCategoryFiles(category, customFolders, perms)
                    buildFileSummary(category, files, indexMap, perms.hasAllFilesAccess || perms.hasMediaPermissions, enabled, selection)
                }
                BackupCategory.DOCUMENTS -> {
                    val files = collectCategoryFiles(category, customFolders, perms)
                    buildFileSummary(category, files, indexMap, perms.hasAllFilesAccess, enabled, selection)
                }
                BackupCategory.AUDIO -> {
                    val files = collectCategoryFiles(category, customFolders, perms)
                    buildFileSummary(category, files, indexMap, perms.hasAllFilesAccess || perms.hasMediaPermissions, enabled, selection)
                }
                BackupCategory.CUSTOM_FOLDERS -> {
                    val files = collectCategoryFiles(category, customFolders, perms)
                    buildFileSummary(category, files, indexMap, perms.hasAllFilesAccess, enabled, selection)
                }
                BackupCategory.CONTACTS -> {
                    val count = if (perms.hasContacts) queryCount(ContactsContract.Contacts.CONTENT_URI) else 0
                    val estBytes = count * 1024L
                    val hasPrior = indexMap.keys.any { it.startsWith("${category.folderName}/") }
                    CategoryScanSummary(
                        category = category,
                        itemCount = count,
                        totalBytes = estBytes,
                        deltaItemCount = if (!hasPrior) count else (count.coerceAtMost(5)),
                        deltaBytes = if (!hasPrior) estBytes else if (count > 0) estBytes else 0L,
                        permissionGranted = perms.hasContacts,
                        enabled = enabled
                    )
                }
                BackupCategory.SMS -> {
                    val smsCount = if (perms.hasSms) queryCount(Telephony.Sms.CONTENT_URI) else 0
                    val count = smsCount + if (perms.hasSms) queryCount(Telephony.Mms.CONTENT_URI) else 0
                    val estBytes = smsCount * 512L + if (perms.hasSms) mmsBytes() else 0L
                    val hasPrior = indexMap.keys.any { it.startsWith("${category.folderName}/") }
                    CategoryScanSummary(
                        category = category,
                        itemCount = count,
                        totalBytes = estBytes,
                        deltaItemCount = if (!hasPrior) count else 0,
                        deltaBytes = if (!hasPrior) estBytes else 0L,
                        permissionGranted = perms.hasSms,
                        enabled = enabled
                    )
                }
                BackupCategory.CALL_LOGS -> {
                    val count = if (perms.hasCallLogs) queryCount(CallLog.Calls.CONTENT_URI) else 0
                    val estBytes = count * 256L
                    val hasPrior = indexMap.keys.any { it.startsWith("${category.folderName}/") }
                    CategoryScanSummary(
                        category = category,
                        itemCount = count,
                        totalBytes = estBytes,
                        deltaItemCount = if (!hasPrior) count else 0,
                        deltaBytes = if (!hasPrior) estBytes else 0L,
                        permissionGranted = perms.hasCallLogs,
                        enabled = enabled
                    )
                }
                BackupCategory.CALENDAR -> {
                    val count = if (perms.hasCalendar) queryCount(CalendarContract.Events.CONTENT_URI) else 0
                    val estBytes = count * 768L
                    val hasPrior = indexMap.keys.any { it.startsWith("${category.folderName}/") }
                    CategoryScanSummary(
                        category = category,
                        itemCount = count,
                        totalBytes = estBytes,
                        deltaItemCount = if (!hasPrior) count else 0,
                        deltaBytes = if (!hasPrior) estBytes else 0L,
                        permissionGranted = perms.hasCalendar,
                        enabled = enabled
                    )
                }
                BackupCategory.APPS -> {
                    val apks = collectUserApkFiles()
                    buildFileSummary(category, apks, indexMap, true, enabled, selection)
                }
            }
        }
    }

    fun collectCategoryFiles(
        category: BackupCategory,
        customFolders: Set<String> = emptySet(),
        perms: PermissionOverview = checkPermissions()
    ): List<ScannedFileItem> {
        val root = Environment.getExternalStorageDirectory()
        val items = mutableListOf<ScannedFileItem>()

        when (category) {
            BackupCategory.PHOTOS_VIDEOS -> {
                if (perms.hasAllFilesAccess) {
                    val dirs = listOf("DCIM", "Pictures", "Movies")
                    for (name in dirs) {
                        walkDirectory(File(root, name), category, name, items)
                    }
                } else if (perms.hasMediaPermissions) {
                    collectFromMediaStore(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, category, items)
                    collectFromMediaStore(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, category, items)
                }
            }
            BackupCategory.DOCUMENTS -> {
                if (perms.hasAllFilesAccess) {
                    val dirs = listOf("Documents", "Download", "Downloads")
                    for (name in dirs) {
                        walkDirectory(File(root, name), category, name, items)
                    }
                }
            }
            BackupCategory.AUDIO -> {
                if (perms.hasAllFilesAccess) {
                    val dirs = listOf("Music", "Recordings", "Podcasts", "Audiobooks", "Ringtones", "Notifications")
                    for (name in dirs) {
                        walkDirectory(File(root, name), category, name, items)
                    }
                } else if (perms.hasMediaPermissions) {
                    collectFromMediaStore(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, category, items)
                }
            }
            BackupCategory.CUSTOM_FOLDERS -> {
                if (perms.hasAllFilesAccess) {
                    for (folderPath in customFolders) {
                        val dir = File(folderPath)
                        if (dir.exists() && dir.isDirectory) {
                            walkDirectory(dir, category, dir.name, items)
                        }
                    }
                }
            }
            BackupCategory.APPS -> return collectUserApkFiles()
            else -> Unit
        }
        return items.distinctBy { it.relativePath }
    }

    fun collectUserApkFiles(): List<ScannedFileItem> {
        val pm = context.packageManager
        val apps = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }
        }.getOrDefault(emptyList())

        val result = mutableListOf<ScannedFileItem>()
        for (app in apps) {
            val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isUpdatedSystem = (app.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            if (isSystem && !isUpdatedSystem) continue
            val basePath = app.publicSourceDir ?: app.sourceDir ?: continue
            val baseFile = File(basePath)
            if (!baseFile.exists() || !baseFile.canRead()) continue
            val label = runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault(app.packageName)
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")

            val splitFiles = (app.splitPublicSourceDirs ?: app.splitSourceDirs)
                ?.map { File(it) }
                ?.filter { it.exists() && it.canRead() }
                .orEmpty()

            val selectionKey = "${BackupCategory.APPS.folderName}/${app.packageName}"
            if (splitFiles.isEmpty()) {
                val rel = "${BackupCategory.APPS.folderName}/${label}_${app.packageName}.apk"
                result += ScannedFileItem(
                    category = BackupCategory.APPS,
                    file = baseFile,
                    relativePath = rel,
                    sizeBytes = baseFile.length(),
                    lastModifiedMs = baseFile.lastModified(),
                    selectionKey = selectionKey
                )
            } else {
                // Modern Play Store App Bundle: preserve base.apk + every split_config.*.apk together
                val bundleFolder = "${BackupCategory.APPS.folderName}/${label}_${app.packageName}.apks"
                result += ScannedFileItem(
                    category = BackupCategory.APPS,
                    file = baseFile,
                    relativePath = "$bundleFolder/base.apk",
                    sizeBytes = baseFile.length(),
                    lastModifiedMs = baseFile.lastModified(),
                    selectionKey = selectionKey
                )
                for (split in splitFiles) {
                    result += ScannedFileItem(
                        category = BackupCategory.APPS,
                        file = split,
                        relativePath = "$bundleFolder/${split.name}",
                        sizeBytes = split.length(),
                        lastModifiedMs = split.lastModified(),
                        selectionKey = selectionKey
                    )
                }
            }
        }
        return result
    }

    fun listTopLevelInternalFolders(): List<File> {
        val root = Environment.getExternalStorageDirectory()
        val excluded = setOf("Android", "DCIM", "Pictures", "Movies", "Documents", "Download", "Downloads", "Music", "Recordings", "Podcasts", "Audiobooks", "Ringtones", "Notifications")
        return root.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") && it.name !in excluded }
            ?.sortedBy { it.name.lowercase() }
            .orEmpty()
    }

    private fun walkDirectory(
        dir: File,
        category: BackupCategory,
        prefix: String,
        out: MutableList<ScannedFileItem>
    ) {
        if (!dir.exists() || !dir.isDirectory || !dir.canRead()) return
        val stack = ArrayDeque<Pair<File, String>>()
        stack.add(dir to prefix)
        while (stack.isNotEmpty()) {
            val (current, relPrefix) = stack.removeFirst()
            val children = current.listFiles() ?: continue
            for (child in children) {
                if (child.name.startsWith(".trashed") || child.name == ".thumbnails") continue
                if (child.isDirectory) {
                    stack.add(child to "$relPrefix/${child.name}")
                } else if (child.isFile && child.canRead()) {
                    out += ScannedFileItem(
                        category = category,
                        file = child,
                        relativePath = "${category.folderName}/$relPrefix/${child.name}",
                        sizeBytes = child.length(),
                        lastModifiedMs = child.lastModified()
                    )
                }
            }
        }
    }

    private fun collectFromMediaStore(uri: Uri, category: BackupCategory, out: MutableList<ScannedFileItem>) {
        val projection = arrayOf(
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED
        )
        runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                while (cursor.moveToNext()) {
                    val path = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    if (path.isNullOrBlank() || name.isNullOrBlank()) continue
                    val file = File(path)
                    if (!file.exists() || !file.canRead()) continue
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx).coerceAtLeast(file.length()) else file.length()
                    val mod = if (modIdx >= 0) cursor.getLong(modIdx) * 1000L else file.lastModified()
                    out += ScannedFileItem(
                        category = category,
                        file = file,
                        relativePath = "${category.folderName}/${file.parentFile?.name ?: "Media"}/$name",
                        sizeBytes = size,
                        lastModifiedMs = mod
                    )
                }
            }
        }
    }

    private fun buildFileSummary(
        category: BackupCategory,
        allFiles: List<ScannedFileItem>,
        indexMap: Map<String, IndexedFileEntity>,
        permissionGranted: Boolean,
        enabled: Boolean,
        selection: BackupSelection
    ): CategoryScanSummary {
        val (files, leftOut) = allFiles.partition { selection.includes(it) }
        var totalBytes = 0L
        var deltaCount = 0
        var deltaBytes = 0L
        for (item in files) {
            totalBytes += item.sizeBytes
            val existing = indexMap[item.relativePath]
            if (existing == null || existing.sizeBytes != item.sizeBytes || existing.lastModifiedMs != item.lastModifiedMs) {
                deltaCount++
                deltaBytes += item.sizeBytes
            }
        }
        return CategoryScanSummary(
            category = category,
            itemCount = files.size,
            totalBytes = totalBytes,
            deltaItemCount = deltaCount,
            deltaBytes = deltaBytes,
            permissionGranted = permissionGranted,
            enabled = enabled,
            leftOutCount = leftOut.size
        )
    }

    private fun queryCount(uri: Uri): Int {
        return runCatching {
            context.contentResolver.query(uri, arrayOf("_id"), null, null, null)?.use { it.count } ?: 0
        }.getOrDefault(0)
    }

    private fun mmsBytes(): Long = runCatching {
        context.contentResolver.query(Telephony.Mms.CONTENT_URI, arrayOf(Telephony.Mms.MESSAGE_SIZE), null, null, null)?.use { c ->
            var sum = 0L
            while (c.moveToNext()) sum += c.getLong(0)
            sum
        } ?: 0L
    }.getOrDefault(0L)

    private fun readStatFs(path: String): Pair<Long, Long> {
        return runCatching {
            val stat = StatFs(path)
            stat.availableBytes to stat.totalBytes
        }.getOrDefault(0L to 0L)
    }
}

