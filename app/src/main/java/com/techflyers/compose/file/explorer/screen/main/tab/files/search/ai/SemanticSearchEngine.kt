package com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.techflyers.compose.file.explorer.common.PerfTrace
import java.io.File
import java.nio.LongBuffer

/**
 * ONNX-based sentence embedding engine using all-MiniLM-L6-V2.
 * Generates 384-dimensional L2-normalized embeddings for input texts.
 * Ported from NFile's fileai/lib/src/embedding_engine.dart.
 */
class SemanticSearchEngine private constructor(
    private val session: OrtSession,
    private val tokenizer: WordPieceTokenizer,
    private val env: OrtEnvironment
) {

    companion object {
        const val EMBEDDING_DIM = 384
        const val MAX_SEQ_LEN = 128

        /**
         * Initialize the engine from model and tokenizer files on disk.
         * Called after model download.
         */
        fun fromPath(modelPath: String, tokenizerPath: String): SemanticSearchEngine {
            val env = OrtEnvironment.getEnvironment()
            val session = PerfTrace.trace("prism.search.ai.loadModel") {
                env.createSession(modelPath)
            }
            val tokenizerJson = File(tokenizerPath).readText()
            val tokenizer = WordPieceTokenizer.fromJsonString(tokenizerJson, MAX_SEQ_LEN)
            return SemanticSearchEngine(session, tokenizer, env)
        }
    }

    @Volatile
    private var dynamicBatchSupported: Boolean = true

    /**
     * Generate L2-normalized embeddings for a list of texts, honoring [batchSize]
     * via batched ONNX inference (falling back permanently to single-item inference
     * if the model rejects dynamic batch dimensions).
     */
    fun embed(texts: List<String>, batchSize: Int = 32): List<FloatArray> {
        if (texts.isEmpty()) return emptyList()
        val effectiveBatch = batchSize.coerceAtLeast(1)
        val allEmbeddings = ArrayList<FloatArray>(texts.size)

        for (start in texts.indices step effectiveBatch) {
            val end = minOf(start + effectiveBatch, texts.size)
            val batch = texts.subList(start, end)
            if (batch.size == 1 || !dynamicBatchSupported) {
                for (text in batch) {
                    allEmbeddings.add(embedSingle(text))
                }
            } else {
                val batched = try {
                    embedBatch(batch)
                } catch (_: ai.onnxruntime.OrtException) {
                    dynamicBatchSupported = false
                    null
                } catch (_: IllegalArgumentException) {
                    dynamicBatchSupported = false
                    null
                }
                if (batched != null) {
                    allEmbeddings.addAll(batched)
                } else {
                    for (text in batch) {
                        allEmbeddings.add(embedSingle(text))
                    }
                }
            }
        }

        return allEmbeddings
    }

    private fun embedBatch(batch: List<String>): List<FloatArray> {
        val batchCount = batch.size
        val encodings = batch.map { tokenizer.encode(it) }
        val totalLen = batchCount * MAX_SEQ_LEN
        val inputIdsLong = LongArray(totalLen)
        val attentionMaskLong = LongArray(totalLen)
        for (b in 0 until batchCount) {
            val enc = encodings[b]
            val offset = b * MAX_SEQ_LEN
            for (i in 0 until MAX_SEQ_LEN) {
                inputIdsLong[offset + i] = enc.inputIds[i].toLong()
                attentionMaskLong[offset + i] = enc.attentionMask[i].toLong()
            }
        }
        val shape = longArrayOf(batchCount.toLong(), MAX_SEQ_LEN.toLong())
        var inputIdsTensor: OnnxTensor? = null
        var attentionMaskTensor: OnnxTensor? = null
        var tokenTypeIdsTensor: OnnxTensor? = null
        var results: OrtSession.Result? = null
        return try {
            inputIdsTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(inputIdsLong), shape)
            attentionMaskTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(attentionMaskLong), shape)
            val inputs = mutableMapOf(
                "input_ids" to inputIdsTensor,
                "attention_mask" to attentionMaskTensor
            )
            if (session.inputNames.contains("token_type_ids")) {
                tokenTypeIdsTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(totalLen)), shape)
                inputs["token_type_ids"] = tokenTypeIdsTensor
            }
            results = session.run(inputs)
            val outList = ArrayList<FloatArray>(batchCount)
            val sentenceEmbOutput = results.get("sentence_embedding")
            if (sentenceEmbOutput.isPresent) {
                @Suppress("UNCHECKED_CAST")
                val raw = sentenceEmbOutput.get().value as Array<FloatArray>
                for (b in 0 until batchCount) {
                    val vec = raw[b].copyOf()
                    VectorMath.l2Normalize(vec)
                    outList.add(vec)
                }
            } else {
                @Suppress("UNCHECKED_CAST")
                val hiddenStates = results.get(0).value as Array<Array<FloatArray>>
                for (b in 0 until batchCount) {
                    val vec = VectorMath.meanPool(
                        hiddenStates[b].toList(),
                        encodings[b].attentionMask,
                        EMBEDDING_DIM
                    )
                    outList.add(vec)
                }
            }
            outList
        } finally {
            runCatching { results?.close() }
            runCatching { inputIdsTensor?.close() }
            runCatching { attentionMaskTensor?.close() }
            runCatching { tokenTypeIdsTensor?.close() }
        }
    }

    /**
     * Embed a single text string.
     */
    fun embedSingle(text: String): FloatArray {
        val encoding = tokenizer.encode(text)

        // Convert to Long arrays for ONNX (expects int64)
        val inputIdsLong = LongArray(MAX_SEQ_LEN) { encoding.inputIds[it].toLong() }
        val attentionMaskLong = LongArray(MAX_SEQ_LEN) { encoding.attentionMask[it].toLong() }

        val shape = longArrayOf(1, MAX_SEQ_LEN.toLong())

        var inputIdsTensor: OnnxTensor? = null
        var attentionMaskTensor: OnnxTensor? = null
        var tokenTypeIdsTensor: OnnxTensor? = null
        var results: OrtSession.Result? = null
        return try {
            inputIdsTensor = OnnxTensor.createTensor(
                env, LongBuffer.wrap(inputIdsLong), shape
            )
            attentionMaskTensor = OnnxTensor.createTensor(
                env, LongBuffer.wrap(attentionMaskLong), shape
            )

            val inputs = mutableMapOf<String, OnnxTensor>(
                "input_ids" to inputIdsTensor,
                "attention_mask" to attentionMaskTensor
            )

            // Check if model expects token_type_ids
            val inputNames = session.inputNames
            if (inputNames.contains("token_type_ids")) {
                val tokenTypeIdsLong = LongArray(MAX_SEQ_LEN) // all zeros
                tokenTypeIdsTensor = OnnxTensor.createTensor(
                    env, LongBuffer.wrap(tokenTypeIdsLong), shape
                )
                inputs["token_type_ids"] = tokenTypeIdsTensor
            }

            results = session.run(inputs)

            val embedding: FloatArray

            // Check if model outputs 'sentence_embedding' directly
            val sentenceEmbOutput = results.get("sentence_embedding")
            if (sentenceEmbOutput.isPresent) {
                @Suppress("UNCHECKED_CAST")
                val raw = sentenceEmbOutput.get().value as Array<FloatArray>
                embedding = raw[0].copyOf()
                VectorMath.l2Normalize(embedding)
            } else {
                // Fall back to mean pooling over last_hidden_state
                val firstOutput = results.get(0)
                val rawValue = firstOutput.value

                // Shape: [1, seq_len, 384]
                @Suppress("UNCHECKED_CAST")
                val hiddenStates = rawValue as Array<Array<FloatArray>>
                val tokenEmbeddings = hiddenStates[0].toList()

                embedding = VectorMath.meanPool(
                    tokenEmbeddings,
                    encoding.attentionMask,
                    EMBEDDING_DIM
                )
            }

            embedding
        } finally {
            runCatching { results?.close() }
            runCatching { inputIdsTensor?.close() }
            runCatching { attentionMaskTensor?.close() }
            runCatching { tokenTypeIdsTensor?.close() }
        }
    }

    /**
     * Search an index for files matching a query.
     */
    fun search(
        query: String,
        index: FileSearchIndex,
        topK: Int = 5
    ): List<AiSearchResult> {
        val queryEmbedding = embedSingle(query)
        return index.search(queryEmbedding, topK)
    }

    /**
     * Release resources.
     */
    fun dispose() {
        try {
            session.close()
        } catch (_: Exception) {}
    }
}
