package dev.stow.backup.engine

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import java.io.File

data class RestoredAppPackage(
    val id: String,
    val displayName: String,
    val packageName: String?,
    val versionName: String?,
    val apkFiles: List<File>,
    val totalBytes: Long,
    val isSplitBundle: Boolean
)

object ApkInstaller {
    const val ACTION_INSTALL_RESULT = "dev.stow.backup.ACTION_APK_INSTALL_RESULT"
    const val EXTRA_APP_LABEL = "extra_app_label"

    private val _installEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val installEvents: SharedFlow<String> = _installEvents.asSharedFlow()

    internal fun emitEvent(message: String) {
        _installEvents.tryEmit(message)
    }

    /**
     * Discovers both standalone `.apk` files and multi-APK split bundles (`*.apks/`) staged in
     * `Download/StowRestoredApks/`.
     */
    fun discoverRestoredApps(storageRoot: File, pm: PackageManager): List<RestoredAppPackage> {
        val dir = File(storageRoot, "Download/StowRestoredApks")
        if (!dir.exists() || !dir.isDirectory) return emptyList()

        val found = mutableListOf<RestoredAppPackage>()
        val children = dir.listFiles().orEmpty()

        for (child in children) {
            if (child.isFile && child.extension.equals("apk", ignoreCase = true)) {
                found += inspectAppPackage(
                    id = child.absolutePath,
                    fallbackName = cleanFallbackName(child.nameWithoutExtension),
                    apkFiles = listOf(child),
                    isSplit = false,
                    pm = pm
                )
            } else if (child.isDirectory) {
                val apks = child.listFiles()
                    ?.filter { it.isFile && it.extension.equals("apk", ignoreCase = true) }
                    ?.sortedWith(compareByDescending<File> { it.name.equals("base.apk", true) }.thenBy { it.name })
                    .orEmpty()
                if (apks.isNotEmpty()) {
                    found += inspectAppPackage(
                        id = child.absolutePath,
                        fallbackName = cleanFallbackName(child.name.removeSuffix(".apks")),
                        apkFiles = apks,
                        isSplit = apks.size > 1,
                        pm = pm
                    )
                }
            }
        }
        return found.sortedBy { it.displayName.lowercase() }
    }

    fun fromSingleApk(apkFile: File, pm: PackageManager): RestoredAppPackage =
        inspectAppPackage(
            id = apkFile.absolutePath,
            fallbackName = cleanFallbackName(apkFile.nameWithoutExtension),
            apkFiles = listOf(apkFile),
            isSplit = false,
            pm = pm
        )

    private fun inspectAppPackage(
        id: String,
        fallbackName: String,
        apkFiles: List<File>,
        isSplit: Boolean,
        pm: PackageManager
    ): RestoredAppPackage {
        val baseApk = apkFiles.first()
        val pkgInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(baseApk.absolutePath, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(baseApk.absolutePath, 0)
            }
        }.getOrNull()

        val label = runCatching {
            pkgInfo?.applicationInfo?.let { info ->
                info.sourceDir = baseApk.absolutePath
                info.publicSourceDir = baseApk.absolutePath
                pm.getApplicationLabel(info)?.toString()?.takeIf { it.isNotBlank() }
            }
        }.getOrNull() ?: fallbackName

        return RestoredAppPackage(
            id = id,
            displayName = label,
            packageName = pkgInfo?.packageName,
            versionName = pkgInfo?.versionName,
            apkFiles = apkFiles,
            totalBytes = apkFiles.sumOf { it.length() },
            isSplitBundle = isSplit
        )
    }

    /**
     * Installs either a standalone APK or a multi-APK Split Bundle atomically via Android's
     * native PackageInstaller.Session API (avoids FileProvider URI grant quirks and properly
     * installs modern Play Store App Bundles).
     */
    suspend fun installPackage(context: Context, pkg: RestoredAppPackage): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val validFiles = pkg.apkFiles.filter { it.exists() && it.isFile && it.length() > 0L }
            require(validFiles.isNotEmpty()) { "APK file no longer exists on device." }

            val pi = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setSize(validFiles.sumOf { it.length() })
                if (!pkg.packageName.isNullOrBlank()) {
                    setAppPackageName(pkg.packageName)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
                }
            }

            val sessionId = pi.createSession(params)
            val session = pi.openSession(sessionId)
            try {
                validFiles.forEachIndexed { idx, file ->
                    val safeName = file.nameWithoutExtension.replace(Regex("[^a-zA-Z0-9._-]"), "_") + "_$idx.apk"
                    session.openWrite(safeName, 0L, file.length()).use { out ->
                        file.inputStream().buffered(64 * 1024).use { input ->
                            input.copyTo(out, 64 * 1024)
                        }
                        session.fsync(out)
                    }
                }

                val callbackIntent = Intent(context, ApkInstallStatusReceiver::class.java).apply {
                    action = ACTION_INSTALL_RESULT
                    putExtra(EXTRA_APP_LABEL, pkg.displayName)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val pendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, flags)
                session.commit(pendingIntent.intentSender)
            } catch (t: Throwable) {
                runCatching { session.abandon() }
                throw t
            } finally {
                runCatching { session.close() }
            }
        }
    }

    private fun cleanFallbackName(raw: String): String =
        raw.substringBefore("_com.").substringBefore("_org.").substringBefore("_io.").replace('_', ' ').trim().ifBlank { raw }
}

class ApkInstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ApkInstaller.ACTION_INSTALL_RESULT) return
        val appLabel = intent.getStringExtra(ApkInstaller.EXTRA_APP_LABEL).orEmpty().ifBlank { "App" }
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val statusMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }.onFailure {
                        ApkInstaller.emitEvent("Could not open Android installer prompt for $appLabel")
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                ApkInstaller.emitEvent("Installed $appLabel")
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                ApkInstaller.emitEvent("Install cancelled for $appLabel")
            }
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                ApkInstaller.emitEvent("$appLabel conflicts with an existing installed version (different signature)")
            }
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                ApkInstaller.emitEvent("$appLabel is incompatible with this device or missing split APKs")
            }
            PackageInstaller.STATUS_FAILURE_INVALID -> {
                val hint = if (statusMsg.contains("split", ignoreCase = true)) " (split APK missing — re-backup with Stow v1.1.1+)" else ""
                ApkInstaller.emitEvent("Invalid package for $appLabel$hint")
            }
            PackageInstaller.STATUS_FAILURE_STORAGE -> {
                ApkInstaller.emitEvent("Not enough storage space to install $appLabel")
            }
            else -> {
                val detail = statusMsg.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""
                ApkInstaller.emitEvent("Could not install $appLabel$detail")
            }
        }
    }
}
