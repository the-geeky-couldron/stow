package dev.stow.backup

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import dev.stow.backup.data.model.DestinationType
import dev.stow.backup.data.model.RestoreConflictStrategy
import dev.stow.backup.engine.ApkInstaller
import dev.stow.backup.engine.MessagingRole
import dev.stow.backup.engine.RestoredAppPackage
import dev.stow.backup.ui.StowApp
import dev.stow.backup.ui.StowScreen
import dev.stow.backup.ui.StowViewModel
import dev.stow.backup.util.Strings
import dev.stow.backup.util.reason
import dev.stow.backup.util.tr
import java.io.File
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Strings.wrap(newBase))
    }

    private val viewModel: StowViewModel by viewModels()
    private var pendingSafType: DestinationType = DestinationType.USB_OTG
    private var pendingZipConflictStrategy: RestoreConflictStrategy = RestoreConflictStrategy.SKIP_EXISTING
    private var pendingInstallPackage: RestoredAppPackage? = null

    private val openDocumentTreeLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.onSafFolderLinked(uri, pendingSafType)
        }
    }

    private val openZipLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.restoreFromZip(uri, pendingZipConflictStrategy)
        }
    }

    private val messageFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val name = runCatching { DocumentFile.fromSingleUri(this, uri)?.name }.getOrNull()
            viewModel.addMessageFile(uri, name ?: uri.lastPathSegment.orEmpty())
        }
    }

    private val messagingRoleLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.onMessagingRoleAnswered()
    }

    private val allFilesLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshDeviceState()
    }

    private val unknownSourcesLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val pending = pendingInstallPackage
        pendingInstallPackage = null
        if (pending != null && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls())) {
            launchPackageInstaller(pending)
        } else if (pending != null) {
            Toast.makeText(this, tr(R.string.apk_enable, pending.displayName), Toast.LENGTH_LONG).show()
        }
    }

    private val runtimePermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshDeviceState()
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            StowApp(
                viewModel = viewModel,
                windowWidthSizeClass = windowSizeClass.widthSizeClass,
                onRequestLinkUsb = { launchSafPicker(DestinationType.USB_OTG) },
                onRequestLinkSd = { launchSafPicker(DestinationType.MICRO_SD) },
                onRequestImportZip = { strategy ->
                    pendingZipConflictStrategy = strategy
                    openZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                },
                onInstallRestoredApp = { pkg -> installAppPackage(pkg) },
                onInstallSingleApk = { apkFile -> installAppPackage(ApkInstaller.fromSingleApk(apkFile, packageManager)) },
                // Other apps' backups come with all kinds of file types, so the content decides.
                onAddMessageFile = { messageFileLauncher.launch(arrayOf("*/*")) },
                onStartMessages = { startMessages() },
                onSwitchMessagingAppBack = { switchMessagingAppBack() },
                onChooseLanguage = { chooseLanguage(it) },
                onRequestAllFilesAccess = { requestAllFilesAccess() },
                onRequestRuntimePermissions = { requestRuntimePermissions() }
            )
        }
        // Only on a real launch: a rotation must not jump back to the shortcut's screen.
        if (savedInstanceState == null) handleLaunchIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent?.getBooleanExtra("open_computer_link", false) == true) {
            viewModel.activateComputerLinkForUsbBridge()
        }
        // Any app can send this, so it only ever opens one of these screens and starts nothing.
        when (intent?.getStringExtra("open_tab")) {
            "restore" -> viewModel.openScreen(StowScreen.RESTORE)
            "computer" -> viewModel.openScreen(StowScreen.TARGETS)
            "history" -> viewModel.openScreen(StowScreen.HISTORY)
            "setup" -> viewModel.openScreen(StowScreen.SETUP)
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshMessagingRole()
        viewModel.refreshDeviceState()
    }

    private fun launchSafPicker(type: DestinationType) {
        pendingSafType = type
        openDocumentTreeLauncher.launch(null)
    }

    private fun startMessages() {
        if (MessagingRole.isHeld(this)) {
            viewModel.startMessageImport()
        } else {
            runCatching { messagingRoleLauncher.launch(MessagingRole.requestIntent(this)) }
                .onFailure { viewModel.onMessagingRoleAnswered() }
        }
    }

    private fun switchMessagingAppBack() {
        runCatching { startActivity(MessagingRole.giveBackIntent(this)) }
            .onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    private fun chooseLanguage(tag: String?) {
        Strings.choose(this, tag)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            (application as StowApplication).createNotificationChannels()
            recreate()
        }
    }

    private fun requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:$packageName")
            }
            runCatching { allFilesLauncher.launch(intent) }.onFailure {
                allFilesLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            runtimePermissionsLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }

    private fun requestRuntimePermissions() {
        val perms = mutableListOf(
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.READ_SMS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.WRITE_CALL_LOG,
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms += Manifest.permission.POST_NOTIFICATIONS
            perms += Manifest.permission.READ_MEDIA_IMAGES
            perms += Manifest.permission.READ_MEDIA_VIDEO
            perms += Manifest.permission.READ_MEDIA_AUDIO
        } else {
            perms += Manifest.permission.READ_EXTERNAL_STORAGE
        }
        runtimePermissionsLauncher.launch(perms.toTypedArray())
    }

    private fun installAppPackage(pkg: RestoredAppPackage) {
        if (pkg.apkFiles.none { it.exists() }) {
            Toast.makeText(this, tr(R.string.apk_gone), Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            pendingInstallPackage = pkg
            Toast.makeText(this, tr(R.string.apk_allow), Toast.LENGTH_LONG).show()
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:$packageName")
            }
            runCatching { unknownSourcesLauncher.launch(intent) }.onFailure {
                pendingInstallPackage = null
                Toast.makeText(this, tr(R.string.apk_allow_settings), Toast.LENGTH_LONG).show()
            }
            return
        }
        launchPackageInstaller(pkg)
    }

    private fun launchPackageInstaller(pkg: RestoredAppPackage) {
        Toast.makeText(this, tr(R.string.apk_preparing, pkg.displayName), Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val result = ApkInstaller.installPackage(this@MainActivity, pkg)
            result.onFailure { err ->
                Toast.makeText(this@MainActivity, tr(R.string.apk_failed, err.reason), Toast.LENGTH_LONG).show()
            }
        }
    }
}

