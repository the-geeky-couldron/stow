package dev.stow.backup.data.prefs

import android.content.Context
import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.stow.backup.R
import dev.stow.backup.data.model.ArchivePackaging
import dev.stow.backup.data.model.BackupCategory
import dev.stow.backup.data.model.BackupMode
import dev.stow.backup.data.model.CompressionMode
import dev.stow.backup.data.model.StorageFormat
import dev.stow.backup.engine.BackupSelection
import dev.stow.backup.util.tr
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.stowDataStore: DataStore<Preferences> by preferencesDataStore(name = "stow_settings")

enum class ThemePreference(@StringRes private val labelRes: Int) {
    SYSTEM(R.string.theme_system),
    LIGHT(R.string.theme_light),
    DARK(R.string.theme_dark);

    val label: String get() = tr(labelRes)
}

enum class ScheduleCadence(@StringRes private val labelRes: Int, val intervalHours: Long) {
    OFF(R.string.cadence_off, 0L),
    DAILY(R.string.cadence_daily, 24L),
    WEEKLY(R.string.cadence_weekly, 168L),
    MONTHLY(R.string.cadence_monthly, 720L);

    val label: String get() = tr(labelRes)
}

data class StowSettings(
    val selectedDestinationId: String? = null,
    val archivePackaging: ArchivePackaging = ArchivePackaging.COMPRESSED_ARCHIVE,
    val compressionMode: CompressionMode = CompressionMode.SMART_AUTO,
    val encryptBackups: Boolean = false,
    val backupMode: BackupMode = BackupMode.INCREMENTAL,
    val verifySha256AfterCopy: Boolean = true,
    val enabledCategories: Set<String> = BackupCategory.entries.map { it.id }.toSet(),
    val customFolderPaths: Set<String> = emptySet(),
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val useDynamicColor: Boolean = false,
    val scheduleCadence: ScheduleCadence = ScheduleCadence.OFF,
    val wifiOnlyForNetwork: Boolean = true,
    val wifiPortalPort: Int = 8765,
    val excludedItems: Set<String> = emptySet(),
    val maxFileBytes: Long? = null,
    val autoUpdateCheck: Boolean = true,
    val lastUpdateCheckMs: Long = 0L,
    val skippedUpdate: String? = null
) {
    val selection: BackupSelection
        get() = BackupSelection(excluded = excludedItems, maxFileBytes = maxFileBytes)

    val storageFormat: StorageFormat
        get() = if (encryptBackups) StorageFormat.ENCRYPTED_VAULT else StorageFormat.MIRROR

    val shortFormatChipLabel: String
        get() = when {
            archivePackaging == ArchivePackaging.COMPRESSED_ARCHIVE && encryptBackups -> tr(R.string.chip_zip_locked)
            archivePackaging == ArchivePackaging.COMPRESSED_ARCHIVE -> "Zip"
            encryptBackups -> tr(R.string.chip_mirror_locked)
            else -> tr(R.string.pack_mirror_short)
        }
}

class StowPreferences(private val context: Context) {

    private object Keys {
        val SELECTED_DESTINATION_ID = stringPreferencesKey("selected_destination_id")
        val ARCHIVE_PACKAGING = stringPreferencesKey("archive_packaging")
        val COMPRESSION_MODE = stringPreferencesKey("compression_mode")
        val ENCRYPT_BACKUPS = booleanPreferencesKey("encrypt_backups")
        val LEGACY_STORAGE_FORMAT = stringPreferencesKey("storage_format")
        val BACKUP_MODE = stringPreferencesKey("backup_mode")
        val VERIFY_SHA256 = booleanPreferencesKey("verify_sha256")
        val ENABLED_CATEGORIES = stringSetPreferencesKey("enabled_categories")
        val CUSTOM_FOLDERS = stringSetPreferencesKey("custom_folders")
        val THEME_PREF = stringPreferencesKey("theme_pref")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val SCHEDULE_CADENCE = stringPreferencesKey("schedule_cadence")
        val WIFI_ONLY_NETWORK = booleanPreferencesKey("wifi_only_network")
        val WIFI_PORTAL_PORT = intPreferencesKey("wifi_portal_port")
        val EXCLUDED_ITEMS = stringSetPreferencesKey("excluded_items")
        val AUTO_UPDATE_CHECK = booleanPreferencesKey("auto_update_check")
        val LAST_UPDATE_CHECK = longPreferencesKey("last_update_check")
        val SKIPPED_UPDATE = stringPreferencesKey("skipped_update")
        val MAX_FILE_BYTES = longPreferencesKey("max_file_bytes")
    }

