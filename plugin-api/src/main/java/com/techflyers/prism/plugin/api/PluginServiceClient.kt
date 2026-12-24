package com.techflyers.prism.plugin.api

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Looper
import android.os.Process
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Manages explicit, certificate-verified Binder connections to a Prism+ companion plugin service.
 *
 * Security invariants:
 * - Always resolves and binds by explicit package + action matching the host's [PluginDistribution].
 * - Verifies signing certificates via [PluginTrustVerifier] before binding.
 * - Registers a [IBinder.DeathRecipient] and enforces bind/call timeouts via [PluginSessionGuard].
 * - Negotiates protocol version via [IPrismPluginService] before returning [BindResult.Ready].
 * - Never calls `createPackageContext(..., CONTEXT_INCLUDE_CODE)`, `DexClassLoader`, or `System.load`.
 */
class PluginServiceClient(
    private val plugin: PrismPlugin,
    private val distribution: PluginDistribution,
    private val allowDebugSuffix: Boolean,
    private val trustPolicyProvider: () -> PluginTrustVerifier.TrustPolicy,
    private val userApprovedCertsProvider: () -> Map<String, Set<String>> = { emptyMap() },
    private val metadataReader: (IBinder) -> PluginProtocol.PluginMetadata = { binder ->
        val svc = IPrismPluginService.Stub.asInterface(binder)
            ?: throw IllegalStateException("Null IPrismPluginService binder")
        PluginProtocol.PluginMetadata(
            pluginId = svc.pluginId.orEmpty(),
            protocolVersion = svc.protocolVersion,
            engineVersion = svc.engineVersion.orEmpty(),
            remotePid = svc.pid
        )
    },
    private val bindTimeoutMs: Long = DEFAULT_BIND_TIMEOUT_MS,
    private val callTimeoutMs: Long = DEFAULT_OP_TIMEOUT_MS,
    val sessionGuard: PluginSessionGuard = PluginSessionGuard(),
    private val onDisconnected: ((reason: String) -> Unit)? = null
) {
    sealed interface BindResult {
        data class Ready(
            val binder: IBinder,
            val metadata: PluginProtocol.PluginMetadata,
            val packageName: String,
            val certSha256: String,
            val viaUserConsent: Boolean
        ) : BindResult

        data object NotInstalled : BindResult
        data class TrustBlocked(val trustResult: PluginTrustVerifier.TrustResult) : BindResult
        data class IncompatibleProtocol(
            val compatibility: PluginProtocol.CompatibilityResult,
            val metadata: PluginProtocol.PluginMetadata,
            val packageName: String
        ) : BindResult

        data class Unavailable(val reason: String) : BindResult
    }

    private val bindLock = Any()
    private val lock = Any()
    private var inFlightCalls: Int = 0
    private var cachedBinder: IBinder? = null
    private var cachedDeathRecipient: IBinder.DeathRecipient? = null
    private var cachedMetadata: PluginProtocol.PluginMetadata? = null
    private var cachedPackage: String? = null
    private var cachedCert: String? = null
    private var cachedViaConsent: Boolean = false
    private var cachedPid: Int = -1
    private var cachedConn: ServiceConnection? = null
    private var cachedAppContext: Context? = null
    private var bindLatch: CountDownLatch? = null

    internal fun createServiceConnection(
        expectedPackage: String,
        certSha256: String,
        viaUserConsent: Boolean,
        latch: CountDownLatch
    ): ServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (name?.packageName != expectedPackage || service == null) {
                val connToUnbind: ServiceConnection?
                val appCtxToUnbind: Context?
                synchronized(lock) {
                    if (cachedConn === this) {
                        appCtxToUnbind = cachedAppContext
                        connToUnbind = detachLocked()
                        latch.countDown()
                    } else {
                        appCtxToUnbind = null
                        connToUnbind = null
                    }
                }
                if (connToUnbind != null && appCtxToUnbind != null) {
                    runCatching { appCtxToUnbind.unbindService(connToUnbind) }
                }
                return
            }
            val death = IBinder.DeathRecipient {
                val connToUnbind: ServiceConnection?
                val appCtxToUnbind: Context?
                val detached = synchronized(lock) {
                    if (cachedBinder === service) {
                        appCtxToUnbind = cachedAppContext
                        connToUnbind = detachLocked()
                        true
                    } else {
                        appCtxToUnbind = null
                        connToUnbind = null
                        false
                    }
                }
                if (connToUnbind != null && appCtxToUnbind != null) {
                    runCatching { appCtxToUnbind.unbindService(connToUnbind) }
                }
                if (detached) {
                    runCatching { onDisconnected?.invoke("binderDied") }
                }
            }
            runCatching { service.linkToDeath(death, 0) }
            synchronized(lock) {
                if (cachedConn === this) {
                    cachedBinder = service
                    cachedDeathRecipient = death
                    cachedPackage = expectedPackage
                    cachedCert = certSha256
                    cachedViaConsent = viaUserConsent
                    latch.countDown()
                } else {
                    runCatching { service.unlinkToDeath(death, 0) }
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            val connToUnbind: ServiceConnection?
            val appCtxToUnbind: Context?
            val detached = synchronized(lock) {
                if (cachedConn === this) {
                    appCtxToUnbind = cachedAppContext
                    connToUnbind = detachLocked()
                    true
                } else {
                    appCtxToUnbind = null
                    connToUnbind = null
                    false
                }
            }
            if (connToUnbind != null && appCtxToUnbind != null) {
                runCatching { appCtxToUnbind.unbindService(connToUnbind) }
            }
            if (detached) {
                runCatching { onDisconnected?.invoke("onServiceDisconnected") }
            }
        }

        override fun onBindingDied(name: ComponentName?) {
            val connToUnbind: ServiceConnection?
            val appCtxToUnbind: Context?
            val detached = synchronized(lock) {
                if (cachedConn === this) {
                    appCtxToUnbind = cachedAppContext
                    connToUnbind = detachLocked()
                    true
                } else {
                    appCtxToUnbind = null
                    connToUnbind = null
                    false
                }
            }
            if (connToUnbind != null && appCtxToUnbind != null) {
                runCatching { appCtxToUnbind.unbindService(connToUnbind) }
            }
            if (detached) {
                runCatching { onDisconnected?.invoke("onBindingDied") }
            }
        }

        override fun onNullBinding(name: ComponentName?) {
            val connToUnbind: ServiceConnection?
            val appCtxToUnbind: Context?
            synchronized(lock) {
                if (cachedConn === this) {
                    appCtxToUnbind = cachedAppContext
                    connToUnbind = detachLocked()
                    latch.countDown()
                } else {
                    appCtxToUnbind = null
                    connToUnbind = null
                }
            }
            if (connToUnbind != null && appCtxToUnbind != null) {
                runCatching { appCtxToUnbind.unbindService(connToUnbind) }
            }
        }
    }

    fun bind(context: Context): BindResult = synchronized(bindLock) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return@synchronized BindResult.Unavailable("Cannot bind companion plugin on main thread")
        }
        val appCtx = context.applicationContext
        val expectedPackages = PluginCatalog.expectedPluginPackages(plugin, distribution, allowDebugSuffix)
        val installedPkg = PluginCatalog.resolveInstalledPackage(
            plugin = plugin,
            distribution = distribution,
            allowDebugSuffix = allowDebugSuffix,
            isInstalled = { pkg ->
                val probe = Intent(plugin.serviceAction).setPackage(pkg)
                runCatching { appCtx.packageManager.resolveService(probe, 0) }.getOrNull() != null
            }
        ) ?: return@synchronized BindResult.NotInstalled

        val trustResult = PluginTrustVerifier.android(appCtx).verifyPackage(
            packageName = installedPkg,
            expectedPackageNames = expectedPackages,
            policy = trustPolicyProvider(),
            userApprovedCerts = userApprovedCertsProvider()
        )
        val trusted = when (trustResult) {
            is PluginTrustVerifier.TrustResult.Trusted -> trustResult
            is PluginTrustVerifier.TrustResult.NeedsUserConsent,
            is PluginTrustVerifier.TrustResult.Untrusted -> return@synchronized BindResult.TrustBlocked(trustResult)
        }

        synchronized(lock) {
            val existing = cachedBinder
            val existingMeta = cachedMetadata
            if (existing != null &&
                existingMeta != null &&
                cachedPackage == trusted.packageName &&
                cachedCert == trusted.certSha256 &&
                existing.isBinderAlive &&
                existing.pingBinder()
            ) {
                return@synchronized BindResult.Ready(
                    binder = existing,
                    metadata = existingMeta,
                    packageName = trusted.packageName,
                    certSha256 = trusted.certSha256,
                    viaUserConsent = trusted.viaUserConsent
                )
            }
        }

        val intent = Intent(plugin.serviceAction)
            .setPackage(trusted.packageName)
            .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
        val latch: CountDownLatch
        val connToUnbind: ServiceConnection?
        val appCtxToUnbind: Context?
        val activeConn: ServiceConnection
        synchronized(lock) {
            appCtxToUnbind = cachedAppContext
            connToUnbind = detachLocked()
            latch = CountDownLatch(1)
            val conn = createServiceConnection(
                expectedPackage = trusted.packageName,
                certSha256 = trusted.certSha256,
                viaUserConsent = trusted.viaUserConsent,
                latch = latch
            )
            cachedConn = conn
            cachedAppContext = appCtx
            bindLatch = latch
            activeConn = conn
        }

        if (connToUnbind != null) {
            runCatching { (appCtxToUnbind ?: appCtx).unbindService(connToUnbind) }
        }

        val bound = runCatching {
            appCtx.bindService(intent, activeConn, Context.BIND_AUTO_CREATE)
        }.getOrElse { t ->
            unbindLocked(appCtx, killRemote = false)
            return@synchronized BindResult.Unavailable(t.message ?: "Unable to bind ${plugin.displayName}")
        }
        if (!bound) {
            unbindLocked(appCtx, killRemote = false)
            return@synchronized BindResult.Unavailable("Failed to bind ${plugin.displayName}")
        }

        val connected = runCatching { latch.await(bindTimeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        val binder = synchronized(lock) { cachedBinder }
        if (!connected || binder == null || !binder.isBinderAlive) {
            unbindLocked(appCtx, killRemote = false)
            return@synchronized BindResult.Unavailable("Timed out connecting to ${plugin.displayName}")
        }

        val metadata = try {
            sessionGuard.runWithTimeout(bindTimeoutMs) {
                metadataReader(binder)
            }
        } catch (t: Throwable) {
            unbindLocked(appCtx, killRemote = false)
            return@synchronized BindResult.Unavailable(t.message ?: "Failed reading plugin metadata")
        }

        val compat = PluginProtocol.checkCompatibility(
            remoteProtocolVersion = metadata.protocolVersion,
            minSupported = plugin.minProtocolVersion,
            maxSupported = plugin.targetProtocolVersion
        )
        if (compat !is PluginProtocol.CompatibilityResult.Compatible) {
            unbindLocked(appCtx, killRemote = false)
            return@synchronized BindResult.IncompatibleProtocol(compat, metadata, trusted.packageName)
        }

        synchronized(lock) {
            if (cachedBinder === binder) {
                cachedMetadata = metadata
                cachedPid = metadata.remotePid
            }
        }

        BindResult.Ready(
            binder = binder,
            metadata = metadata,
            packageName = trusted.packageName,
            certSha256 = trusted.certSha256,
            viaUserConsent = trusted.viaUserConsent
        )
    }

    fun <T> callGuarded(
        context: Context,
        fingerprint: PluginSessionGuard.ResourceFingerprint,
        timeoutMs: Long = callTimeoutMs,
        block: (BindResult.Ready) -> T
    ): Result<T> {
        val ready = when (val b = bind(context)) {
            is BindResult.Ready -> b
            else -> return Result.failure(PluginBindException(b))
        }
        synchronized(lock) { inFlightCalls++ }
        return try {
            sessionGuard.executeGuarded(
                fingerprint = fingerprint,
                timeoutMs = timeoutMs,
                isRemoteDeath = { it is DeadObjectException },
                onReset = { killRemote -> unbindLocked(context, killRemote) },
                block = { block(ready) }
            )
        } finally {
            synchronized(lock) {
                inFlightCalls = (inFlightCalls - 1).coerceAtLeast(0)
            }
        }
    }

    fun unbind(context: Context, killRemote: Boolean = false) {
        if (!killRemote) {
            synchronized(lock) {
                if (inFlightCalls > 0) return
            }
        }
        synchronized(bindLock) {
            if (!killRemote) {
                synchronized(lock) {
                    if (inFlightCalls > 0) return
                }
            }
            unbindLocked(context, killRemote)
        }
    }

    private fun unbindLocked(context: Context, killRemote: Boolean) {
        val appCtx = context.applicationContext
        val pidToKill: Int
        val connToUnbind: ServiceConnection?
        synchronized(lock) {
            pidToKill = if (killRemote) cachedPid else -1
            connToUnbind = detachLocked()
        }
        if (connToUnbind != null) {
            runCatching { appCtx.unbindService(connToUnbind) }
        }
        if (pidToKill > 0 && pidToKill != Process.myPid()) {
            runCatching { Process.killProcess(pidToKill) }
        }
    }

    private fun detachLocked(): ServiceConnection? {
        val prevBinder = cachedBinder
        val prevDeath = cachedDeathRecipient
        if (prevBinder != null && prevDeath != null) {
            runCatching { prevBinder.unlinkToDeath(prevDeath, 0) }
        }
        val prevConn = cachedConn
        cachedBinder = null
        cachedDeathRecipient = null
        cachedMetadata = null
        cachedPackage = null
        cachedCert = null
        cachedViaConsent = false
        cachedPid = -1
        cachedConn = null
        cachedAppContext = null
        bindLatch?.countDown()
        bindLatch = null
        return prevConn
    }

    class PluginBindException(val bindResult: BindResult) :
        IllegalStateException("Plugin unavailable: $bindResult")

    companion object {
        const val DEFAULT_BIND_TIMEOUT_MS = 12_000L
        const val DEFAULT_OP_TIMEOUT_MS = 25_000L
    }
}
