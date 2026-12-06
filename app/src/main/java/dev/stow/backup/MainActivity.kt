package dev.stow.backup

import android.Manifest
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
import androidx.core.content.FileProvider
import dev.stow.backup.data.model.DestinationType
import dev.stow.backup.data.model.RestoreConflictStrategy
import dev.stow.backup.ui.StowApp
import dev.stow.backup.ui.StowViewModel
import java.io.File

class MainActivity : ComponentActivity() {

    private val viewModel: StowViewModel by viewModels()
    private var pendingSafType: DestinationType = DestinationType.USB_OTG
    private var pendingZipConflictStrategy: RestoreConflictStrategy = RestoreConflictStrategy.SKIP_EXISTING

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

    private val allFilesLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshDeviceState()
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
                onInstallRestoredApk = { apkFile -> installRestoredApk(apkFile) },
                onRequestAllFilesAccess = { requestAllFilesAccess() },
                onRequestRuntimePermissions = { requestRuntimePermissions() }
            )
        }
        handleBridgeIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleBridgeIntent(intent)
    }

    private fun handleBridgeIntent(intent: Intent?) {
        if (intent?.getBooleanExtra("open_computer_link", false) == true) {
            viewModel.activateComputerLinkForUsbBridge()
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshDeviceState()
    }

    private fun launchSafPicker(type: DestinationType) {
        pendingSafType = type
        openDocumentTreeLauncher.launch(null)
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

    private fun installRestoredApk(apkFile: File) {
        if (!apkFile.exists()) {
            Toast.makeText(this, "APK file no longer exists", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        }.onFailure {
            Toast.makeText(this, "Enable 'Install unknown apps' for Stow to install restored APKs.", Toast.LENGTH_LONG).show()
        }
    }
}
