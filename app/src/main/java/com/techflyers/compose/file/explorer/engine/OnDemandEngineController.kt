package com.techflyers.compose.file.explorer.engine

import android.content.Context
import android.os.Build
import com.techflyers.compose.file.explorer.BuildConfig
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Observer
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Shared coordinator managing on-demand install state, WorkManager progress observation,
 * and native loading via [DynamicNativeLoader].
 */
open class OnDemandEngineController(
    private val engineId: String,
    val engineTitle: String,
    val version: String,
    storeDirName: String,
    private val uniqueWorkName: String,
    private val workerClass: Class<out ListenableWorker>,
    private val requiredLibraryFiles: List<String>,
    private val targetsForAbi: (String) -> List<AarAbiRangeExtractor.ArchiveTarget>
) {
    private val dirName = storeDirName
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<OnDemandEngineState>(OnDemandEngineState.NotInstalled)
    val state: StateFlow<OnDemandEngineState> = _state.asStateFlow()

    @Volatile
    private var observingWork = false

    @Volatile
    private var installedCache: Boolean? = null

    var installedRevision by mutableIntStateOf(0)
        private set

    private fun updateInstalledCache(installed: Boolean) {
        if (installedCache != installed) {
            installedCache = installed
            scope.launch {
                installedRevision++
            }
        }
    }

    fun estimatedDownloadBytes(): Long {
        val abi = AarAbiRangeExtractor.selectSupportedAbi() ?: return 0L
        return targetsForAbi(abi).sumOf { it.compressedSizeBytes }
    }

    fun isInstalled(context: Context): Boolean {
        val abi = AarAbiRangeExtractor.selectSupportedAbi() ?: return false.also { updateInstalledCache(false) }
        val store = OnDemandEngineStore(context.applicationContext, dirName)
        return (store.resolveInstalledDir(version, abi, requiredLibraryFiles) != null).also {
            updateInstalledCache(it)
        }
    }

    /** Fast cached check for UI composition; initializes from disk once if not yet queried. */
    fun isInstalledFast(context: Context): Boolean = installedCache ?: isInstalled(context)

    fun refreshState(context: Context) {
        val appCtx = context.applicationContext
        if (!BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD) {
            updateInstalledCache(false)
            _state.value = OnDemandEngineState.Unsupported(
                abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
                reason = "$engineTitle runtime downloads are disabled in this store build."
            )
            return
        }
        val abi = AarAbiRangeExtractor.selectSupportedAbi()
        if (abi == null) {
            updateInstalledCache(false)
            _state.value = OnDemandEngineState.Unsupported(
                abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
                reason = "$engineTitle requires arm64-v8a, armeabi-v7a, or x86_64."
            )
            return
        }

        val store = OnDemandEngineStore(appCtx, dirName)
        val installedDir = store.resolveInstalledDir(version, abi, requiredLibraryFiles)
        if (installedDir != null) {
            updateInstalledCache(true)
            DynamicNativeLoader.registerDirectory(installedDir, requiredLibraryFiles)
            _state.value = OnDemandEngineState.Installed(
                version = version,
                abi = abi,
                sizeBytes = store.installedSizeBytes()
            )
            return
        }

        updateInstalledCache(false)
        ensureObservingWork(appCtx)
        val current = _state.value
        if (current !is OnDemandEngineState.Downloading && current !is OnDemandEngineState.Installing) {
            _state.value = OnDemandEngineState.NotInstalled
        }
    }

    fun ensureRegistered(context: Context): File? {
        val appCtx = context.applicationContext
        val abi = AarAbiRangeExtractor.selectSupportedAbi() ?: return null
        val store = OnDemandEngineStore(appCtx, dirName)
        val dir = store.resolveInstalledDir(version, abi, requiredLibraryFiles, verifySha256 = true) ?: return null
        DynamicNativeLoader.registerDirectory(dir, requiredLibraryFiles)
        return dir
    }

    fun install(context: Context) {
        val appCtx = context.applicationContext
        if (!BuildConfig.ALLOW_RUNTIME_ENGINE_DOWNLOAD) {
            refreshState(appCtx)
            return
        }
        val abi = AarAbiRangeExtractor.selectSupportedAbi()
        if (abi == null) {
            refreshState(appCtx)
            return
        }

        if (isInstalled(appCtx)) {
            refreshState(appCtx)
            return
        }

        ensureObservingWork(appCtx)
        val totalEst = estimatedDownloadBytes()
        _state.value = OnDemandEngineState.Downloading(
            progress = 0f,
            bytesDownloaded = 0L,
            totalBytes = totalEst,
            statusLabel = "Queued $engineTitle download…"
        )

        val request = OneTimeWorkRequest.Builder(workerClass)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()

        WorkManager.getInstance(appCtx).enqueueUniqueWork(
            uniqueWorkName,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(uniqueWorkName)
        refreshState(context)
    }

    fun uninstall(context: Context) {
        val appCtx = context.applicationContext
        updateInstalledCache(false)
        WorkManager.getInstance(appCtx).cancelUniqueWork(uniqueWorkName)
        OnDemandEngineStore(appCtx, dirName).clearAll()
        refreshState(appCtx)
    }

    private fun ensureObservingWork(appContext: Context) {
        if (observingWork) return
        observingWork = true
        scope.launch {
            val liveData = WorkManager.getInstance(appContext).getWorkInfosForUniqueWorkLiveData(uniqueWorkName)
            val observer = Observer<List<WorkInfo>> { infos ->
                val info = infos.firstOrNull() ?: return@Observer
                when (info.state) {
                    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> {
                        if (_state.value !is OnDemandEngineState.Installed) {
                            _state.value = OnDemandEngineState.Downloading(
                                progress = null,
                                bytesDownloaded = 0L,
                                totalBytes = estimatedDownloadBytes(),
                                statusLabel = "Waiting for network…"
                            )
                        }
                    }

                    WorkInfo.State.RUNNING -> {
                        val stage = info.progress.getString(BaseEngineDownloadWorker.KEY_STAGE)
                        val status = info.progress.getString(BaseEngineDownloadWorker.KEY_STATUS)
                        if (stage == BaseEngineDownloadWorker.STAGE_INSTALLING) {
                            _state.value = OnDemandEngineState.Installing(status)
                        } else {
                            val done = info.progress.getLong(BaseEngineDownloadWorker.KEY_DOWNLOADED, 0L)
                            val total = info.progress.getLong(BaseEngineDownloadWorker.KEY_TOTAL, estimatedDownloadBytes())
                            val pct = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
                            _state.value = OnDemandEngineState.Downloading(pct, done, total, status)
                        }
                    }

                    WorkInfo.State.SUCCEEDED -> {
                        refreshState(appContext)
                    }

                    WorkInfo.State.FAILED -> {
                        val msg = info.outputData.getString(BaseEngineDownloadWorker.KEY_ERROR)
                            ?: "Download failed for $engineTitle"
                        _state.value = OnDemandEngineState.Failed(
                            title = "$engineTitle Download Failed",
                            message = msg,
                            retryable = true
                        )
                    }

                    WorkInfo.State.CANCELLED -> {
                        if (!isInstalled(appContext)) {
                            _state.value = OnDemandEngineState.NotInstalled
                        }
                    }
                }
            }
            liveData.observeForever(observer)
        }
    }
}
