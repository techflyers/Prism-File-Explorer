package com.techflyers.compose.file.explorer

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Process
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.bitmapFactoryMaxParallelism
import coil3.gif.GifDecoder
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.addLastModifiedToFileCacheKey
import coil3.request.allowConversionToBitmap
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import coil3.video.VideoFrameDecoder
import com.awxkee.jxlcoder.coil.AnimatedJxlDecoder
import com.awxkee.jxlcoder.coil.JxlDecoder
import com.github.awxkee.avifcoil.decoder.HeifDecoder
import com.github.awxkee.avifcoil.decoder.animation.AnimatedAvifDecoder
import com.techflyers.compose.file.explorer.coil.apk.ApkFileDecoder
import com.techflyers.compose.file.explorer.coil.apk.InstalledAppIconFetcher
import com.techflyers.compose.file.explorer.coil.apk.InstalledAppIconKeyer
import com.techflyers.compose.file.explorer.coil.audio.AudioFileDecoder
import com.techflyers.compose.file.explorer.coil.comic.ComicCoverDecoder
import com.techflyers.compose.file.explorer.coil.document.OfficeFileDecoder
import com.techflyers.compose.file.explorer.coil.epub.EpubCoverDecoder
import com.techflyers.compose.file.explorer.coil.image.MagickImageDecoder
import com.techflyers.compose.file.explorer.coil.pdf.PdfFileDecoder
import com.techflyers.compose.file.explorer.coil.remote.RemoteFileFetcher
import com.techflyers.compose.file.explorer.coil.usb.UsbFileFetcher
import com.techflyers.compose.file.explorer.coil.zip.ZipFileFetcher
import com.techflyers.compose.file.explorer.coil.zip.ZipFileKeyer
import com.techflyers.compose.file.explorer.common.FileExplorerLogger
import com.techflyers.compose.file.explorer.common.PerfTrace
import com.techflyers.compose.file.explorer.screen.main.MainActivityManager
import com.techflyers.compose.file.explorer.screen.main.tab.files.coil.DocumentFileMapper
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.search.SearchManager
import com.techflyers.compose.file.explorer.screen.main.tab.files.service.RecycleBinManager
import com.techflyers.compose.file.explorer.screen.main.tab.files.task.TaskManager
import com.techflyers.compose.file.explorer.screen.main.tab.files.zip.ZipManager
import com.techflyers.compose.file.explorer.screen.preferences.PreferencesManager
import com.techflyers.compose.file.explorer.screen.textEditor.TextEditorManager
import com.techflyers.compose.file.explorer.screen.textEditor.keyword.KeywordManager
import com.techflyers.compose.file.explorer.screen.viewer.ViewersManager
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.MagickEngine
import com.techflyers.compose.file.explorer.screen.viewer.media.vlc.VlcEngine
import io.github.rosemoe.sora.langs.textmate.registry.FileProviderRegistry

import io.github.rosemoe.sora.langs.textmate.registry.GrammarRegistry
import io.github.rosemoe.sora.langs.textmate.registry.ThemeRegistry
import io.github.rosemoe.sora.langs.textmate.registry.model.ThemeModel
import io.github.rosemoe.sora.langs.textmate.registry.provider.AssetsFileResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.eclipse.tm4e.core.registry.IThemeSource
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.exitProcess

class App : Application(), coil3.SingletonImageLoader.Factory {
    companion object {
        lateinit var appContext: Context

        val isInitialized: Boolean
            get() = ::appContext.isInitialized

        val globalClass
            get() = appContext as App

        val logger
            get() = globalClass.logger
    }

    private val applicationScope = CoroutineScope(SupervisorJob() + IO)

    // Share-to-folder mode (opened on demand from Save to Prism)
    var isShareMode: Boolean by mutableStateOf(false)
    var shareUris: List<Uri> by mutableStateOf(emptyList())
    var shareText: String? by mutableStateOf(null)

    fun clearShareMode() {
        isShareMode = false
        shareUris = emptyList()
        shareText = null
    }

    lateinit var logger: FileExplorerLogger
        private set

    private val appFilesFile: File by lazy {
        File(Environment.getExternalStorageDirectory(), ".prism")
    }

    val appFiles: LocalFileHolder
        get() = LocalFileHolder(appFilesFile)

    private val recycleBinFile: File by lazy {
        File(appFilesFile, "bin")
    }

    val recycleBinDir: LocalFileHolder
        get() = LocalFileHolder(recycleBinFile)

    private var uid = AtomicInteger(0)

    private val cleanOnExitFile: File by lazy {
        // getExternalCacheDir() gives external storage capacity (safe for large archives)
        // with cache semantics (OS/user can clear it). Falls back to internal cacheDir
        // on devices without external storage.
        File(getExternalCacheDir() ?: cacheDir, "cleanOnExit")
    }

