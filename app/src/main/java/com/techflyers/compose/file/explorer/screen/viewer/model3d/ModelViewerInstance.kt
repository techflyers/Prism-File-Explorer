package com.techflyers.compose.file.explorer.screen.viewer.model3d

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.Uri
import android.provider.OpenableColumns
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.name
import com.techflyers.compose.file.explorer.screen.viewer.ViewerInstance
import com.techflyers.compose.file.explorer.screen.viewer.archive.ArchiveMediaQueueManager
import com.techflyers.compose.file.explorer.screen.viewer.archive.ArchiveMediaSession
import com.techflyers.compose.file.explorer.screen.viewer.model3d.engine.FilamentEngine
import com.techflyers.compose.file.explorer.screen.viewer.model3d.loader.LoadedModelPayload
import com.techflyers.compose.file.explorer.screen.viewer.model3d.loader.ModelParsers
import com.techflyers.compose.file.explorer.screen.viewer.model3d.model.BackdropPreset
import com.techflyers.compose.file.explorer.screen.viewer.model3d.model.CameraPreset
import com.techflyers.compose.file.explorer.screen.viewer.model3d.model.ModelViewerState
import com.techflyers.compose.file.explorer.screen.viewer.model3d.model.UnitScaleMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class ModelViewerInstance(
    override val uri: Uri,
    override val id: String,
    val playlist: List<Uri> = listOf(uri),
    val initialIndex: Int = 0,
    val archiveSession: ArchiveMediaSession? = null
) : ViewerInstance {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loadJob: Job? = null

    private val _state = MutableStateFlow(
        ModelViewerState(
            playlist = playlist.ifEmpty { listOf(uri) },
            currentIndex = initialIndex.coerceIn(0, (playlist.size - 1).coerceAtLeast(0))
        )
    )
    val state: StateFlow<ModelViewerState> = _state.asStateFlow()

    private val _loadedPayload = MutableStateFlow<LoadedModelPayload?>(null)
    val loadedPayload: StateFlow<LoadedModelPayload?> = _loadedPayload.asStateFlow()

    private val _activeUri = MutableStateFlow(
        _state.value.playlist.getOrNull(_state.value.currentIndex) ?: uri
    )
    val activeUri: StateFlow<Uri> = _activeUri.asStateFlow()

    private var siblingLoadJob: Job? = null

    fun resolveSiblingPlaylistAsync(
        context: Context,
        extraFilePath: String?,
        resolver: (File) -> List<Uri>
    ) {
        if (archiveSession != null || siblingLoadJob != null) return
        val appCtx = context.applicationContext
        val startUri = _activeUri.value
        siblingLoadJob = scope.launch(Dispatchers.IO) {
            val resolvedPath = com.techflyers.compose.file.explorer.common.resolveUriToPath(
                appCtx,
                startUri,
                extraFilePath
            ).takeIf { it.isNotBlank() && File(it).exists() } ?: return@launch
            val resolvedFile = File(resolvedPath)
            val resolvedUri = Uri.fromFile(resolvedFile)
            val siblings = resolver(resolvedFile)
            if (siblings.isEmpty()) return@launch
            val matchIdx = siblings.indexOfFirst { it == resolvedUri || it == startUri }.coerceAtLeast(0)
            _state.update { current ->
                if (current.playlist.size <= 1) {
                    current.copy(playlist = siblings, currentIndex = matchIdx)
                } else {
                    current
                }
            }
        }
    }

    fun loadModel(context: Context, index: Int = _state.value.currentIndex) {
        val list = _state.value.playlist.ifEmpty { listOf(uri) }
        val safeIdx = index.coerceIn(0, list.lastIndex)
        val itemUri = list[safeIdx]
        _activeUri.value = itemUri

        val sensorMgr = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val hasGyro = sensorMgr?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null ||
            sensorMgr?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null

        val rawName = resolveDisplayName(context, itemUri)
        val ext = rawName.substringAfterLast('.', "").lowercase()
        val textCapable = ext in setOf("obj", "gltf", "stl", "ply", "off")

        archiveSession?.let { session ->
            ArchiveMediaQueueManager.prefetchWindow(session, safeIdx, windowSize = 1)
        }

        loadJob?.cancel()
        loadJob = scope.launch {
            _state.update {
                it.copy(
                    currentIndex = safeIdx,
                    title = rawName,
                    isLoading = true,
                    isLoaded = false,
                    errorMessage = null,
                    hasGyroSensor = hasGyro,
                    canOpenAsText = textCapable,
                    animationNames = emptyList(),
                    materialVariants = emptyList()
                )
            }

            val engineReady = withContext(Dispatchers.IO) {
                FilamentEngine.ensureLoaded(context)
            }
            if (!engineReady) {
                _loadedPayload.value = null
                _state.update {
                    it.copy(
                        isLoading = false,
                        isLoaded = false,
                        errorMessage = FilamentEngine.lastError()
                            ?.let { err -> "Filament native libraries could not be initialized: $err" }
                            ?: "Filament native libraries could not be initialized."
                    )
                }
                return@launch
            }

            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = materializeLocalFile(context, itemUri, rawName)
                        ?: error("Unable to open 3D model file")
                    val payload = ModelParsers.loadModel(file)
                    file to payload
                }
            }

            result.onSuccess { (file, payload) ->
                _loadedPayload.value = payload
                _state.update {
                    it.copy(
                        isLoading = false,
                        isLoaded = true,
                        filePath = file.absolutePath,
                        formatLabel = payload.stats.formatLabel,
                        vertexCount = payload.stats.vertexCount,
                        triangleCount = payload.stats.triangleCount,
                        meshCount = payload.stats.meshCount,
                        hasVertexColors = payload.stats.hasVertexColors,
                        selectedVariantIndex = 0,
                        selectedAnimationIndex = 0,
                        animationCurrentSec = 0f,
                        activeCameraPreset = CameraPreset.FIT_ISO,
                        cameraResetToken = it.cameraResetToken + 1
                    )
                }
            }.onFailure { err ->
                _loadedPayload.value = null
                _state.update {
                    it.copy(
                        isLoading = false,
                        isLoaded = false,
                        errorMessage = err.message ?: context.getString(R.string.failed_to_open_this_file)
                    )
                }
            }
        }
    }

    fun onSceneMetadataReady(
        vertexCount: Int,
        triangleCount: Int,
        meshCount: Int,
        animationNames: List<String>,
        animationDurationSec: Float,
        materialVariants: List<String>
    ) {
        _state.update {
            it.copy(
                vertexCount = if (vertexCount > 0) vertexCount else it.vertexCount,
                triangleCount = if (triangleCount > 0) triangleCount else it.triangleCount,
                meshCount = if (meshCount > 0) meshCount else it.meshCount,
                animationNames = animationNames,
                animationDurationSec = animationDurationSec,
                materialVariants = materialVariants
            )
        }
    }

    fun updateAnimationProgress(currentSec: Float) {
        _state.update { it.copy(animationCurrentSec = currentSec) }
    }

    fun selectPreset(preset: CameraPreset) {
        _state.update {
            it.copy(
                activeCameraPreset = preset,
                cameraResetToken = it.cameraResetToken + 1
            )
        }
    }

    fun toggleChrome() {
        _state.update { it.copy(showChrome = !it.showChrome) }
    }

    fun toggleAutoRotate() {
        _state.update { it.copy(autoRotate = !it.autoRotate) }
    }

    fun toggleGyro() {
        _state.update { state ->
            if (!state.hasGyroSensor) state else state.copy(gyroEnabled = !state.gyroEnabled)
        }
    }

    fun toggleGrid() {
        _state.update { it.copy(showGrid = !it.showGrid) }
    }

    fun toggleShadows() {
        _state.update { it.copy(showShadows = !it.showShadows) }
    }

    fun setBackdrop(preset: BackdropPreset) {
        _state.update { it.copy(backdropPreset = preset) }
    }

    fun setIblIntensity(intensity: Float) {
        _state.update { it.copy(iblIntensity = intensity.coerceIn(5_000f, 80_000f)) }
    }

    fun setLightAngle(deg: Float) {
        _state.update { it.copy(lightAngleDeg = deg) }
    }

    fun setUnitScale(mode: UnitScaleMode) {
        _state.update { it.copy(unitScale = mode) }
    }

    fun selectMaterialVariant(index: Int) {
        _state.update { it.copy(selectedVariantIndex = index) }
    }

    fun selectAnimation(index: Int, durationSec: Float) {
        _state.update {
            it.copy(
                selectedAnimationIndex = index,
                animationDurationSec = durationSec,
                animationCurrentSec = 0f,
                isAnimationPlaying = true
            )
        }
    }

    fun toggleAnimationPlaying() {
        _state.update { it.copy(isAnimationPlaying = !it.isAnimationPlaying) }
    }

    fun seekAnimation(sec: Float) {
        _state.update { it.copy(animationCurrentSec = sec.coerceAtLeast(0f)) }
    }

    fun toggleAnimationLoop() {
        _state.update { it.copy(isAnimationLooping = !it.isAnimationLooping) }
    }

    fun setInspectorVisible(visible: Boolean) {
        _state.update { it.copy(showInspectorSheet = visible) }
    }

    fun setMetadataVisible(visible: Boolean) {
        _state.update { it.copy(showMetadataSheet = visible) }
    }

    fun nextModel(context: Context) {
        val list = _state.value.playlist
        if (list.size <= 1) return
        val nextIdx = (_state.value.currentIndex + 1) % list.size
        loadModel(context, nextIdx)
    }

    fun previousModel(context: Context) {
        val list = _state.value.playlist
        if (list.size <= 1) return
        val prevIdx = (_state.value.currentIndex - 1 + list.size) % list.size
        loadModel(context, prevIdx)
    }

    private fun resolveDisplayName(context: Context, target: Uri): String {
        if (target.scheme == "file") {
            return target.path?.let { File(it).name } ?: target.name ?: "Model"
        }
        runCatching {
            context.contentResolver.query(target, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) return c.getString(idx) ?: "Model"
                    }
                }
        }
        return target.name ?: target.lastPathSegment ?: "Model"
    }

    private fun materializeLocalFile(context: Context, target: Uri, displayName: String): File? {
        if (target.scheme == "file" || target.scheme == null) {
            return target.path?.let { File(it) }?.takeIf { it.isFile }
        }
        val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val cacheDir = File(context.cacheDir, "model3d_cache").apply { mkdirs() }
        val outFile = File(cacheDir, "${id}_$safeName")
        context.contentResolver.openInputStream(target)?.use { input ->
            FileOutputStream(outFile).use { output ->
                input.copyTo(output)
            }
        }
        return outFile.takeIf { it.isFile && it.length() > 0L }
    }

    override fun onClose() {
        loadJob?.cancel()
        scope.cancel()
        _loadedPayload.value = null
    }
}
