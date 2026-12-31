package com.techflyers.compose.file.explorer.common.magika

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.util.Log
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.common.DetectedMimeType
import com.techflyers.compose.file.explorer.common.MimeTypeDetector
import com.techflyers.compose.file.explorer.common.PerfTrace
import com.techflyers.compose.file.explorer.common.appJson
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import android.content.ComponentCallbacks2
import android.util.LruCache
import java.io.File
import java.io.RandomAccessFile
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * On-device Magika file-type detector (ArDoCo / Google Magika v0.6 ONNX model).
 *
 * Used when MIME/header detection is insufficient — missing, empty, or incorrect
 * extensions. Falls back to [MimeTypeDetector] if the model cannot be loaded.
 */
object MagikaFileTypeDetector {
    private const val TAG = "Magika"
    private const val MIN_CONFIDENCE = 0.50f

    private val detectionCache = LruCache<String, CacheEntry>(1000)
    private class CacheEntry(val result: Result?)
    private val activeInferences = AtomicInteger(0)

    init {
        if (com.techflyers.compose.file.explorer.App.isInitialized) {
            com.techflyers.compose.file.explorer.App.globalClass.registerTrimCallback(::trimMemory)
        }
    }

    fun trimMemory(level: Int) {
        synchronized(detectionCache) {
            if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
                detectionCache.evictAll()
            } else {
                detectionCache.trimToSize((detectionCache.size() / 2).coerceAtLeast(0))
            }
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND && activeInferences.get() == 0) {
            synchronized(lock) {
                if (activeInferences.get() == 0) {
                    runCatching { session?.close() }
                    session = null
                }
            }
        }
    }

    @Volatile
    private var session: OrtSession? = null
    private var env: OrtEnvironment? = null
    private var labels: List<String> = emptyList()
    private var overwriteMap: Map<String, String> = emptyMap()
    private var contentTypes: Map<String, MagikaLabelMapping> = emptyMap()
    private var begSize = 1024
    private var midSize = 0
    private var endSize = 1024
    private var paddingToken = 256
    private var minSize = 8
    private val lock = Any()

    data class Result(
        val label: String,
        val probability: Float,
        val mimeType: String,
        val isText: Boolean,
        val suggestedExtension: String,
        /** Every extension Magika's KB lists for [label]; empty for the MIME fallback. */
        val extensions: List<String> = emptyList(),
        /** Magika's content group for [label], e.g. "code", "text", "image"; empty for the MIME fallback. */
        val group: String = ""
    ) {
        fun toDetectedMimeType() = DetectedMimeType(mimeType, isText, probability)
    }

    fun getCachedResult(path: String, lastModified: Long, sizeBytes: Long): Result? {
        if (detectionCache.size() == 0) return null
        val cacheKey = "$path:$lastModified:$sizeBytes"
        synchronized(detectionCache) {
            return detectionCache.get(cacheKey)?.result
        }
    }

    fun getCachedResult(file: File): Result? {
        if (detectionCache.size() == 0) return null
        return getCachedResult(file.absolutePath, file.lastModified(), file.length())
    }

    fun detect(file: File): Result? {
        if (!file.exists() || !file.isFile || !file.canRead()) return null

        val cacheKey = "${file.absolutePath}:${file.lastModified()}:${file.length()}"
        synchronized(detectionCache) {
            val cached = detectionCache.get(cacheKey)
            if (cached != null) return cached.result
        }

        val result = performDetect(file)
        synchronized(detectionCache) {
            detectionCache.put(cacheKey, CacheEntry(result))
        }
        return result
    }

    fun detect(bytes: ByteArray): Result? {
        val result = detectWithMagika(bytes)
        if (result != null && result.probability >= MIN_CONFIDENCE && result.label != "unknown") {
            return result
        }
        return null
    }

    private fun performDetect(file: File): Result? {
        val magika = detectWithMagika(file)
        if (magika != null && magika.probability >= MIN_CONFIDENCE && magika.label != "unknown") {
            return magika
        }
        val fallback = MimeTypeDetector.detect(file) ?: return magika
        return Result(
            label = fallback.mimeType.substringAfterLast('/'),
            probability = fallback.confidence,
            mimeType = fallback.mimeType,
            isText = fallback.isText,
            suggestedExtension = extensionForMime(fallback.mimeType)
        )
    }

    private fun detectWithMagika(file: File): Result? {
        return runMagikaInference(file.length()) { readFileToInputBuffer(file) }
    }

    private fun detectWithMagika(bytes: ByteArray): Result? {
        return runMagikaInference(bytes.size.toLong()) { readBytesToInputBuffer(bytes) }
    }

    private inline fun runMagikaInference(
        lengthBytes: Long,
        readInput: () -> Array<IntArray>
    ): Result? {
        if (lengthBytes == 0L) {
            return Result("empty", 1f, "application/x-empty", false, "")
        }
        if (lengthBytes <= minSize.toLong()) {
            return Result("txt", 1f, "text/plain", true, "txt")
        }
        activeInferences.incrementAndGet()
        return try {
            ensureLoaded()
            val activeSession = session ?: return null
            val activeEnv = env ?: return null
            val input = readInput()
            val inputName = activeSession.inputNames.iterator().next()
            PerfTrace.trace("prism.magika.detect") {
                OnnxTensor.createTensor(activeEnv, input).use { tensor ->
                    activeSession.run(Collections.singletonMap(inputName, tensor)).use { result ->
                        val probs = result[0].value as Array<FloatArray>
                        val scores = probs[0]
                        var best = 0
                        var bestScore = Float.NEGATIVE_INFINITY
                        for (i in scores.indices) {
                            if (scores[i] > bestScore) {
                                bestScore = scores[i]
                                best = i
                            }
                        }
                        var label = labels.getOrNull(best) ?: "unknown"
                        label = overwriteMap[label] ?: label
                        val mapping = mapLabel(label)
                        Result(
                            label = label,
                            probability = bestScore,
                            mimeType = mapping.mimeType,
                            isText = mapping.isText,
                            suggestedExtension = mapping.extensions.firstOrNull().orEmpty(),
                            extensions = mapping.extensions,
                            group = mapping.group
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Magika inference failed", e)
            null
        } finally {
            activeInferences.decrementAndGet()
        }
    }

    private fun ensureLoaded() {
        if (session != null) return
        synchronized(lock) {
            if (session != null) return
            try {
                val assets = globalClass.assets
                if (labels.isEmpty()) {
                    val configText = assets.open("magika/config.json").bufferedReader().use { it.readText() }
                    val root = appJson.parseToJsonElement(configText).jsonObject
                    begSize = root.getValue("beg_size").jsonPrimitive.int
                    midSize = root.getValue("mid_size").jsonPrimitive.int
                    endSize = root.getValue("end_size").jsonPrimitive.int
                    paddingToken = root.getValue("padding_token").jsonPrimitive.int
                    minSize = root.getValue("min_file_size_for_dl").jsonPrimitive.int
                    labels = appJson.decodeFromJsonElement(root.getValue("target_labels_space"))
                    overwriteMap = root["overwrite_map"]?.let {
                        appJson.decodeFromJsonElement<Map<String, String>>(it)
                    } ?: emptyMap()
                    contentTypes = parseMagikaContentTypes(
                        assets.open("magika/content_types_kb.min.json").bufferedReader().use { it.readText() }
                    )
                }

                val modelBytes = assets.open("magika/model.onnx").use { it.readBytes() }
                env = OrtEnvironment.getEnvironment()
                session = PerfTrace.trace("prism.magika.loadModel") {
                    OrtSession.SessionOptions().use { opts ->
                        opts.setIntraOpNumThreads(1)
                        opts.setInterOpNumThreads(1)
                        env!!.createSession(modelBytes, opts)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load Magika model", e)
                session = null
            }
        }
    }

    internal fun computeSampleOffsets(fileLength: Long, begSize: Int, midSize: Int, endSize: Int): Triple<Int, Long, Long> {
        val safeLen = fileLength.coerceAtLeast(0L)
        val begCount = minOf(safeLen, begSize.toLong()).toInt()
        val midOffset = if (midSize > 0) {
            maxOf(0L, (safeLen / 2L) - (midSize.toLong() / 2L))
        } else 0L
        val endOffset = maxOf(0L, safeLen - endSize.toLong())
        return Triple(begCount, midOffset, endOffset)
    }

    private fun readFileToInputBuffer(file: File): Array<IntArray> {
        val fileLength = file.length().coerceAtLeast(0L)
        val (begCount, midOffset, endOffset) = computeSampleOffsets(fileLength, begSize, midSize, endSize)
        val midCount = minOf(fileLength, midSize.toLong()).toInt()
        val endCount = minOf(fileLength, endSize.toLong()).toInt()
        val beginningBuffer = ByteArray(begCount)
        val midBuffer = ByteArray(midCount)
        val endBuffer = ByteArray(endCount)

        RandomAccessFile(file, "r").use { raf ->
            raf.read(beginningBuffer)
            if (midCount > 0) {
                raf.seek(midOffset)
                raf.read(midBuffer)
            }
            if (endCount > 0) {
                raf.seek(endOffset)
                raf.read(endBuffer)
            }
        }
        return buildInputArray(beginningBuffer, midBuffer, endBuffer)
    }

    private fun readBytesToInputBuffer(bytes: ByteArray): Array<IntArray> {
        val len = bytes.size
        val begCount = minOf(len, begSize)
        val beginningBuffer = bytes.copyOfRange(0, begCount)
        val midBuffer = if (midSize > 0) {
            val midCount = minOf(len, midSize)
            val half = Math.round(len.toFloat() / 2)
            val offset = maxOf(0, half - (midSize / 2))
            val end = minOf(len, offset + midCount)
            bytes.copyOfRange(offset, end)
        } else {
            ByteArray(0)
        }
        val endCount = minOf(len, endSize)
        val endOffset = maxOf(0, len - endCount)
        val endBuffer = bytes.copyOfRange(endOffset, endOffset + endCount)
        return buildInputArray(beginningBuffer, midBuffer, endBuffer)
    }

    private fun buildInputArray(
        beginningBuffer: ByteArray,
        midBuffer: ByteArray,
        endBuffer: ByteArray
    ): Array<IntArray> {
        val bufferSize = begSize + midSize + endSize
        val inputArray = IntArray(bufferSize) { paddingToken }
        for (i in beginningBuffer.indices) {
            inputArray[i] = beginningBuffer[i].toInt() and 0xFF
        }
        for (i in midBuffer.indices) {
            inputArray[begSize + i] = midBuffer[i].toInt() and 0xFF
        }
        for (i in endBuffer.indices) {
            inputArray[inputArray.lastIndex - i] =
                endBuffer[endBuffer.lastIndex - i].toInt() and 0xFF
        }
        return arrayOf(inputArray)
    }

    private val UNKNOWN_MAPPING = MagikaLabelMapping("application/octet-stream", false, emptyList())

    // Labels without a MIME type in the KB (e.g. "sum", "solidity") fall back on is_text.
    private fun mapLabel(label: String): MagikaLabelMapping = contentTypes[label] ?: UNKNOWN_MAPPING

    private fun extensionForMime(mime: String): String = when {
        mime == "text/html" -> "html"
        mime == "application/pdf" -> "pdf"
        mime == "application/json" -> "json"
        mime.startsWith("image/") -> mime.substringAfter('/')
        mime.startsWith("audio/") -> mime.substringAfter('/')
        mime.startsWith("video/") -> mime.substringAfter('/')
        mime.startsWith("text/") -> "txt"
        else -> ""
    }
}

internal data class MagikaLabelMapping(
    val mimeType: String,
    val isText: Boolean,
    val extensions: List<String>,
    val group: String = ""
)

/** Parses Magika's content_types_kb.min.json: label -> { mime_type, is_text, extensions, ... }. */
internal fun parseMagikaContentTypes(text: String): Map<String, MagikaLabelMapping> =
    appJson.parseToJsonElement(text).jsonObject.mapValues { (_, value) ->
        val entry = value.jsonObject
        val isText = entry["is_text"]?.jsonPrimitive?.booleanOrNull ?: false
        MagikaLabelMapping(
            mimeType = entry["mime_type"]?.jsonPrimitive?.contentOrNull
                ?: if (isText) "text/plain" else "application/octet-stream",
            isText = isText,
            extensions = entry["extensions"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty(),
            group = entry["group"]?.jsonPrimitive?.contentOrNull.orEmpty()
        )
    }
