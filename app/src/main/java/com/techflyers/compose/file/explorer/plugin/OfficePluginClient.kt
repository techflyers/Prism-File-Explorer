package com.techflyers.compose.file.explorer.plugin

import android.content.Context
import com.techflyers.prism.plugin.api.IOfficeService
import com.techflyers.prism.plugin.api.PluginFdTransfer
import com.techflyers.prism.plugin.api.PluginProtocol
import com.techflyers.prism.plugin.api.PluginServiceClient
import com.techflyers.prism.plugin.api.PluginServiceKeys
import com.techflyers.prism.plugin.api.PluginSessionGuard
import com.techflyers.prism.plugin.api.PrismPlugin
import java.io.File

/**
 * Host IPC client delegating LibreOffice-Lite document conversion to the zero-permission
 * `plugins/office` companion APK strictly over `ParcelFileDescriptor`s.
 */
object OfficePluginClient {
    data class ConvertOutcome(
        val success: Boolean,
        val error: String? = null,
        val needsPassword: Boolean = false,
        val binaryMissing: Boolean = false
    )

    @Volatile
    private var appContextRef: Context? = null

    private val client = PluginServiceClient(
        plugin = PrismPlugin.OFFICE,
        distribution = HostPluginRegistry.distribution,
        allowDebugSuffix = HostPluginRegistry.allowDebugSuffix,
        trustPolicyProvider = HostPluginRegistry::trustPolicy,
        userApprovedCertsProvider = {
            appContextRef?.let(HostPluginRegistry::loadApprovedCerts).orEmpty()
        },
        metadataReader = { binder ->
            val svc = IOfficeService.Stub.asInterface(binder)
                ?: throw IllegalStateException("Null IOfficeService binder")
            PluginProtocol.PluginMetadata(
                pluginId = svc.pluginId.orEmpty(),
                protocolVersion = svc.protocolVersion,
                engineVersion = svc.engineVersion.orEmpty(),
                remotePid = svc.pid
            )
        }
    )

    fun isTrustedPluginAvailable(context: Context): Boolean =
        HostPluginRegistry.inspect(context, PrismPlugin.OFFICE) is HostPluginRegistry.PluginInstallState.InstalledTrusted

    fun installedCacheVersion(context: Context): String? {
        val state = HostPluginRegistry.inspect(context, PrismPlugin.OFFICE)
            as? HostPluginRegistry.PluginInstallState.InstalledTrusted ?: return null
        val versionCode = runCatching {
            androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(
                context.applicationContext.packageManager.getPackageInfo(state.packageName, 0)
            )
        }.getOrDefault(-1L)
        return "plugin:${state.packageName}:$versionCode:${state.versionName}"
    }

    fun convertBlocking(
        context: Context,
        inputFile: File,
        outputFile: File,
        fileExt: String,
        format: String,
        password: String?,
        timeoutMs: Long = 90_000L
    ): ConvertOutcome? {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        if (!isTrustedPluginAvailable(appCtx)) return null
        val fp = PluginSessionGuard.ResourceFingerprint(inputFile.name, inputFile.length(), inputFile.lastModified())
        val inPfd = runCatching { PluginFdTransfer.openReadOnly(inputFile) }.getOrNull() ?: return null
        val outPfd = runCatching { PluginFdTransfer.openWriteTruncate(outputFile) }.getOrNull() ?: run {
            runCatching { inPfd.close() }
            return null
        }
        return try {
            val res = client.callGuarded(appCtx, fp, timeoutMs = timeoutMs) { ready ->
                val svc = IOfficeService.Stub.asInterface(ready.binder)
                    ?: throw IllegalStateException("Null IOfficeService binder")
                if (!svc.isNativeEngineReady) {
                    return@callGuarded android.os.Bundle().apply {
                        putBoolean(PluginServiceKeys.KEY_OK, false)
                        putBoolean(PluginServiceKeys.KEY_BINARY_MISSING, true)
                        putString(
                            PluginServiceKeys.KEY_ERROR,
                            "LibreOffice native runtime or assets are not bundled in this plugin build."
                        )
                    }
                }
                svc.convert(inPfd, fileExt, format, password, outPfd)
            }
            val bundle = res.getOrElse { t ->
                outputFile.delete()
                val detail = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
                return ConvertOutcome(success = false, error = "Office plugin error: $detail")
            } ?: return null

            val ok = bundle.getBoolean(PluginServiceKeys.KEY_OK, false)
            if (!ok) outputFile.delete()
            ConvertOutcome(
                success = ok && outputFile.isFile && outputFile.length() > 0L,
                error = bundle.getString(PluginServiceKeys.KEY_ERROR),
                needsPassword = bundle.getBoolean(PluginServiceKeys.KEY_NEEDS_PASSWORD, false),
                binaryMissing = bundle.getBoolean(PluginServiceKeys.KEY_BINARY_MISSING, false)
            )
        } finally {
            runCatching { inPfd.close() }
            runCatching { outPfd.close() }
            client.unbind(appCtx, killRemote = false)
        }
    }
}