    val cleanOnExitDir: LocalFileHolder
        get() = LocalFileHolder(cleanOnExitFile)

    @Volatile
    private var imageLoaderCreated = false

    private val trimCallbacks = java.util.concurrent.CopyOnWriteArrayList<(Int) -> Unit>()

    fun registerTrimCallback(callback: (Int) -> Unit) {
        trimCallbacks.add(callback)
    }

    val textEditorManager: TextEditorManager by lazy { TextEditorManager().also { setupTextMate() } }
    val mainActivityManager: MainActivityManager by lazy { MainActivityManager().also { it.setup() } }
    val preferencesManager: PreferencesManager by lazy { PreferencesManager() }
    val viewersManager: ViewersManager by lazy {
        setupTextMate()
        ViewersManager()
    }
    val taskManager: TaskManager by lazy { TaskManager() }
    val zipManager: ZipManager by lazy { ZipManager() }
    val searchManager: SearchManager by lazy { SearchManager() }

    override fun onCreate() {
        super.onCreate()

        // androidx.pdf spawns a sandboxed :androidx.pdf.service.PdfDocumentServiceImpl process
        // which also triggers App.onCreate(). In that isolated process StorageManager is unavailable,
        // so we skip all main-process initialization here to avoid a NullPointerException.
        if (isRemoteServiceProcess()) return

        PerfTrace.trace("prism.app.onCreate") {
            if (BuildConfig.DEBUG) {
                runCatching {
                    Class.forName("com.techflyers.compose.file.explorer.debug.DebugPerfMonitors")
                        .getMethod("install", Application::class.java)
                        .invoke(null, this)
                }.onFailure {
                    android.util.Log.w("PrismPerfDebug", "Failed to install DebugPerfMonitors", it)
                }
            }

            logger = FileExplorerLogger(this, applicationScope)
            setupGlobalExceptionHandler()
            logger.recordBreadcrumb(
                "App",
                "onCreate start version=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) flavor=${BuildConfig.DISTRIBUTION_FLAVOR} sdk=${android.os.Build.VERSION.SDK_INT}"
            )

            appContext = this
            // Read settings from disk in the background so MainActivity's first setting read doesn't block the UI thread.
            com.techflyers.compose.file.explorer.screen.preferences.misc.prefWriteScope.launch {
                PerfTrace.trace("prism.prefs.snapshot.bg") {
                    com.techflyers.compose.file.explorer.screen.preferences.misc.getInitialPreferencesSnapshot()
                }
                logger.recordBreadcrumb("App", "preferences snapshot loaded")
            }

            cleanOnExitDir()
            applicationScope.launch(Dispatchers.IO) {
                runCatching {
                    com.techflyers.compose.file.explorer.screen.viewer.LauncherViewerShortcuts.syncDynamicShortcuts(this@App)
                }
            }
            applicationScope.launch(Dispatchers.IO) {
                PerfTrace.trace("prism.app.initRecycleBin") {
                    initRecycleBinCleanup()
                }
            }
            applicationScope.launch(Dispatchers.IO) {
                PerfTrace.trace("prism.app.engineWarmup") {
                    if (VlcEngine.isInstalled(this@App)) {
                        VlcEngine.warmUpFontCacheAsync(this@App)
                    }
                    MagickEngine.refreshState(this@App)
                }
                logger.recordBreadcrumb("App", "engine warmup done")
            }
            logger.recordBreadcrumb("App", "onCreate end")
        }
    }

    private fun initRecycleBinCleanup() {
        runCatching { recycleBinFile.mkdirs() }
        if (preferencesManager.autoEmptyRecycleBin) {
            RecycleBinManager.schedulePeriodicCleanup(this)
            applicationScope.launch(Dispatchers.IO) {
                RecycleBinManager.purgeExpiredFiles(preferencesManager.recycleBinRetentionDays)
            }
        }
    }

    /**
     * Returns true when the App is being initialized inside a remote service process
     * (e.g. androidx.pdf's PdfDocumentServiceImpl) rather than the main app process.
     *
     * Uses /proc/self/cmdline which is always readable — even inside fully-isolated
     * sandboxed processes where ActivityManager.getRunningAppProcesses() returns null.
     */
    private fun isRemoteServiceProcess(): Boolean {
        return try {
            val cmdline = java.io.File("/proc/self/cmdline")
                .readBytes()
                .takeWhile { it != 0.toByte() }   // cmdline is null-terminated
                .toByteArray()
                .toString(Charsets.UTF_8)
                .trim()
            cmdline != packageName
        } catch (e: Exception) {
            // If we can't read the process name assume it's the main process
            false
        }
    }



