package com.techflyers.compose.file.explorer.screen.viewer

import android.net.Uri
import android.provider.MediaStore
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.base.BaseActivity
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.common.randomString
import com.techflyers.compose.file.explorer.screen.main.tab.home.HomeTab

abstract class ViewerActivity : BaseActivity() {
    private var uri: Uri? = null
    private var uid: String = emptyString
    private var currentInstance: ViewerInstance? = null

    abstract fun onCreateNewInstance(uri: Uri, uid: String): ViewerInstance
    abstract fun onReady(instance: ViewerInstance)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        val incomingUri = intent.data
            ?: (if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(android.content.Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(android.content.Intent.EXTRA_STREAM)
            })
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri

        if (incomingUri == null) {
            finish()
            return
        }

        uri = incomingUri

        if (savedInstanceState != null) {
            uid = savedInstanceState.getString("uid", String.randomString(12))
        }

        if (uid.isEmpty()) {
            uid = String.randomString(12)
        }

        val instance = globalClass.viewersManager.instances.find { it.id == uid }

        if (instance == null) {
            val newInstance = onCreateNewInstance(uri!!, uid)
            currentInstance = newInstance
            globalClass.viewersManager.instances.add(newInstance)
        } else {
            currentInstance = instance
        }

        checkPermissions()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("uid", uid)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!isChangingConfigurations || currentInstance?.retainAcrossConfigChanges != true) {
            currentInstance?.onClose()
            globalClass.viewersManager.instances.remove(currentInstance)
        }
    }

    /**
     * Removes stale MediaStore and in-memory Recent Files references after a viewer deletion.
     */
    fun onFileDeleted(path: String?) {
        if (!path.isNullOrEmpty()) {
            runCatching {
                contentResolver.delete(
                    MediaStore.Files.getContentUri("external"),
                    "${MediaStore.Files.FileColumns.DATA} = ?",
                    arrayOf(path)
                )
            }
            globalClass.mainActivityManager.state.value.tabs
                .filterIsInstance<HomeTab>()
                .forEach { it.removeRecentFile(path) }
        }
    }

    override fun onPermissionGranted() {
        onReady(currentInstance!!)
    }
}