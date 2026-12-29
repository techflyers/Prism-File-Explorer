package com.techflyers.compose.file.explorer.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Shared WorkManager worker that downloads per-ABI native binaries, verifies SHA-256 checksums,
 * commits them atomically via [OnDemandEngineStore], and updates a DataSync foreground
 * progress notification.
 */
abstract class BaseEngineDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    protected abstract val engineId: String
    protected abstract val engineTitle: String
    protected abstract val engineVersion: String
    protected abstract val engineStoreDirName: String
    protected abstract val notificationId: Int
    protected open val makeFilesExecutable: Boolean = false

    protected abstract fun targetsForAbi(abi: String): List<AarAbiRangeExtractor.ArchiveTarget>

    /**
     * Downloads and verifies the engine's native files for [abi] into [stagingDir].
     * Defaults to HTTP Range extraction from ZIP/AAR archives via [AarAbiRangeExtractor].
     */
    protected open suspend fun downloadToStaging(
        abi: String,
        stagingDir: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long, statusLabel: String) -> Unit
    ): InstalledEngineManifest? {
        val targets = targetsForAbi(abi)
        if (targets.isEmpty()) return null
        AarAbiRangeExtractor.extractAll(
            targets = targets,
            stagingDir = stagingDir,
            isCancelled = { isStopped },
            onProgress = onProgress
        )
        return InstalledEngineManifest(
            engineId = engineId,
            version = engineVersion,
            abi = abi,
            totalBytes = targets.sumOf { it.uncompressedSizeBytes },
            libraries = targets.map { it.outputFileName },
            fileSizes = targets.associate { it.outputFileName to it.uncompressedSizeBytes },
            fileSha256s = targets.associate { it.outputFileName to it.expectedSha256 }
        )
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        return createForegroundInfo(0, "Preparing $engineTitle…")
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val abi = AarAbiRangeExtractor.selectSupportedAbi()
        if (abi == null) {
            return@withContext Result.failure(
                workData(KEY_ERROR, "Device CPU ABI (${Build.SUPPORTED_ABIS.joinToString()}) is not supported.")
            )
        }

        runCatching { setForeground(createForegroundInfo(0, "Starting $engineTitle download…")) }

        val store = OnDemandEngineStore(applicationContext, engineStoreDirName)
        val stagingDir = store.stagingDirFor(engineVersion, abi)
        var lastUiUpdateMs = 0L

        return@withContext try {
            val manifest = downloadToStaging(abi, stagingDir) { downloaded, total, status ->
                val now = System.currentTimeMillis()
                if (now - lastUiUpdateMs >= 250L || downloaded >= total) {
                    lastUiUpdateMs = now
                    val pct = ((downloaded * 100L) / total.coerceAtLeast(1L)).toInt().coerceIn(0, 100)
                    setProgressAsync(
                        Data.Builder()
                            .putLong(KEY_DOWNLOADED, downloaded)
                            .putLong(KEY_TOTAL, total)
                            .putString(KEY_STAGE, STAGE_DOWNLOADING)
                            .putString(KEY_STATUS, status)
                            .build()
                    )
                    setForegroundAsync(createForegroundInfo(pct, status))
                }
            } ?: return@withContext Result.failure(
                workData(KEY_ERROR, "No native binary manifest for ABI $abi")
            )

            setProgress(
                Data.Builder()
                    .putString(KEY_STAGE, STAGE_INSTALLING)
                    .putString(KEY_STATUS, "Installing $engineTitle libraries…")
                    .build()
            )
            runCatching { setForeground(createForegroundInfo(100, "Finalizing $engineTitle…")) }

            store.commitInstall(stagingDir, manifest, makeExecutable = makeFilesExecutable)
            runCatching { onInstallCommitted(applicationContext) }
            Result.success()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(workData(KEY_ERROR, t.message ?: "Download failed"))
        }
    }

    private fun createForegroundInfo(progressPct: Int, contentText: String): ForegroundInfo {
        ensureNotificationChannel()
        val notification: Notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(engineTitle)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progressPct.coerceIn(0, 100), progressPct <= 0)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    protected open suspend fun onInstallCommitted(context: Context) {}

    private fun ensureNotificationChannel() {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "On-Demand Engines",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Downloads optional native engines such as LibVLC, ImageMagick, and Tectonic"
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun workData(key: String, value: String): Data =
        Data.Builder().putString(key, value).build()

    companion object {
        const val CHANNEL_ID = "prism_on_demand_engines"
        const val KEY_DOWNLOADED = "downloaded"
        const val KEY_TOTAL = "total"
        const val KEY_STAGE = "stage"
        const val KEY_STATUS = "status"
        const val KEY_ERROR = "error"
        const val STAGE_DOWNLOADING = "downloading"
        const val STAGE_INSTALLING = "installing"
    }
}
