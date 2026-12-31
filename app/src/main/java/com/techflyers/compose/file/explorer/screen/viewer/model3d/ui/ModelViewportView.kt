package com.techflyers.compose.file.explorer.screen.viewer.model3d.ui

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.opengl.Matrix
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceView
import android.view.ViewConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.SwapChain
import com.google.android.filament.Texture
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.utils.GestureDetector
import com.google.android.filament.utils.IBLPrefilterContext
import com.google.android.filament.utils.Manipulator
import com.techflyers.compose.file.explorer.screen.viewer.model3d.ModelViewerInstance
import com.techflyers.compose.file.explorer.screen.viewer.model3d.loader.LoadedModelPayload
import com.techflyers.compose.file.explorer.screen.viewer.model3d.loader.ModelToGlbConverter
import com.techflyers.compose.file.explorer.screen.viewer.model3d.model.BackdropPreset
import com.techflyers.compose.file.explorer.screen.viewer.model3d.model.CameraPreset
import com.techflyers.compose.file.explorer.screen.viewer.model3d.model.ModelViewerState
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Edge-to-edge Google Filament 3D PBR Viewport supporting orbit/pan/zoom, auto-rotate,
 * gyroscope tilt-to-orbit, studio IBL lighting, ground grid, shadows, and glTF animations.
 */
