package com.techflyers.compose.file.explorer.screen.viewer.video.editor.engine

import android.content.Context
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.ColorGradingConfig
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.CropBounds
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.StylizedEffectConfig
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.VideoClip
import com.techflyers.compose.file.explorer.screen.viewer.video.editor.model.VideoFilterPreset
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Immutable snapshot of color, stylized FX, and optional geometry parameters
 * consumed atomically per-frame by [GlColorAndFxShaderProgram].
 */
data class LivePreviewRenderParams(
    val colorGrading: ColorGradingConfig = ColorGradingConfig(),
    val filterPreset: VideoFilterPreset = VideoFilterPreset.NONE,
    val filterIntensity: Float = 1f,
    val stylizedEffect: StylizedEffectConfig = StylizedEffectConfig(),
    val cropBounds: CropBounds = CropBounds(),
    val rotationDegrees: Int = 0,
    val straightenDegrees: Float = 0f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val applyGeometry: Boolean = false
) {
    companion object {
        fun fromClip(clip: VideoClip, applyGeometry: Boolean = true): LivePreviewRenderParams =
            LivePreviewRenderParams(
                colorGrading = clip.colorGrading,
                filterPreset = clip.filterPreset,
                filterIntensity = clip.filterIntensity,
                stylizedEffect = clip.stylizedEffect,
                cropBounds = clip.cropBounds,
                rotationDegrees = clip.rotationDegrees,
                straightenDegrees = clip.straightenDegrees,
                flipHorizontal = clip.flipHorizontal,
                flipVertical = clip.flipVertical,
                applyGeometry = applyGeometry
            )
    }
}

data class TransformedFrameGeometry(
    val cropLeft: Float,
    val cropRight: Float,
    val cropTop: Float,
    val cropBottom: Float,
    val cropPixelWidth: Int,
    val cropPixelHeight: Int,
    val outputWidth: Int,
    val outputHeight: Int,
    val totalRotationDegrees: Float,
    val flipX: Float,
    val flipY: Float
)

/**
 * Computes post-crop and post-rotation output dimensions matching Media3 Crop +
 * ScaleAndRotateTransformation ordering used in export.
 */
fun computeTransformedFrameGeometry(
    inputWidth: Int,
    inputHeight: Int,
    params: LivePreviewRenderParams
): TransformedFrameGeometry {
    val safeW = inputWidth.coerceAtLeast(1)
    val safeH = inputHeight.coerceAtLeast(1)
    if (!params.applyGeometry) {
        return TransformedFrameGeometry(
            cropLeft = 0f,
            cropRight = 1f,
            cropTop = 0f,
            cropBottom = 1f,
            cropPixelWidth = safeW,
            cropPixelHeight = safeH,
            outputWidth = safeW,
            outputHeight = safeH,
            totalRotationDegrees = 0f,
            flipX = 1f,
            flipY = 1f
        )
    }

    val left = params.cropBounds.left.coerceIn(0f, 0.95f)
    val right = params.cropBounds.right.coerceIn(left + 0.05f, 1f)
    val top = params.cropBounds.top.coerceIn(0f, 0.95f)
    val bottom = params.cropBounds.bottom.coerceIn(top + 0.05f, 1f)

    val cropW = (safeW * (right - left)).roundToInt().coerceAtLeast(1)
    val cropH = (safeH * (bottom - top)).roundToInt().coerceAtLeast(1)

    val totalRotation = -(params.rotationDegrees + params.straightenDegrees)
    val normalizedAngle = ((totalRotation % 360f) + 360f) % 360f
    val (outW, outH) = if (abs(normalizedAngle) < 0.001f || abs(normalizedAngle - 360f) < 0.001f) {
        cropW to cropH
    } else if (abs(normalizedAngle - 90f) < 0.001f || abs(normalizedAngle - 270f) < 0.001f) {
        cropH to cropW
    } else if (abs(normalizedAngle - 180f) < 0.001f) {
        cropW to cropH
    } else {
        val rad = Math.toRadians(totalRotation.toDouble())
        val cosA = abs(cos(rad))
        val sinA = abs(sin(rad))
        Pair(
            (cropW * cosA + cropH * sinA).roundToInt().coerceAtLeast(1),
            (cropW * sinA + cropH * cosA).roundToInt().coerceAtLeast(1)
        )
    }

    return TransformedFrameGeometry(
        cropLeft = left,
        cropRight = right,
        cropTop = top,
        cropBottom = bottom,
        cropPixelWidth = cropW,
        cropPixelHeight = cropH,
        outputWidth = outW,
        outputHeight = outH,
        totalRotationDegrees = totalRotation,
        flipX = if (params.flipHorizontal) -1f else 1f,
        flipY = if (params.flipVertical) -1f else 1f
    )
}

