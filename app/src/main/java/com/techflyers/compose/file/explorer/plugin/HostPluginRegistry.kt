package com.techflyers.compose.file.explorer.plugin

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import com.techflyers.compose.file.explorer.BuildConfig
import com.techflyers.prism.plugin.api.PluginCatalog
import com.techflyers.prism.plugin.api.PluginDistribution
import com.techflyers.prism.plugin.api.PluginTrustVerifier
import com.techflyers.prism.plugin.api.PrismPlugin
import java.util.concurrent.ConcurrentHashMap

/**
 * Host-side companion plugin discovery, trust-policy configuration, and store-link helper.
 */
object HostPluginRegistry {
    private const val PREFS_NAME = "prism_plugin_trust"
    private const val PREFS_PREFIX = "approved_"
    private const val INSPECT_CACHE_TTL_MS = 3_000L

    private data class CachedInstallState(
        val checkedAtMs: Long,
        val state: PluginInstallState
    )

    private val inspectCache = ConcurrentHashMap<PrismPlugin, CachedInstallState>()

    val distribution: PluginDistribution by lazy {
        PluginDistribution.fromId(BuildConfig.DISTRIBUTION_FLAVOR)
    }

    val allowDebugSuffix: Boolean
        get() = BuildConfig.DEBUG

    private val pinnedCerts: Set<String> by lazy {
        BuildConfig.PLUGIN_TRUSTED_CERTS
            .split(',')
            .mapNotNull { PluginTrustVerifier.normalizeSha256Hex(it) }
            .toSet()
    }

    /**
     * Per-flavor trust policy:
     * - `play` & `github`: strict allowlist (fails closed until release signing keys are pinned).
     * - `fdroid`: allowlist plus explicit user-consent prompt for F-Droid per-app signing keys.
     */
    fun trustPolicy(): PluginTrustVerifier.TrustPolicy = when (distribution) {
        PluginDistribution.FDROID -> PluginTrustVerifier.TrustPolicy.allowlistOrUserConsent(pinnedCerts)
        PluginDistribution.PLAY,
        PluginDistribution.GITHUB -> PluginTrustVerifier.TrustPolicy.strict(pinnedCerts)
    }

    sealed interface PluginInstallState {
        data object NotInstalled : PluginInstallState

        data class InstalledTrusted(
            val packageName: String,
            val versionName: String,
            val certSha256: String,
            val viaUserConsent: Boolean
        ) : PluginInstallState

        data class NeedsUserConsent(
            val packageName: String,
            val versionName: String,
            val certSha256: String
        ) : PluginInstallState

        data class Untrusted(
            val packageName: String,
            val versionName: String,
            val reason: String,
            val observedCertSha256: String?
        ) : PluginInstallState
    }

    fun invalidateCache() {
        inspectCache.clear()
    }

    fun inspect(context: Context, plugin: PrismPlugin, bypassCache: Boolean = false): PluginInstallState {
        val now = SystemClock.elapsedRealtime()
        if (!bypassCache) {
            val cached = inspectCache[plugin]
            if (cached != null && now - cached.checkedAtMs < INSPECT_CACHE_TTL_MS) {
                return cached.state
            }
        }
        val appCtx = context.applicationContext
        val pm = appCtx.packageManager
        val installedPkg = PluginCatalog.resolveInstalledPackage(
            plugin = plugin,
            distribution = distribution,
            allowDebugSuffix = allowDebugSuffix,
            isInstalled = { pkg ->
                runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull() != null
            }
        )
        val state = if (installedPkg == null) {
            PluginInstallState.NotInstalled
        } else {
            val versionName = runCatching {
                pm.getPackageInfo(installedPkg, 0).versionName.orEmpty()
            }.getOrDefault("").ifBlank { "unknown" }

            val trust = PluginTrustVerifier.android(appCtx).verifyPackage(
                packageName = installedPkg,
                expectedPackageNames = PluginCatalog.expectedPluginPackages(plugin, distribution, allowDebugSuffix),
                policy = trustPolicy(),
                userApprovedCerts = loadApprovedCerts(appCtx)
            )

            when (trust) {
                is PluginTrustVerifier.TrustResult.Trusted -> PluginInstallState.InstalledTrusted(
                    packageName = trust.packageName,
                    versionName = versionName,
                    certSha256 = trust.certSha256,
                    viaUserConsent = trust.viaUserConsent
                )
                is PluginTrustVerifier.TrustResult.NeedsUserConsent -> PluginInstallState.NeedsUserConsent(
                    packageName = trust.packageName,
                    versionName = versionName,
                    certSha256 = trust.certSha256
                )
                is PluginTrustVerifier.TrustResult.Untrusted -> PluginInstallState.Untrusted(
                    packageName = installedPkg,
                    versionName = versionName,
                    reason = trust.reason,
                    observedCertSha256 = trust.observedCertSha256
                )
            }
        }
        inspectCache[plugin] = CachedInstallState(checkedAtMs = now, state = state)
        return state
    }

    @Volatile
    private var approvedCertsCache: Map<String, Set<String>>? = null

    fun loadApprovedCerts(context: Context): Map<String, Set<String>> {
        approvedCertsCache?.let { return it }
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val out = HashMap<String, Set<String>>()
        for ((key, value) in prefs.all) {
            if (!key.startsWith(PREFS_PREFIX)) continue
            val pkg = key.removePrefix(PREFS_PREFIX)
            val certs = (value as? Set<*>)
                ?.mapNotNull { (it as? String)?.let(PluginTrustVerifier::normalizeSha256Hex) }
                ?.toSet()
                .orEmpty()
            if (pkg.isNotBlank() && certs.isNotEmpty()) {
                out[pkg] = certs
            }
        }
        return out.also { approvedCertsCache = it }
    }

    fun approveCertForPackage(context: Context, packageName: String, certSha256: String) {
        if (!trustPolicy().allowUserConsentForUnknownCert) return
        val normalized = PluginTrustVerifier.normalizeSha256Hex(certSha256) ?: return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getStringSet(PREFS_PREFIX + packageName, emptySet()).orEmpty()
        prefs.edit().putStringSet(PREFS_PREFIX + packageName, existing + normalized).apply()
        approvedCertsCache = null
        invalidateCache()
    }

    fun revokeApproval(context: Context, packageName: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(PREFS_PREFIX + packageName).apply()
        approvedCertsCache = null
        invalidateCache()
    }

    fun openStorePage(context: Context, plugin: PrismPlugin): Boolean {
        val primary = Intent(Intent.ACTION_VIEW, Uri.parse(PluginCatalog.storeInstallUri(plugin, distribution)))
        val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(PluginCatalog.storeWebFallbackUri(plugin, distribution)))
        if (context !is Activity) {
            primary.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(primary)
            true
        }.getOrElse {
            runCatching {
                context.startActivity(fallback)
                true
            }.getOrDefault(false)
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    fun openUninstallOrDetails(context: Context, packageName: String) {
        val pkgUri = Uri.fromParts("package", packageName, null)
        val uninstall = Intent(Intent.ACTION_DELETE, pkgUri)
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
        val launchContext = context.findActivity() ?: context
        if (launchContext !is Activity) {
            uninstall.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            details.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val startedUninstall = uninstall.resolveActivity(launchContext.packageManager) != null &&
            runCatching { launchContext.startActivity(uninstall) }.isSuccess
        if (!startedUninstall) {
            try {
                launchContext.startActivity(details)
            } catch (_: Exception) {
            }
        }
    }
}
