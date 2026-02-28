package com.spacesniffer.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.spacesniffer.app.data.prefs.SafScope
import com.spacesniffer.app.data.prefs.StorageAccessManager
import com.spacesniffer.app.ui.navigation.NavGraph
import com.spacesniffer.app.ui.theme.SpaceSnifferTheme
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity(), Shizuku.OnRequestPermissionResultListener {

    companion object {
        private const val SHIZUKU_CODE = 1001
        private var askedAllFilesInThisProcess = false
        private var askedShizukuInThisProcess = false
        private var safRequestHandler: ((SafScope) -> Unit)? = null

        fun requestSafTreeAccess(scope: SafScope): Boolean {
            val handler = safRequestHandler ?: return false
            handler(scope)
            return true
        }
    }

    private val storageAccessManager by lazy { StorageAccessManager(applicationContext) }
    private var pendingSafScope: SafScope? = null

    private val storageLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {}

    private val mediaPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {}

    private val legacyPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}

    private val safTreeLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        handleSafTreeResult(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addRequestPermissionResultListener(this)
        safRequestHandler = { scope -> launchSafTreePicker(scope) }
        enableEdgeToEdge()
        requestStoragePermission()
        setContent {
            SpaceSnifferTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.background
                ) {
                    NavGraph()
                }
            }
        }
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(this)
        safRequestHandler = null
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        requestStoragePermission()
    }

    override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
        if (requestCode == SHIZUKU_CODE && grantResult == PackageManager.PERMISSION_GRANTED) {
            // Refresh scan if needed or just notify
        }
    }

    private fun requestStoragePermission() {
        requestShizukuPermission()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            requestAllFilesAccessPermission()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val mediaPermissions = arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            )
            val needsAnyMediaPermission = mediaPermissions.any {
                ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
            }
            if (needsAnyMediaPermission) {
                mediaPermLauncher.launch(mediaPermissions)
            }
            return
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            legacyPermLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    private fun requestShizukuPermission() {
        if (askedShizukuInThisProcess) return
        if (!Shizuku.pingBinder()) return

        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            askedShizukuInThisProcess = true
            Shizuku.requestPermission(SHIZUKU_CODE)
        }
    }

    private fun requestAllFilesAccessPermission() {
        if (Environment.isExternalStorageManager()) return
        if (askedAllFilesInThisProcess) return

        askedAllFilesInThisProcess = true
        val appIntent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
            data = Uri.parse("package:$packageName")
        }
        val fallbackIntent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)

        if (!runCatching { storageLauncher.launch(appIntent); true }.getOrDefault(false)) {
            runCatching { storageLauncher.launch(fallbackIntent) }
        }
    }

    private fun launchSafTreePicker(scope: SafScope) {
        pendingSafScope = scope
        safTreeLauncher.launch(null)
    }

    private fun handleSafTreeResult(uri: Uri?) {
        val scope = pendingSafScope ?: return
        pendingSafScope = null

        if (uri == null) return

        val granted = runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.isSuccess

        if (!granted) return

        lifecycleScope.launch {
            when (scope) {
                SafScope.ANDROID_DATA -> storageAccessManager.saveAndroidDataTreeUri(uri)
                SafScope.ANDROID_OBB -> storageAccessManager.saveAndroidObbTreeUri(uri)
            }
        }
    }
}
