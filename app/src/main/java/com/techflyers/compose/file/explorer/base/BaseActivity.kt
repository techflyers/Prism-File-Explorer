package com.techflyers.compose.file.explorer.base

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.ui.SafeSurface
import com.techflyers.compose.file.explorer.saf.SafStorageManager
import com.techflyers.compose.file.explorer.theme.FileExplorerTheme

abstract class BaseActivity : AppCompatActivity() {

    private val permissionRequestCode = 2027
    private var safGrantCallback: ((Boolean) -> Unit)? = null
    private var customSafRootCallback: ((com.techflyers.compose.file.explorer.saf.SafRootEntry?) -> Unit)? = null

    private val customSafRootLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val treeUri = if (result.resultCode == RESULT_OK) result.data?.data else null
            val entry = if (treeUri != null) {
                com.techflyers.compose.file.explorer.saf.SafRootStore.addRoot(this, treeUri).also { added ->
                    if (added == null) {
                        com.techflyers.compose.file.explorer.App.globalClass.showMsg(
                            "Could not persist folder permission from selected provider"
                        )
                    }
                }
            } else {
                null
            }
            val cb = customSafRootCallback
            customSafRootCallback = null
            cb?.invoke(entry)
        }

    private val checkPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { _ ->
            if (canAccessStorage()) {
                onPermissionGranted()
            } else {
                globalClass.showMsg(R.string.storage_permission_required)
            }
        }

    private val safTreeLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val treeUri = if (result.resultCode == RESULT_OK) result.data?.data else null
            val granted = SafStorageManager.onSafTreeResult(this, treeUri)
            val callback = safGrantCallback
            safGrantCallback = null
            callback?.invoke(granted)
        }

    override fun onStart() {
        super.onStart()
        SafStorageManager.registerActivity(this)
    }

    override fun onResume() {
        super.onResume()
        SafStorageManager.registerActivity(this)
    }

    override fun onDestroy() {
        SafStorageManager.unregisterActivity(this)
        super.onDestroy()
    }

    fun launchSafTreeRequest(
        volumeInfo: SafStorageManager.RemovableVolumeInfo,
        onResult: ((Boolean) -> Unit)? = null
    ): Boolean {
        return try {
            safGrantCallback = onResult
            val intent = SafStorageManager.buildOpenDocumentTreeIntent(this, volumeInfo)
            safTreeLauncher.launch(intent)
            true
        } catch (e: Exception) {
            safGrantCallback = null
            SafStorageManager.onSafTreeResult(this, null)
            onResult?.invoke(false)
            false
        }
    }

    fun launchCustomSafRootPicker(
        onResult: (com.techflyers.compose.file.explorer.saf.SafRootEntry?) -> Unit
    ): Boolean {
        return try {
            customSafRootCallback = onResult
            val intent = com.techflyers.compose.file.explorer.saf.SafRootStore.buildAnyDocumentTreeIntent(this)
            customSafRootLauncher.launch(intent)
            true
        } catch (e: Exception) {
            customSafRootCallback = null
            onResult(null)
            false
        }
    }

    open fun onPermissionGranted() {}

    protected fun checkPermissions() {
        if (canAccessStorage()) {
            onPermissionGranted()
            return
        } else {
            enableEdgeToEdge()
            setContent {
                FileExplorerTheme {
                    StoragePermissionScreen(
                        onGrantPermission = { grantStoragePermissions() },
                        onSkip = { finish() }
                    )
                }
            }
        }
    }

    private fun canAccessStorage(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
                    && ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }

        return Environment.isExternalStorageManager()
    }

    private fun grantStoragePermissions(): Boolean {
        if (canAccessStorage()) return true

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            intent.data = Uri.fromParts("package", packageName, null)
            checkPermissionLauncher.launch(intent)
        } else {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ),
                permissionRequestCode
            )
        }
        return false
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == permissionRequestCode) {
            onPermissionGranted()
        } else if (requestCode == com.techflyers.compose.file.explorer.screen.terminal.TerminalLauncher.TERMUX_PERMISSION_REQUEST_CODE) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            com.techflyers.compose.file.explorer.screen.terminal.TerminalLauncher.onTermuxPermissionResult(this, granted)
        }
    }

    @Composable
    fun StoragePermissionScreen(
        onGrantPermission: () -> Unit = {},
        onSkip: () -> Unit = {}
    ) {
        SafeSurface {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.weight(1f))

                Icon(
                    imageVector = Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier
                        .size(80.dp)
                        .padding(bottom = 24.dp),
                    tint = MaterialTheme.colorScheme.primary
                )

                Text(
                    text = stringResource(R.string.storage_access_required),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 16.dp)
                )

                Text(
                    text = stringResource(R.string.storage_access_description),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 24.sp,
                    modifier = Modifier.padding(bottom = 32.dp)
                )

                Spacer(modifier = Modifier.weight(1f))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Button(
                        onClick = onGrantPermission,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.grant_access),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    TextButton(
                        onClick = onSkip,
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.close),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}