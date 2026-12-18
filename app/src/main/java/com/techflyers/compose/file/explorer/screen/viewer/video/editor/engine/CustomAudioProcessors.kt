package com.techflyers.compose.file.explorer.screen.viewer.video.editor.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.tanh

/**
 * Lightweight, zero-dependency PCM16 AudioProcessor for Media3 Transformer.
 * Supports:
 *  - Volume gain (0%..200% with smooth tanh soft-clipping above 1.0)
 *  - Mute
 *  - Smooth cosine S-curve Fade-In and Fade-Out envelopes
 *  - 2-band Bass (low-shelf ~180 Hz) & Treble (high-shelf ~4.5 kHz) tone shaping
 */
@OptIn(UnstableApi::class)
class ProAudioEffectsProcessor(
    private val volume: Float = 1f,
    private val isMuted: Boolean = false,
    private val totalDurationMs: Long = 0L,
    private val fadeInMs: Long = 0L,
    private val fadeOutMs: Long = 0L,
    private val bassGainDb: Float = 0f,
    private val trebleGainDb: Float = 0f
) : BaseAudioProcessor() {

    private var sampleRate: Int = 44100
    private var channelCount: Int = 2
    private var processedFrames: Long = 0L

    // Simple 1st-order filter state per channel (up to 8 channels)
    private val lowState = FloatArray(8)
    private val highState = FloatArray(8)
    private var lowAlpha: Float = 0.025f
    private var highAlpha: Float = 0.45f
    private var bassLinear: Float = 0f
    private var trebleLinear: Float = 0f

    private val isNoOp: Boolean
        get() = !isMuted && volume == 1f && fadeInMs <= 0L && fadeOutMs <= 0L &&
            bassGainDb == 0f && trebleGainDb == 0f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        if (isNoOp) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        channelCount = inputAudioFormat.channelCount.coerceIn(1, 8)
        processedFrames = 0L
        lowState.fill(0f)
        highState.fill(0f)

        // 1st-order RC filter coefficients
        val dt = 1f / sampleRate
        val rcLow = 1f / (2f * PI.toFloat() * 180f)
        lowAlpha = (dt / (rcLow + dt)).coerceIn(0.001f, 0.99f)

        val rcHigh = 1f / (2f * PI.toFloat() * 4500f)
        highAlpha = (dt / (rcHigh + dt)).coerceIn(0.001f, 0.99f)

        bassLinear = (10.0.pow((bassGainDb / 20.0)) - 1.0).toFloat()
        trebleLinear = (10.0.pow((trebleGainDb / 20.0)) - 1.0).toFloat()

        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val outputBuffer = replaceOutputBuffer(remaining)
        val totalFrames = if (totalDurationMs > 0L) (totalDurationMs * sampleRate) / 1000L else Long.MAX_VALUE
        val fadeInFrames = (fadeInMs * sampleRate) / 1000L
        val fadeOutFrames = (fadeOutMs * sampleRate) / 1000L
        val fadeOutStartFrame = (totalFrames - fadeOutFrames).coerceAtLeast(0L)

        val applyEq = bassGainDb != 0f || trebleGainDb != 0f
        val baseGain = if (isMuted) 0f else volume.coerceIn(0f, 2.5f)

        val bytesPerFrame = channelCount * 2
        val frameCount = remaining / bytesPerFrame

        for (f in 0 until frameCount) {
            var envGain = baseGain
            if (envGain > 0f) {
                if (fadeInFrames > 0L && processedFrames < fadeInFrames) {
                    val t = processedFrames.toFloat() / fadeInFrames.toFloat()
                    // Smooth cosine S-curve: 0.5 - 0.5 * cos(pi * t)
                    envGain *= (0.5f - 0.5f * cos(PI.toFloat() * t))
                }
                if (fadeOutFrames > 0L && totalDurationMs > 0L && processedFrames >= fadeOutStartFrame) {
                    val elapsed = (processedFrames - fadeOutStartFrame).coerceAtLeast(0L)
                    val t = (elapsed.toFloat() / fadeOutFrames.toFloat()).coerceIn(0f, 1f)
                    envGain *= (0.5f + 0.5f * cos(PI.toFloat() * t))
                }
            }

            for (ch in 0 until channelCount) {
                val sampleShort = inputBuffer.short
                var s = sampleShort / 32768f

                if (applyEq) {
                    val low = lowState[ch] + lowAlpha * (s - lowState[ch])
                    lowState[ch] = low

                    val lpHigh = highState[ch] + highAlpha * (s - highState[ch])
                    highState[ch] = lpHigh
                    val high = s - lpHigh

                    s += low * bassLinear + high * trebleLinear
                }

                s *= envGain
                if (s > 0.95f || s < -0.95f) {
                    s = tanh(s.toDouble()).toFloat()
                }
                val outShort = (s * 32767f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                outputBuffer.putShort(outShort)
            }
            processedFrames++
        }

        // Copy any trailing partial bytes safely
        while (inputBuffer.hasRemaining()) {
            outputBuffer.put(inputBuffer.get())
        }
        outputBuffer.flip()
    }

    override fun onFlush() {
        processedFrames = 0L
        lowState.fill(0f)
        highState.fill(0f)
    }

    override fun onReset() {
        processedFrames = 0L
        lowState.fill(0f)
        highState.fill(0f)
    }
}