@Composable
fun ModelViewportView(
    state: ModelViewerState,
    payload: LoadedModelPayload?,
    instance: ModelViewerInstance,
    onSurfaceViewReady: (SurfaceView) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val controller = remember {
        FilamentViewportController(
            context = context,
            onTapViewport = { instance.toggleChrome() },
            onDoubleTapViewport = { instance.selectPreset(CameraPreset.FIT_ISO) },
            onMetadataReady = { verts, tris, meshes, anims, animDur, variants ->
                instance.onSceneMetadataReady(verts, tris, meshes, anims, animDur, variants)
            },
            onAnimationTick = { sec ->
                instance.updateAnimationProgress(sec)
            }
        )
    }

    LaunchedEffect(payload) {
        controller.loadPayload(payload)
    }

    LaunchedEffect(
        state.backdropPreset,
        state.iblIntensity,
        state.lightAngleDeg,
        state.showGrid,
        state.showShadows,
        state.unitScale,
        state.selectedVariantIndex,
        state.selectedAnimationIndex,
        state.isAnimationPlaying,
        state.isAnimationLooping,
        state.playbackSpeed,
        state.autoRotate,
        state.gyroEnabled
    ) {
        controller.applyVisualState(state)
    }

    LaunchedEffect(state.cameraResetToken) {
        if (state.cameraResetToken > 0) {
            controller.resetCamera(state.activeCameraPreset)
        }
    }

    LaunchedEffect(state.animationCurrentSec, state.isAnimationPlaying) {
        if (!state.isAnimationPlaying) {
            controller.seekAnimation(state.animationCurrentSec)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(controller, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> controller.resumeLoop()
                Lifecycle.Event.ON_PAUSE -> controller.pauseLoop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.destroy()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            controller.createSurfaceView(ctx).also(onSurfaceViewReady)
        }
    )
}

private class FilamentViewportController(
    private val context: Context,
    private val onTapViewport: () -> Unit,
    private val onDoubleTapViewport: () -> Unit,
    private val onMetadataReady: (
        verts: Int,
        tris: Int,
        meshes: Int,
        animNames: List<String>,
        animDurationSec: Float,
        variants: List<String>
    ) -> Unit,
    private val onAnimationTick: (Float) -> Unit
) {
    private val engine: Engine = Engine.create()
    private val renderer: Renderer = engine.createRenderer()
    private val scene: Scene = engine.createScene()
    private val view: View = engine.createView()
    private val cameraEntity: Int = EntityManager.get().create()
    private val camera: Camera = engine.createCamera(cameraEntity)
    private val materialProvider = UbershaderProvider(engine)
    private val assetLoader = AssetLoader(engine, materialProvider, EntityManager.get())
    private val resourceLoader = ResourceLoader(engine, true)

    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private var swapChain: SwapChain? = null
    private var surfaceView: SurfaceView? = null

    private var manipulator: Manipulator? = null
    private var gestureDetector: GestureDetector? = null

    private var modelAsset: FilamentAsset? = null
    private var gridAsset: FilamentAsset? = null
    private var isGridAttached = false

    private var indirectLight: IndirectLight? = null
    private var reflectionsTex: Texture? = null
    private var equirectTex: Texture? = null
    private var keyLightEntity: Int = 0
    private var rimLightEntity: Int = 0

    private var lastFrameNanos: Long = 0L
    private var animTimeSec: Float = 0f
    private var currentState: ModelViewerState = ModelViewerState()
    private var normalizedBoundsCenter = floatArrayOf(0f, 0f, 0f)
    private var normalizedBaseScale = 1f
    private var viewportWidth = 1080
    private var viewportHeight = 1920

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private var gyroSensorRegistered = false
    private var lastGyroYaw = Float.NaN
    private var lastGyroPitch = Float.NaN

    private val gyroListener = object : SensorEventListener {
        private val rotMatrix = FloatArray(9)
        private val orientAngles = FloatArray(3)

        override fun onSensorChanged(event: SensorEvent) {
            if (!currentState.gyroEnabled) return
            SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
            SensorManager.getOrientation(rotMatrix, orientAngles)
            val yaw = orientAngles[0]
            val pitch = orientAngles[1]
            if (!lastGyroYaw.isNaN() && !lastGyroPitch.isNaN()) {
                var dYaw = yaw - lastGyroYaw
                if (dYaw > Math.PI) dYaw -= (2 * Math.PI).toFloat()
                if (dYaw < -Math.PI) dYaw += (2 * Math.PI).toFloat()
                val dPitch = pitch - lastGyroPitch
                val m = manipulator
                if (m != null) {
                    val scalePx = 140f
                    m.grabBegin(viewportWidth / 2, viewportHeight / 2, false)
                    m.grabUpdate(
                        (viewportWidth / 2f + dYaw * scalePx).toInt(),
                        (viewportHeight / 2f + dPitch * scalePx).toInt()
                    )
                    m.grabEnd()
                    requestRender()
                }
            }
            lastGyroYaw = yaw
            lastGyroPitch = pitch
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private val choreographer = Choreographer.getInstance()
    private var isRunning = false
    private var isPaused = false
    private var isDestroyed = false
    private var needsRender = true
    private var lastInteractionUptimeMs = 0L
    private val lastEye = DoubleArray(3) { Double.NaN }
    private val lastTarget = DoubleArray(3) { Double.NaN }

    private fun requestRender(markInteraction: Boolean = false) {
        needsRender = true
        if (markInteraction) {
            lastInteractionUptimeMs = SystemClock.uptimeMillis()
        }
        if (!isDestroyed && !isPaused) {
            startLoop()
        }
    }

    fun pauseLoop() {
        isPaused = true
        isRunning = false
        choreographer.removeFrameCallback(frameCallback)
        lastFrameNanos = 0L
    }

    fun resumeLoop() {
        if (isDestroyed) return
        isPaused = false
        requestRender()
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        private val eye = DoubleArray(3)
        private val target = DoubleArray(3)
        private val up = DoubleArray(3)
        private var uiAnimCounter = 0

        override fun doFrame(frameTimeNanos: Long) {
            if (isDestroyed || !isRunning || isPaused) return

            val dt = if (lastFrameNanos == 0L) 0.016f else {
                ((frameTimeNanos - lastFrameNanos) / 1_000_000_000.0f).coerceIn(0f, 0.1f)
            }
            lastFrameNanos = frameTimeNanos

            val isAnimating = modelAsset?.let {
                it.instance.animator.animationCount > 0 && currentState.isAnimationPlaying
            } == true
            val isContinuous = currentState.autoRotate || currentState.gyroEnabled || isAnimating
            val isSettling = (SystemClock.uptimeMillis() - lastInteractionUptimeMs) < 900L

            if (currentState.autoRotate && viewportWidth > 0) {
                manipulator?.let { m ->
                    m.grabBegin(viewportWidth / 2, viewportHeight / 2, false)
                    m.grabUpdate(viewportWidth / 2 + max(1, (dt * 140f).toInt()), viewportHeight / 2)
                    m.grabEnd()
                }
            }

            manipulator?.update(dt)

            modelAsset?.let { asset ->
                val inst = asset.instance
                val animator = inst.animator
                val animCount = animator.animationCount
                if (animCount > 0 && currentState.isAnimationPlaying) {
                    val safeIdx = currentState.selectedAnimationIndex.coerceIn(0, animCount - 1)
                    val dur = animator.getAnimationDuration(safeIdx).coerceAtLeast(0.001f)
                    animTimeSec += dt * currentState.playbackSpeed
                    if (animTimeSec > dur) {
                        animTimeSec = if (currentState.isAnimationLooping) animTimeSec % dur else dur
                    }
                    animator.applyAnimation(safeIdx, animTimeSec)
                    animator.updateBoneMatrices()
                    if (++uiAnimCounter % 4 == 0) {
                        onAnimationTick(animTimeSec)
                    }
                }
            }

            val sc = if (uiHelper.isReadyToRender) swapChain else null
            var rendered = false
            var cameraMoved = false
            if (sc != null) {
                manipulator?.getLookAt(eye, target, up)
                cameraMoved = !lastEye[0].isFinite() ||
                    kotlin.math.abs(eye[0] - lastEye[0]) > 1e-4 ||
                    kotlin.math.abs(eye[1] - lastEye[1]) > 1e-4 ||
                    kotlin.math.abs(eye[2] - lastEye[2]) > 1e-4 ||
                    kotlin.math.abs(target[0] - lastTarget[0]) > 1e-4 ||
                    kotlin.math.abs(target[1] - lastTarget[1]) > 1e-4 ||
                    kotlin.math.abs(target[2] - lastTarget[2]) > 1e-4
                if (needsRender || isContinuous || cameraMoved) {
                    camera.lookAt(
                        eye[0], eye[1], eye[2],
                        target[0], target[1], target[2],
                        up[0], up[1], up[2]
                    )
                    if (renderer.beginFrame(sc, frameTimeNanos)) {
                        renderer.render(view)
                        renderer.endFrame()
                        rendered = true
                        needsRender = false
                        lastEye[0] = eye[0]; lastEye[1] = eye[1]; lastEye[2] = eye[2]
                        lastTarget[0] = target[0]; lastTarget[1] = target[1]; lastTarget[2] = target[2]
                    }
                }
            }

            if (isContinuous || isSettling || needsRender || cameraMoved || (sc == null && !isPaused)) {
                choreographer.postFrameCallback(this)
            } else {
                isRunning = false
                lastFrameNanos = 0L
            }
            if (!rendered && sc != null && isSettling) {
                // Keep polling briefly only until touch inertia settles.
            }
        }
    }

    init {
        view.scene = scene
        view.camera = camera
        view.antiAliasing = View.AntiAliasing.FXAA
        view.isPostProcessingEnabled = true

        setupStudioLighting()
        setupStudioGrid()
        rebuildManipulator(CameraPreset.FIT_ISO)

        uiHelper.setRenderCallback(object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                swapChain?.let { engine.destroySwapChain(it) }
                swapChain = engine.createSwapChain(surface)
                requestRender()
            }

            override fun onDetachedFromSurface() {
                swapChain?.let {
                    engine.destroySwapChain(it)
                    engine.flushAndWait()
                }
                swapChain = null
            }

            override fun onResized(width: Int, height: Int) {
                if (width <= 0 || height <= 0) return
                viewportWidth = width
                viewportHeight = height
                view.viewport = Viewport(0, 0, width, height)
                manipulator?.setViewport(width, height)
                val aspect = width.toDouble() / height.toDouble()
                camera.setProjection(45.0, aspect, 0.05, 100.0, Camera.Fov.VERTICAL)
                requestRender()
            }
        })
    }

    @SuppressLint("ClickableViewAccessibility")
    fun createSurfaceView(ctx: Context): SurfaceView {
        val sv = SurfaceView(ctx)
        surfaceView = sv
        uiHelper.attachTo(sv)

        var downX = 0f
        var downY = 0f
        var downTimeMs = 0L
        var lastTapTimeMs = 0L
        var moved = false
        val touchSlop = ViewConfiguration.get(ctx).scaledTouchSlop

        sv.setOnTouchListener { _, event ->
            requestRender(markInteraction = true)
            gestureDetector?.onTouchEvent(event)
            if (event.pointerCount == 1) {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        downTimeMs = event.eventTime
                        moved = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.x - downX
                        val dy = event.y - downY
                        if (dx * dx + dy * dy > touchSlop * touchSlop) {
                            moved = true
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved && event.eventTime - downTimeMs < 250L) {
                            if (event.eventTime - lastTapTimeMs < 300L) {
                                onDoubleTapViewport()
                                lastTapTimeMs = 0L
                            } else {
                                lastTapTimeMs = event.eventTime
                                onTapViewport()
                            }
                        }
                    }
                }
            } else {
                moved = true
            }
            true
        }

        startLoop()
        return sv
    }

    fun loadPayload(payload: LoadedModelPayload?) {
        destroyModelAsset()
        if (payload == null) return

        val asset = assetLoader.createAsset(payload.buffer) ?: return
        modelAsset = asset

        if (payload.isDirectGltfAsset) {
            if (payload.externalResources.isNotEmpty()) {
                for ((uri, buf) in payload.externalResources) {
                    buf.position(0)
                    resourceLoader.addResourceData(uri, buf)
                }
            } else if (payload.baseDirectory != null) {
                // Only used if caller passed a payload without preloaded resources.
                val baseDir = payload.baseDirectory
                for (uri in asset.resourceUris) {
                    val decoded = Uri.decode(uri)
                    val resFile = resolveSafeChildFile(baseDir, decoded)
                    if (resFile != null && resFile.isFile) {
                        val bb = com.techflyers.compose.file.explorer.screen.viewer.model3d.loader.ModelParsers
                            .readFileToDirectBuffer(resFile)
                        resourceLoader.addResourceData(uri, bb)
                    }
                }
            }
        }
        resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        scene.addEntities(asset.entities)

        computeNormalizationParams(asset)
        applyModelTransform(asset)

        val inst = asset.instance
        val animator = inst.animator
        val animNames = (0 until animator.animationCount).map { i ->
            animator.getAnimationName(i).ifBlank { "Animation ${i + 1}" }
        }
        val firstAnimDur = if (animator.animationCount > 0) animator.getAnimationDuration(0) else 0f
        val variants = inst.materialVariantNames.toList()

        val renderables = asset.renderableEntities
        val triFallback = payload.stats.triangleCount
        val vertFallback = payload.stats.vertexCount

        animTimeSec = 0f
        onMetadataReady(
            vertFallback,
            triFallback,
            renderables.size,
            animNames,
            firstAnimDur,
            variants
        )
        requestRender()
    }

    fun applyVisualState(state: ModelViewerState) {
        currentState = state

        val clearOpts = Renderer.ClearOptions().apply {
            clear = true
            val c = state.backdropPreset.clearRgb
            setClearColor(c[0], c[1], c[2], c[3])
        }
        renderer.clearOptions = clearOpts

        indirectLight?.intensity = state.iblIntensity
        updateLights(state.lightAngleDeg, state.showShadows)

        val grid = gridAsset
        if (grid != null) {
            if (state.showGrid && !isGridAttached) {
                scene.addEntities(grid.entities)
                isGridAttached = true
            } else if (!state.showGrid && isGridAttached) {
                scene.removeEntities(grid.entities)
                isGridAttached = false
            }
        }

        modelAsset?.let { asset ->
            applyModelTransform(asset)
            val inst = asset.instance
            val variantCount = inst.materialVariantNames.size
            if (variantCount > 0 && state.selectedVariantIndex in 0 until variantCount) {
                inst.applyMaterialVariant(state.selectedVariantIndex)
            }
        }

        updateGyroRegistration(state.gyroEnabled)
        requestRender()
    }

    fun seekAnimation(sec: Float) {
        animTimeSec = sec
        val asset = modelAsset ?: return
        val animator = asset.instance.animator
        if (animator.animationCount > 0) {
            val idx = currentState.selectedAnimationIndex.coerceIn(0, animator.animationCount - 1)
            animator.applyAnimation(idx, sec)
            animator.updateBoneMatrices()
            requestRender()
        }
    }

    fun resetCamera(preset: CameraPreset) {
        rebuildManipulator(preset)
        requestRender()
    }

    private fun rebuildManipulator(preset: CameraPreset) {
        val m = Manipulator.Builder()
            .targetPosition(0f, 0.55f, 0f)
            .upVector(0f, 1f, 0f)
            .orbitHomePosition(preset.eyeX, preset.eyeY, preset.eyeZ)
            .fovDirection(Manipulator.Fov.VERTICAL)
            .fovDegrees(45f)
            .viewport(viewportWidth.coerceAtLeast(1), viewportHeight.coerceAtLeast(1))
            .build(Manipulator.Mode.ORBIT)
        manipulator = m
        surfaceView?.let { sv ->
            gestureDetector = GestureDetector(sv, m)
        }
    }

    private fun setupStudioLighting() {
        // 3-band Spherical Harmonics studio softbox ambient irradiance (27 floats).
        val studioSh = floatArrayOf(
            0.95f, 0.96f, 1.00f,
            0.22f, 0.24f, 0.28f,
            0.12f, 0.14f, 0.18f,
            -0.08f, -0.07f, -0.05f,
            0.05f, 0.05f, 0.06f,
            -0.04f, -0.04f, -0.03f,
            0.10f, 0.10f, 0.11f,
            0.04f, 0.04f, 0.04f,
            -0.06f, -0.06f, -0.05f
        )

        val refl = runCatching { buildProceduralReflectionCubemap() }.getOrNull()
        reflectionsTex = refl
        val iblBuilder = IndirectLight.Builder()
            .irradiance(3, studioSh)
            .intensity(currentState.iblIntensity)
        if (refl != null) {
            iblBuilder.reflections(refl)
        }
        indirectLight = iblBuilder.build(engine)
        scene.indirectLight = indirectLight

        keyLightEntity = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(1.0f, 0.98f, 0.95f)
            .intensity(95_000f)
            .direction(-0.6f, -0.85f, -0.55f)
            .castShadows(true)
            .build(engine, keyLightEntity)
        scene.addEntity(keyLightEntity)

        rimLightEntity = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(0.76f, 0.85f, 1.0f)
            .intensity(38_000f)
            .direction(0.65f, 0.3f, 0.7f)
            .castShadows(false)
            .build(engine, rimLightEntity)
        scene.addEntity(rimLightEntity)
    }

    private fun buildProceduralReflectionCubemap(): Texture? {
        if (!Texture.isTextureFormatSupported(engine, Texture.InternalFormat.RGBA8) ||
            !Texture.isTextureFormatMipmappable(engine, Texture.InternalFormat.RGBA8)
        ) {
            return null
        }

        val w = 128
        val h = 64
        val mipLevels = (31 - Integer.numberOfLeadingZeros(max(w, h))) + 1
        val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (y in 0 until h) {
            val v = y.toFloat() / (h - 1)
            for (x in 0 until w) {
                val u = x.toFloat() / (w - 1)
                val softbox = if (v in 0.12f..0.38f && (u in 0.18f..0.36f || u in 0.65f..0.82f)) 1.0f else 0.0f
                val sky = (1f - v).coerceIn(0f, 1f)
                val r = ((0.18f + 0.45f * sky + 0.37f * softbox) * 255f).toInt().coerceIn(0, 255)
                val g = ((0.20f + 0.48f * sky + 0.32f * softbox) * 255f).toInt().coerceIn(0, 255)
                val b = ((0.24f + 0.52f * sky + 0.24f * softbox) * 255f).toInt().coerceIn(0, 255)
                buf.put(r.toByte())
                buf.put(g.toByte())
                buf.put(b.toByte())
                buf.put(255.toByte())
            }
        }
        buf.flip()

        val eq = Texture.Builder()
            .width(w)
            .height(h)
            .levels(mipLevels)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(Texture.InternalFormat.RGBA8)
            .usage(Texture.Usage.DEFAULT or Texture.Usage.GEN_MIPMAPPABLE)
            .build(engine)
        eq.setImage(engine, 0, Texture.PixelBufferDescriptor(buf, Texture.Format.RGBA, Texture.Type.UBYTE))
        equirectTex = eq

        val prefilter = IBLPrefilterContext(engine)
        val eqToCube = IBLPrefilterContext.EquirectangularToCubemap(prefilter)
        val specFilter = IBLPrefilterContext.SpecularFilter(prefilter)
        val cube = eqToCube.run(eq)
        val spec = specFilter.run(cube)
        eqToCube.destroy()
        specFilter.destroy()
        prefilter.destroy()
        engine.destroyTexture(cube)
        engine.destroyTexture(eq)
        equirectTex = null
        return spec
    }

    private fun updateLights(angleDeg: Float, castShadows: Boolean) {
        val rad = Math.toRadians(angleDeg.toDouble())
        val lm = engine.lightManager
        if (keyLightEntity != 0 && lm.hasComponent(keyLightEntity)) {
            val inst = lm.getInstance(keyLightEntity)
            lm.setDirection(inst, (-cos(rad)).toFloat(), -0.85f, (-sin(rad)).toFloat())
            lm.setShadowCaster(inst, castShadows)
        }
        if (rimLightEntity != 0 && lm.hasComponent(rimLightEntity)) {
            val inst = lm.getInstance(rimLightEntity)
            lm.setDirection(inst, cos(rad).toFloat(), 0.28f, sin(rad).toFloat())
        }
    }

    private fun setupStudioGrid() {
        val gridBuf = ModelToGlbConverter.createStudioGridGlb()
        val asset = assetLoader.createAsset(gridBuf) ?: return
        resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        gridAsset = asset
        if (currentState.showGrid) {
            scene.addEntities(asset.entities)
            isGridAttached = true
        }
    }

    private fun computeNormalizationParams(asset: FilamentAsset) {
        val box = asset.boundingBox
        val half = box.halfExtent
        val maxDim = max(max(half[0], half[1]), half[2]) * 2f
        normalizedBaseScale = if (maxDim > 1e-5f) 1.6f / maxDim else 1f
        normalizedBoundsCenter = box.center
    }

    private fun applyModelTransform(asset: FilamentAsset) {
        val tm = engine.transformManager
        val root = asset.root
        val inst = tm.getInstance(root)
        if (inst == 0) return
        val s = normalizedBaseScale * currentState.unitScale.multiplier
        val box = asset.boundingBox
        val cx = normalizedBoundsCenter[0]
        val minY = box.center[1] - box.halfExtent[1]
        val cz = normalizedBoundsCenter[2]

        val mat = FloatArray(16)
        Matrix.setIdentityM(mat, 0)
        Matrix.translateM(mat, 0, -cx * s, -minY * s, -cz * s)
        Matrix.scaleM(mat, 0, s, s, s)
        tm.setTransform(inst, mat)
    }

    private fun updateGyroRegistration(enable: Boolean) {
        if (enable == gyroSensorRegistered) return
        val sm = sensorManager ?: return
        if (enable) {
            val sensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
                ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
                ?: return
            lastGyroYaw = Float.NaN
            lastGyroPitch = Float.NaN
            sm.registerListener(gyroListener, sensor, SensorManager.SENSOR_DELAY_GAME)
            gyroSensorRegistered = true
        } else {
            sm.unregisterListener(gyroListener)
            gyroSensorRegistered = false
        }
    }

    private fun resolveSafeChildFile(baseDir: File, relativePath: String): File? {
        val candidate = File(baseDir, relativePath)
        val canonicalBase = baseDir.canonicalFile
        val canonicalTarget = candidate.canonicalFile
        return if (canonicalTarget.path.startsWith(canonicalBase.path + File.separator)) canonicalTarget else null
    }

    private fun startLoop() {
        if (!isRunning) {
            isRunning = true
            choreographer.postFrameCallback(frameCallback)
        }
    }

    private fun destroyModelAsset() {
        modelAsset?.let { asset ->
            scene.removeEntities(asset.entities)
            assetLoader.destroyAsset(asset)
        }
        modelAsset = null
    }

    fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        isRunning = false
        choreographer.removeFrameCallback(frameCallback)
        updateGyroRegistration(false)
        uiHelper.detach()

        destroyModelAsset()
        gridAsset?.let { grid ->
            scene.removeEntities(grid.entities)
            assetLoader.destroyAsset(grid)
        }
        gridAsset = null

        resourceLoader.evictResourceData()
        resourceLoader.destroy()
        assetLoader.destroy()
        materialProvider.destroyMaterials()
        materialProvider.destroy()

        if (keyLightEntity != 0) {
            scene.remove(keyLightEntity)
            engine.destroyEntity(keyLightEntity)
            EntityManager.get().destroy(keyLightEntity)
        }
        if (rimLightEntity != 0) {
            scene.remove(rimLightEntity)
            engine.destroyEntity(rimLightEntity)
            EntityManager.get().destroy(rimLightEntity)
        }
        indirectLight?.let { engine.destroyIndirectLight(it) }
        reflectionsTex?.let { engine.destroyTexture(it) }
        equirectTex?.let { engine.destroyTexture(it) }

        swapChain?.let { engine.destroySwapChain(it) }
        engine.destroyRenderer(renderer)
        engine.destroyView(view)
        engine.destroyScene(scene)
        engine.destroyCameraComponent(cameraEntity)
        EntityManager.get().destroy(cameraEntity)
        engine.destroy()
    }
}