/**
 * Single-pass GPU OpenGL ES 2.0/3.0 uber-shader for Media3 offline export.
 * Static parameters so [isNoOp] allows skipping the shader pass when no color/FX edits exist.
 */
@OptIn(UnstableApi::class)
class GlColorAndFxEffect(
    val colorGrading: ColorGradingConfig,
    val filterPreset: VideoFilterPreset,
    val filterIntensity: Float,
    val stylizedEffect: StylizedEffectConfig
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        val staticParams = LivePreviewRenderParams(
            colorGrading = colorGrading,
            filterPreset = filterPreset,
            filterIntensity = filterIntensity,
            stylizedEffect = stylizedEffect,
            applyGeometry = false
        )
        return GlColorAndFxShaderProgram(
            useHdr = useHdr,
            dynamicPreview = false,
            paramsProvider = { staticParams }
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return colorGrading.isIdentity &&
            (filterPreset == VideoFilterPreset.NONE || filterIntensity <= 0.001f) &&
            stylizedEffect.isIdentity
    }
}

/**
 * Persistent single-instance GPU effect for live ExoPlayer preview.
 * Attached once before playback preparation and reads lock-free [paramsProvider]
 * on each frame draw (or cached-frame redraw while paused), avoiding
 * `exoPlayer.setVideoEffects(...)` mid-playback stream re-registration deadlocks.
 */