    val settingsFlow: Flow<StowSettings> = context.stowDataStore.data.map { prefs ->
        val defaultCats = BackupCategory.entries.map { it.id }.toSet()
        val legacyEncrypted = prefs[Keys.LEGACY_STORAGE_FORMAT] == StorageFormat.ENCRYPTED_VAULT.name
        StowSettings(
            selectedDestinationId = prefs[Keys.SELECTED_DESTINATION_ID],
            archivePackaging = prefs[Keys.ARCHIVE_PACKAGING]?.let {
                runCatching { ArchivePackaging.valueOf(it) }.getOrNull()
            } ?: ArchivePackaging.COMPRESSED_ARCHIVE,
            compressionMode = prefs[Keys.COMPRESSION_MODE]?.let {
                runCatching { CompressionMode.valueOf(it) }.getOrNull()
            } ?: CompressionMode.SMART_AUTO,
            encryptBackups = prefs[Keys.ENCRYPT_BACKUPS] ?: legacyEncrypted,
            backupMode = prefs[Keys.BACKUP_MODE]?.let {
                runCatching { BackupMode.valueOf(it) }.getOrNull()
            } ?: BackupMode.INCREMENTAL,
            verifySha256AfterCopy = prefs[Keys.VERIFY_SHA256] ?: true,
            enabledCategories = prefs[Keys.ENABLED_CATEGORIES] ?: defaultCats,
            customFolderPaths = prefs[Keys.CUSTOM_FOLDERS] ?: emptySet(),
            themePreference = prefs[Keys.THEME_PREF]?.let {
                runCatching { ThemePreference.valueOf(it) }.getOrNull()
            } ?: ThemePreference.SYSTEM,
            useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: false,
            scheduleCadence = prefs[Keys.SCHEDULE_CADENCE]?.let {
                runCatching { ScheduleCadence.valueOf(it) }.getOrNull()
            } ?: ScheduleCadence.OFF,
            wifiOnlyForNetwork = prefs[Keys.WIFI_ONLY_NETWORK] ?: true,
            wifiPortalPort = prefs[Keys.WIFI_PORTAL_PORT] ?: 8765,
            excludedItems = prefs[Keys.EXCLUDED_ITEMS] ?: emptySet(),
            maxFileBytes = prefs[Keys.MAX_FILE_BYTES],
            autoUpdateCheck = prefs[Keys.AUTO_UPDATE_CHECK] ?: true,
            lastUpdateCheckMs = prefs[Keys.LAST_UPDATE_CHECK] ?: 0L,
            skippedUpdate = prefs[Keys.SKIPPED_UPDATE]
        )
    }

    suspend fun setSelectedDestinationId(id: String?) {
        context.stowDataStore.edit { prefs ->
            if (id == null) prefs.remove(Keys.SELECTED_DESTINATION_ID)
            else prefs[Keys.SELECTED_DESTINATION_ID] = id
        }
    }

    suspend fun setArchivePackaging(packaging: ArchivePackaging) {
        context.stowDataStore.edit { it[Keys.ARCHIVE_PACKAGING] = packaging.name }
    }

    suspend fun setCompressionMode(mode: CompressionMode) {
        context.stowDataStore.edit { it[Keys.COMPRESSION_MODE] = mode.name }
    }

    suspend fun setEncryptBackups(encrypted: Boolean) {
        context.stowDataStore.edit {
            it[Keys.ENCRYPT_BACKUPS] = encrypted
            it[Keys.LEGACY_STORAGE_FORMAT] = if (encrypted) StorageFormat.ENCRYPTED_VAULT.name else StorageFormat.MIRROR.name
        }
    }

    suspend fun setBackupMode(mode: BackupMode) {
        context.stowDataStore.edit { it[Keys.BACKUP_MODE] = mode.name }
    }

    suspend fun setVerifySha256(enabled: Boolean) {
        context.stowDataStore.edit { it[Keys.VERIFY_SHA256] = enabled }
    }

    suspend fun setCategoryEnabled(category: BackupCategory, enabled: Boolean) {
        context.stowDataStore.edit { prefs ->
            val current = (prefs[Keys.ENABLED_CATEGORIES] ?: BackupCategory.entries.map { it.id }.toSet()).toMutableSet()
            if (enabled) current.add(category.id) else current.remove(category.id)
            prefs[Keys.ENABLED_CATEGORIES] = current
        }
    }

    suspend fun setDefaultSelection(enabledCategories: Set<BackupCategory>, excludedItems: Set<String>) {
        context.stowDataStore.edit {
            it[Keys.ENABLED_CATEGORIES] = enabledCategories.map { c -> c.id }.toSet()
            it[Keys.EXCLUDED_ITEMS] = excludedItems
        }
    }

    suspend fun setAutoUpdateCheck(enabled: Boolean) {
        context.stowDataStore.edit { it[Keys.AUTO_UPDATE_CHECK] = enabled }
    }

    suspend fun setLastUpdateCheck(timeMs: Long) {
        context.stowDataStore.edit { it[Keys.LAST_UPDATE_CHECK] = timeMs }
    }

    suspend fun setSkippedUpdate(version: String) {
        context.stowDataStore.edit { it[Keys.SKIPPED_UPDATE] = version }
    }

    suspend fun setMaxFileBytes(limit: Long?) {
        context.stowDataStore.edit {
            if (limit == null) it.remove(Keys.MAX_FILE_BYTES) else it[Keys.MAX_FILE_BYTES] = limit
        }
    }

    suspend fun addCustomFolder(path: String) {
        context.stowDataStore.edit { prefs ->
            val current = (prefs[Keys.CUSTOM_FOLDERS] ?: emptySet()).toMutableSet()
            current.add(path)
            prefs[Keys.CUSTOM_FOLDERS] = current
        }
    }

    suspend fun removeCustomFolder(path: String) {
        context.stowDataStore.edit { prefs ->
            val current = (prefs[Keys.CUSTOM_FOLDERS] ?: emptySet()).toMutableSet()
            current.remove(path)
            prefs[Keys.CUSTOM_FOLDERS] = current
        }
    }

    suspend fun setThemePreference(pref: ThemePreference) {
        context.stowDataStore.edit { it[Keys.THEME_PREF] = pref.name }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        context.stowDataStore.edit { it[Keys.USE_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setScheduleCadence(cadence: ScheduleCadence) {
        context.stowDataStore.edit { it[Keys.SCHEDULE_CADENCE] = cadence.name }
    }

    suspend fun setWifiOnlyForNetwork(enabled: Boolean) {
        context.stowDataStore.edit { it[Keys.WIFI_ONLY_NETWORK] = enabled }
    }
}