    fun cleanOnExitDir() {
        applicationScope.launch {
            if (cleanOnExitFile.exists()) {
                cleanOnExitFile.deleteRecursively()
            }
        }
    }

    private fun setupGlobalExceptionHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, exception ->
            try {
                logger.recordFatalCrash(thread, exception)
            } catch (_: Throwable) {}
            try {
                logger.logError(exception)
            } catch (_: Throwable) {}
            defaultHandler?.uncaughtException(thread, exception)
            Process.killProcess(Process.myPid())
            exitProcess(2)
        }
    }

    private fun setupTextMate() {
        applicationScope.launch {
            try {
                val zipResolver = com.techflyers.compose.file.explorer.screen.textEditor.language.ZipFileResolver.getInstance(appContext)
                if (zipResolver != null) {
                    FileProviderRegistry.getInstance().addFileProvider(zipResolver)
                } else {
                    FileProviderRegistry.getInstance().addFileProvider(
                        AssetsFileResolver(
                            appContext.assets
                        )
                    )
                }

                GrammarRegistry.getInstance().loadGrammars("textmate/languages.json")

                val themeRegistry = ThemeRegistry.getInstance()

                fun loadThemeSafe(assetPath: String, name: String) {
                    try {
                        val stream = FileProviderRegistry.getInstance().tryGetInputStream(assetPath) ?: return
                        themeRegistry.loadTheme(
                            ThemeModel(
                                IThemeSource.fromInputStream(stream, assetPath, null),
                                name
                            )
                        )
                    } catch (e: Exception) {
                        logger.logError(e)
                    }
                }

                loadThemeSafe("textmate/darcula.json", "darcula")
                loadThemeSafe("textmate/quietlight.json", "quietlight")
                loadThemeSafe("textmate/dark.json", "dark")
                loadThemeSafe("textmate/light.tmTheme", "light")
                loadThemeSafe("textmate/black/darcula.json", "black_darcula")

                KeywordManager.initKeywordRegistry(appContext)
            } catch (e: Exception) {
                logger.logError(e)
            }
        }
    }

    fun showMsg(@StringRes msgSrc: Int) {
        showMsg(getString(msgSrc))
    }

    fun showMsg(msg: String) {
        CoroutineScope(Dispatchers.Main).launch {
            Toast.makeText(this@App, msg, Toast.LENGTH_SHORT).show()
        }
    }


    fun generateUid() = uid.andIncrement

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!isInitialized) return
        val aggressive = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        if (imageLoaderCreated) {
            runCatching {
                val memCache = coil3.SingletonImageLoader.get(this).memoryCache
                if (memCache != null) {
                    if (aggressive) {
                        memCache.clear()
                    } else if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                        level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE
                    ) {
                        memCache.trimToSize((memCache.maxSize / 2L).coerceAtLeast(0L))
                    }
                }
            }
        }
        trimCallbacks.forEach { cb -> runCatching { cb(level) } }
        runCatching {
            if (aggressive) {
                searchManager.trimMemory()
                mainActivityManager.state.value.tabs.forEach { tab ->
                    if (tab is com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab) {
                        tab.invalidateFolderListingCache()
                    }
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        super.onLowMemory()
        onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        imageLoaderCreated = true
        return ImageLoader(context)
            .newBuilder()
            .addLastModifiedToFileCacheKey(true)
            .crossfade(true)
            .allowConversionToBitmap(true)
            .coroutineContext(Dispatchers.Default)
            .interceptorCoroutineContext(Dispatchers.Default)
            .bitmapFactoryMaxParallelism(4)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.20)
                    .build()
            }
            .diskCachePolicy(CachePolicy.ENABLED)
            .components {
                add(DocumentFileMapper())
                add(InstalledAppIconKeyer())
                add(InstalledAppIconFetcher.Factory())
                add(GifDecoder.Factory())
                add(SvgDecoder.Factory())
                add(AnimatedJxlDecoder.Factory())
                add(JxlDecoder.Factory())
                add(AnimatedAvifDecoder.Factory())
                add(HeifDecoder.Factory())
                add(com.techflyers.compose.file.explorer.coil.image.Jp2CoilDecoder.Factory())
                add(VideoFrameDecoder.Factory())
                add(ApkFileDecoder.Factory())
                add(PdfFileDecoder.Factory())
                add(OfficeFileDecoder.Factory())
                add(ComicCoverDecoder.Factory())
                add(EpubCoverDecoder.Factory())
                add(AudioFileDecoder.Factory())
                add(MagickImageDecoder.Factory())
                add(ZipFileFetcher.Factory())
                add(ZipFileKeyer())
                add(RemoteFileFetcher.Factory())
                add(RemoteFileFetcher.RemoteKeyer())
                add(UsbFileFetcher.Factory())
                add(UsbFileFetcher.UsbKeyer())
            }
            .build()
    }
}