@OptIn(UnstableApi::class)
class LivePreviewGlEffect(
    private val paramsProvider: () -> LivePreviewRenderParams
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return GlColorAndFxShaderProgram(
            useHdr = useHdr,
            dynamicPreview = true,
            paramsProvider = paramsProvider
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false

    override fun equals(other: Any?): Boolean = this === other

    override fun hashCode(): Int = System.identityHashCode(this)
}

@OptIn(UnstableApi::class)
private class GlColorAndFxShaderProgram(
    useHdr: Boolean,
    private val dynamicPreview: Boolean,
    private val paramsProvider: () -> LivePreviewRenderParams
) : BaseGlShaderProgram(useHdr, /* texturePoolCapacity= */ 2) {

    private var glProgram: GlProgram? = null
    private var texWidth: Int = 1
    private var texHeight: Int = 1

    init {
        try {
            glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER).apply {
                setBufferAttribute(
                    "aFramePosition",
                    GlUtil.getNormalizedCoordinateBounds(),
                    GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
                )
            }
        } catch (e: Exception) {
            throw VideoFrameProcessingException("Failed to compile video FX shader", e)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        texWidth = inputWidth.coerceAtLeast(1)
        texHeight = inputHeight.coerceAtLeast(1)
        if (dynamicPreview) {
            // Keep FBO aspect equal to decoded input so PlayerView never stretches rotated/cropped frames.
            return Size(texWidth, texHeight)
        }
        val geometry = computeTransformedFrameGeometry(texWidth, texHeight, paramsProvider())
        return Size(geometry.outputWidth, geometry.outputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val program = glProgram ?: return
        val params = paramsProvider()
        val geo = computeTransformedFrameGeometry(texWidth, texHeight, params)
        val colorGrading = params.colorGrading
        val stylizedEffect = params.stylizedEffect
        val rad = Math.toRadians(geo.totalRotationDegrees.toDouble())
        val fitScale = if (dynamicPreview) {
            minOf(
                texWidth.toFloat() / geo.outputWidth.toFloat(),
                texHeight.toFloat() / geo.outputHeight.toFloat()
            ).coerceAtLeast(1e-4f)
        } else {
            1f
        }
        val canvasHalfW = if (dynamicPreview) (texWidth * 0.5f) / fitScale else geo.outputWidth * 0.5f
        val canvasHalfH = if (dynamicPreview) (texHeight * 0.5f) / fitScale else geo.outputHeight * 0.5f
        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatsUniform("uTexelSize", floatArrayOf(1f / texWidth, 1f / texHeight))
            program.setFloatUniform("uTime", ((presentationTimeUs / 1_000_000.0) % 1000.0).toFloat())

            // Geometry transform uniforms (identity when applyGeometry == false)
            val uMin = geo.cropLeft
            val uMax = geo.cropRight
            val vMin = 1f - geo.cropBottom
            val vMax = 1f - geo.cropTop
            program.setFloatsUniform("uCropRect", floatArrayOf(uMin, vMin, uMax, vMax))
            program.setFloatsUniform("uOutputHalfSize", floatArrayOf(canvasHalfW, canvasHalfH))
            program.setFloatsUniform(
                "uOutputSize",
                floatArrayOf(geo.outputWidth.toFloat(), geo.outputHeight.toFloat())
            )
            program.setFloatsUniform(
                "uCropSize",
                floatArrayOf(geo.cropPixelWidth.toFloat(), geo.cropPixelHeight.toFloat())
            )
            program.setFloatsUniform(
                "uRotCosSin",
                floatArrayOf(cos(rad).toFloat(), sin(rad).toFloat())
            )
            program.setFloatsUniform("uFlip", floatArrayOf(geo.flipX, geo.flipY))

            // Color grading uniforms
            program.setFloatUniform("uExposure", colorGrading.exposure)
            program.setFloatUniform("uBrightness", colorGrading.brightness)
            program.setFloatUniform("uContrast", colorGrading.contrast)
            program.setFloatUniform("uSaturation", colorGrading.saturation)
            program.setFloatUniform("uTemperature", colorGrading.temperature)
            program.setFloatUniform("uTint", colorGrading.tint)
            program.setFloatUniform("uHighlights", colorGrading.highlights)
            program.setFloatUniform("uShadows", colorGrading.shadows)
            program.setFloatUniform("uVibrance", colorGrading.vibrance)
            program.setFloatUniform("uSharpen", colorGrading.sharpen)
            program.setFloatUniform("uVignette", colorGrading.vignette)

            // Filter preset uniforms
            program.setIntUniform("uFilterId", params.filterPreset.ordinal)
            program.setFloatUniform("uFilterIntensity", params.filterIntensity.coerceIn(0f, 1f))

            // Stylized FX uniforms
            program.setFloatUniform("uGlitch", stylizedEffect.glitchIntensity)
            program.setFloatUniform("uPixelate", stylizedEffect.pixelateAmount)
            program.setFloatUniform("uBlur", stylizedEffect.blurRadius)
            program.setFloatUniform("uEdge", stylizedEffect.edgeDetectAmount)
            program.setFloatUniform("uGrain", stylizedEffect.filmGrain)
            program.setIntUniform("uInvert", if (stylizedEffect.invertColors) 1 else 0)

            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            glProgram?.delete()
        } catch (_: Exception) {
        }
        glProgram = null
    }

    companion object {
        private const val VERTEX_SHADER = """
            #version 100
            precision highp float;
            attribute vec4 aFramePosition;
            uniform vec4 uCropRect;
            uniform vec2 uOutputHalfSize;
            uniform vec2 uOutputSize;
            uniform vec2 uCropSize;
            uniform vec2 uRotCosSin;
            uniform vec2 uFlip;
            varying vec2 vTexSamplingCoord;
            varying vec2 vCropUv;
            varying vec2 vOutUv;
            varying vec2 vFrameUv;
            void main() {
                gl_Position = aFramePosition;
                vFrameUv = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
                vec2 pOut = aFramePosition.xy * uOutputHalfSize;
                vOutUv = pOut / uOutputSize + vec2(0.5);
                vec2 pScaled = vec2(
                    pOut.x * uRotCosSin.x + pOut.y * uRotCosSin.y,
                    -pOut.x * uRotCosSin.y + pOut.y * uRotCosSin.x
                );
                vec2 pCrop = pScaled * uFlip;
                vCropUv = pCrop / uCropSize + vec2(0.5);
                vTexSamplingCoord = vec2(
                    mix(uCropRect.x, uCropRect.z, vCropUv.x),
                    mix(uCropRect.y, uCropRect.w, vCropUv.y)
                );
            }
        """

        private const val FRAGMENT_SHADER = """
            #version 100
            precision highp float;
            uniform sampler2D uTexSampler;
            uniform vec2 uTexelSize;
            uniform vec4 uCropRect;
            uniform float uTime;

            uniform float uExposure;
            uniform float uBrightness;
            uniform float uContrast;
            uniform float uSaturation;
            uniform float uTemperature;
            uniform float uTint;
            uniform float uHighlights;
            uniform float uShadows;
            uniform float uVibrance;
            uniform float uSharpen;
            uniform float uVignette;

            uniform int uFilterId;
            uniform float uFilterIntensity;

            uniform float uGlitch;
            uniform float uPixelate;
            uniform float uBlur;
            uniform float uEdge;
            uniform float uGrain;
            uniform int uInvert;

            varying vec2 vTexSamplingCoord;
            varying vec2 vCropUv;
            varying vec2 vOutUv;
            varying vec2 vFrameUv;

            float rand(vec2 co) {
                return fract(sin(dot(co.xy, vec2(12.9898, 78.233))) * 43758.5453);
            }

            float luma(vec3 c) {
                return dot(c, vec3(0.2126, 0.7152, 0.0722));
            }

            vec3 applyPreset(vec3 c, int id) {
                float y = luma(c);
                if (id == 1) { // VIVID
                    vec3 sat = mix(vec3(y), c, 1.38);
                    return clamp((sat - 0.5) * 1.12 + 0.5, 0.0, 1.0);
                } else if (id == 2) { // CINEMATIC (Teal & Orange)
                    vec3 shadows = vec3(0.02, 0.09, 0.14);
                    vec3 highs = vec3(1.06, 0.96, 0.84);
                    vec3 graded = mix(c + shadows * (1.0 - y), c * highs, smoothstep(0.25, 0.8, y));
                    graded = (graded - 0.5) * 1.15 + 0.5;
                    return clamp(mix(vec3(luma(graded)), graded, 1.12), 0.0, 1.0);
                } else if (id == 3) { // NOIR B&W
                    float bw = clamp((y - 0.5) * 1.38 + 0.48, 0.0, 1.0);
                    return vec3(bw);
                } else if (id == 4) { // VINTAGE SEPIA
                    vec3 sep = vec3(
                        dot(c, vec3(0.393, 0.769, 0.189)),
                        dot(c, vec3(0.349, 0.686, 0.168)),
                        dot(c, vec3(0.272, 0.534, 0.131))
                    );
                    return clamp(mix(c, sep, 0.82) * 0.96 + vec3(0.03, 0.02, 0.0), 0.0, 1.0);
                } else if (id == 5) { // CYBERPUNK
                    vec3 cp = vec3(c.r * 1.18 + 0.06 * (1.0 - y), c.g * 0.88, c.b * 1.28 + 0.08 * y);
                    return clamp((cp - 0.5) * 1.22 + 0.5, 0.0, 1.0);
                } else if (id == 6) { // ARCTIC
                    vec3 cold = vec3(c.r * 0.85, c.g * 1.02, c.b * 1.18);
                    return clamp(mix(vec3(luma(cold)), cold, 0.92), 0.0, 1.0);
                } else if (id == 7) { // GOLDEN HOUR
                    vec3 warm = vec3(c.r * 1.18 + 0.04, c.g * 1.04 + 0.02, c.b * 0.82);
                    return clamp(warm, 0.0, 1.0);
                } else if (id == 8) { // RETRO VHS
                    float scan = sin(vOutUv.y * 420.0 + uTime * 25.0) * 0.04;
                    vec3 vhs = vec3(c.r * 1.08, c.g * 0.96, c.b * 1.06) + vec3(scan);
                    return clamp(mix(vec3(luma(vhs)), vhs, 0.85) + 0.03, 0.0, 1.0);
                } else if (id == 9) { // MATTE FADE
                    vec3 matte = c * 0.84 + 0.08;
                    return clamp(mix(vec3(luma(matte)), matte, 0.82), 0.0, 1.0);
                } else if (id == 10) { // DRAMATIC
                    vec3 dr = (c - 0.5) * 1.32 + 0.46;
                    return clamp(mix(vec3(luma(dr)), dr, 0.72), 0.0, 1.0);
                } else if (id == 11) { // WARM FILM
                    vec3 wf = vec3(c.r * 1.09 + 0.02, c.g * 1.01 + 0.01, c.b * 0.91);
                    return clamp((wf - 0.5) * 1.08 + 0.5, 0.0, 1.0);
                }
                return c;
            }

            void main() {
                if (vOutUv.x < -0.0005 || vOutUv.x > 1.0005 ||
                    vOutUv.y < -0.0005 || vOutUv.y > 1.0005 ||
                    vCropUv.x < -0.0005 || vCropUv.x > 1.0005 ||
                    vCropUv.y < -0.0005 || vCropUv.y > 1.0005) {
                    gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                    return;
                }

                vec2 cropUv = clamp(vCropUv, 0.0, 1.0);
                vec2 uv = clamp(vTexSamplingCoord, uCropRect.xy, uCropRect.zw);
                vec2 uvMin = uCropRect.xy;
                vec2 uvMax = uCropRect.zw;

                // 1. Pixelate / Mosaic
                if (uPixelate > 0.005) {
                    float blocks = mix(220.0, 22.0, uPixelate);
                    cropUv = floor(cropUv * blocks) / blocks;
                    uv = vec2(mix(uvMin.x, uvMax.x, cropUv.x), mix(uvMin.y, uvMax.y, cropUv.y));
                }

                // 2. Glitch / Chromatic Aberration + Scanline Jitter
                vec4 baseSample;
                if (uGlitch > 0.005) {
                    float lineNoise = rand(vec2(floor(vOutUv.y * 45.0), floor(uTime * 18.0)));
                    float shiftX = (lineNoise > 0.86) ? (lineNoise - 0.86) * 0.25 * uGlitch : 0.0;
                    float ca = uGlitch * 0.014;
                    float r = texture2D(uTexSampler, clamp(uv + vec2(ca + shiftX, 0.0), uvMin, uvMax)).r;
                    float g = texture2D(uTexSampler, clamp(uv + vec2(shiftX, 0.0), uvMin, uvMax)).g;
                    float b = texture2D(uTexSampler, clamp(uv + vec2(-ca + shiftX, 0.0), uvMin, uvMax)).b;
                    float a = texture2D(uTexSampler, uv).a;
                    baseSample = vec4(r, g, b, a);
                } else {
                    baseSample = texture2D(uTexSampler, uv);
                }

                vec3 col = baseSample.rgb;

                // 3. Blur (9-tap kernel)
                if (uBlur > 0.005) {
                    vec2 blurStep = uTexelSize * (1.0 + uBlur * 6.5);
                    vec3 sum = col * 0.24;
                    sum += texture2D(uTexSampler, clamp(uv + vec2( blurStep.x, 0.0), uvMin, uvMax)).rgb * 0.12;
                    sum += texture2D(uTexSampler, clamp(uv + vec2(-blurStep.x, 0.0), uvMin, uvMax)).rgb * 0.12;
                    sum += texture2D(uTexSampler, clamp(uv + vec2(0.0,  blurStep.y), uvMin, uvMax)).rgb * 0.12;
                    sum += texture2D(uTexSampler, clamp(uv + vec2(0.0, -blurStep.y), uvMin, uvMax)).rgb * 0.12;
                    sum += texture2D(uTexSampler, clamp(uv + vec2( blurStep.x,  blurStep.y), uvMin, uvMax)).rgb * 0.07;
                    sum += texture2D(uTexSampler, clamp(uv + vec2(-blurStep.x,  blurStep.y), uvMin, uvMax)).rgb * 0.07;
                    sum += texture2D(uTexSampler, clamp(uv + vec2( blurStep.x, -blurStep.y), uvMin, uvMax)).rgb * 0.07;
                    sum += texture2D(uTexSampler, clamp(uv + vec2(-blurStep.x, -blurStep.y), uvMin, uvMax)).rgb * 0.07;
                    col = sum;
                }

                // 4. Sharpen (unsharp mask)
                if (uSharpen > 0.005) {
                    vec2 t = uTexelSize * 1.25;
                    vec3 n = texture2D(uTexSampler, clamp(uv + vec2(0.0,  t.y), uvMin, uvMax)).rgb;
                    vec3 s = texture2D(uTexSampler, clamp(uv + vec2(0.0, -t.y), uvMin, uvMax)).rgb;
                    vec3 e = texture2D(uTexSampler, clamp(uv + vec2( t.x, 0.0), uvMin, uvMax)).rgb;
                    vec3 w = texture2D(uTexSampler, clamp(uv + vec2(-t.x, 0.0), uvMin, uvMax)).rgb;
                    vec3 lap = col * 4.0 - (n + s + e + w);
                    col = clamp(col + lap * (uSharpen * 0.85), 0.0, 1.0);
                }

                // 5. Sobel Edge Detect / Sketch
                if (uEdge > 0.005) {
                    vec2 t = uTexelSize * 1.4;
                    float tl = luma(texture2D(uTexSampler, clamp(uv + vec2(-t.x,  t.y), uvMin, uvMax)).rgb);
                    float tc = luma(texture2D(uTexSampler, clamp(uv + vec2( 0.0,  t.y), uvMin, uvMax)).rgb);
                    float tr = luma(texture2D(uTexSampler, clamp(uv + vec2( t.x,  t.y), uvMin, uvMax)).rgb);
                    float ml = luma(texture2D(uTexSampler, clamp(uv + vec2(-t.x,  0.0), uvMin, uvMax)).rgb);
                    float mr = luma(texture2D(uTexSampler, clamp(uv + vec2( t.x,  0.0), uvMin, uvMax)).rgb);
                    float bl = luma(texture2D(uTexSampler, clamp(uv + vec2(-t.x, -t.y), uvMin, uvMax)).rgb);
                    float bc = luma(texture2D(uTexSampler, clamp(uv + vec2( 0.0, -t.y), uvMin, uvMax)).rgb);
                    float br = luma(texture2D(uTexSampler, clamp(uv + vec2( t.x, -t.y), uvMin, uvMax)).rgb);
                    float gx = -tl - 2.0 * ml - bl + tr + 2.0 * mr + br;
                    float gy = -tl - 2.0 * tc - tr + bl + 2.0 * bc + br;
                    float edgeVal = clamp(sqrt(gx * gx + gy * gy) * 1.8, 0.0, 1.0);
                    col = mix(col, vec3(edgeVal), uEdge);
                }

                // 6. Filter Preset
                if (uFilterId > 0 && uFilterIntensity > 0.001) {
                    vec3 filtered = applyPreset(col, uFilterId);
                    col = mix(col, filtered, uFilterIntensity);
                }

                // 7. 10-Point Color Grading
                if (abs(uExposure) > 0.001) {
                    col *= pow(2.0, uExposure * 1.4);
                }
                col += vec3(uBrightness);
                if (abs(uContrast) > 0.001) {
                    col = (col - 0.5) * (1.0 + uContrast) + 0.5;
                }
                if (abs(uTemperature) > 0.001 || abs(uTint) > 0.001) {
                    col.r += uTemperature * 0.14 + uTint * 0.07;
                    col.g -= uTint * 0.09;
                    col.b -= uTemperature * 0.14 - uTint * 0.07;
                }
                if (abs(uHighlights) > 0.001 || abs(uShadows) > 0.001) {
                    float lum = luma(clamp(col, 0.0, 1.0));
                    float shadowMask = 1.0 - smoothstep(0.0, 0.5, lum);
                    float highMask = smoothstep(0.5, 1.0, lum);
                    col += shadowMask * uShadows * 0.28 + highMask * uHighlights * 0.28;
                }
                col = clamp(col, 0.0, 1.0);
                if (abs(uSaturation) > 0.001) {
                    float lum = luma(col);
                    col = mix(vec3(lum), col, 1.0 + uSaturation);
                }
                if (abs(uVibrance) > 0.001) {
                    float maxC = max(col.r, max(col.g, col.b));
                    float minC = min(col.r, min(col.g, col.b));
                    float sat = maxC - minC;
                    float lum = luma(col);
                    col = mix(vec3(lum), col, 1.0 + uVibrance * (1.0 - sat));
                }

                // 8. Invert Colors
                if (uInvert == 1) {
                    col = vec3(1.0) - clamp(col, 0.0, 1.0);
                }

                // 9. Procedural Film Grain
                if (uGrain > 0.005) {
                    float noise = (rand(uv * 512.0 + vec2(uTime * 13.7, uTime * 7.3)) - 0.5) * uGrain * 0.32;
                    col += vec3(noise);
                }

                // 10. Vignette
                if (uVignette > 0.005) {
                    vec2 center = vOutUv - vec2(0.5);
                    float dist = length(center) * 1.4142;
                    float vig = smoothstep(0.35, 1.15, dist);
                    col *= (1.0 - vig * uVignette * 0.85);
                }

                gl_FragColor = vec4(clamp(col, 0.0, 1.0), baseSample.a);
            }
        """
    }
}
