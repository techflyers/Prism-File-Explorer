package com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Manages on-demand download of the ONNX model for FileAI semantic search.
 * When user first toggles AI search, prompts them to choose between
 * quantized (~23 MB) and full (~90 MB) model variants.
 */
object ModelDownloadManager {

    // Pinned HuggingFace commit & SHA-256 digests for all-MiniLM-L6-v2
    private const val HF_REVISION = "751bff37182d3f1213fa05d7196b954e230abad9"
    private const val FULL_MODEL_URL =
        "https://huggingface.co/Xenova/all-MiniLM-L6-v2/resolve/$HF_REVISION/onnx/model.onnx"
    private const val FULL_MODEL_SIZE = 90_387_606L
    private const val FULL_MODEL_SHA256 =
        "759c3cd2b7fe7e93933ad23c4c9181b7396442a2ed746ec7c1d46192c469c46e"
    private const val QUANTIZED_MODEL_URL =
        "https://huggingface.co/Xenova/all-MiniLM-L6-v2/resolve/$HF_REVISION/onnx/model_quantized.onnx"
    private const val QUANTIZED_MODEL_SIZE = 22_972_370L
    private const val QUANTIZED_MODEL_SHA256 =
        "afdb6f1a0e45b715d0bb9b11772f032c399babd23bfc31fed1c170afc848bdb1"
    private const val TOKENIZER_URL =
        "https://huggingface.co/Xenova/all-MiniLM-L6-v2/resolve/$HF_REVISION/tokenizer.json"
    private const val TOKENIZER_SIZE = 711_661L
    private const val TOKENIZER_SHA256 =
        "da0e79933b9ed51798a3ae27893d3c5fa4a201126cef75586296df9b4d2c62a0"


    var showModelChoiceDialog by mutableStateOf(false)
    var isDownloading by mutableStateOf(false)
        private set
    var downloadProgress by mutableFloatStateOf(0f)
        private set
    var downloadStatus by mutableStateOf("")
        private set

    private var onModelReady: (() -> Unit)? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(false)
        .build()

    fun getModelDir(context: Context): File {
        return File(context.filesDir, "fileai")
    }

    fun getModelPath(context: Context): String {
        val variant = globalClass.preferencesManager.aiModelVariant
        val fileName = if (variant == "quantized") "model_quantized.onnx" else "model.onnx"
        return File(getModelDir(context), fileName).absolutePath
    }

    fun getTokenizerPath(context: Context): String {
        return File(getModelDir(context), "tokenizer.json").absolutePath
    }

    fun isModelDownloaded(context: Context): Boolean {
        if (!globalClass.preferencesManager.aiModelDownloaded) return false
        val modelPath = getModelPath(context)
        val tokenizerPath = getTokenizerPath(context)
        return File(modelPath).exists() && File(tokenizerPath).exists()
    }

    fun requestModelDownload(onReady: () -> Unit) {
        onModelReady = onReady
        showModelChoiceDialog = true
    }

    suspend fun downloadModel(context: Context, variant: String) {
        isDownloading = true
        downloadProgress = 0f
        downloadStatus = "Preparing download…"

        try {
            val modelDir = getModelDir(context)
            modelDir.mkdirs()

            val modelUrl = if (variant == "quantized") QUANTIZED_MODEL_URL else FULL_MODEL_URL
            val modelSize = if (variant == "quantized") QUANTIZED_MODEL_SIZE else FULL_MODEL_SIZE
            val modelSha256 = if (variant == "quantized") QUANTIZED_MODEL_SHA256 else FULL_MODEL_SHA256
            val modelFileName = if (variant == "quantized") "model_quantized.onnx" else "model.onnx"

            downloadStatus = "Downloading model…"
            downloadFile(
                url = modelUrl,
                destination = File(modelDir, modelFileName),
                expectedSize = modelSize,
                expectedSha256 = modelSha256,
                onProgress = { progress ->
                    downloadProgress = progress * 0.9f
                }
            )

            downloadStatus = "Downloading tokenizer…"
            downloadProgress = 0.9f
            downloadFile(
                url = TOKENIZER_URL,
                destination = File(modelDir, "tokenizer.json"),
                expectedSize = TOKENIZER_SIZE,
                expectedSha256 = TOKENIZER_SHA256,
                onProgress = { progress ->
                    downloadProgress = 0.9f + progress * 0.1f
                }
            )

            globalClass.preferencesManager.aiModelVariant = variant
            globalClass.preferencesManager.aiModelDownloaded = true

            downloadProgress = 1.0f
            downloadStatus = "Done!"

            onModelReady?.invoke()
            onModelReady = null

        } catch (e: Exception) {
            downloadStatus = "Error: ${e.message}"
            globalClass.showMsg("Model download failed: ${e.message}")
        } finally {
            isDownloading = false
        }
    }

    private suspend fun downloadFile(
        url: String,
        destination: File,
        expectedSize: Long,
        expectedSha256: String,
        onProgress: (Float) -> Unit
    ) = withContext(Dispatchers.IO) {
        require(url.startsWith("https://", ignoreCase = true)) { "Refusing non-HTTPS model URL" }
        val partFile = File(destination.parentFile, "${destination.name}.part")
        partFile.delete()
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        try {
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw Exception("Download failed: HTTP ${response.code}")
                }
                val body = response.body ?: throw Exception("Empty response body")
                var bytesRead = 0L

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val len = input.read(buffer)
                            if (len <= 0) break
                            if (bytesRead + len > expectedSize) {
                                throw java.io.IOException("Model exceeded expected size ($expectedSize bytes)")
                            }
                            output.write(buffer, 0, len)
                            digest.update(buffer, 0, len)
                            bytesRead += len
                            onProgress(bytesRead.toFloat() / expectedSize.toFloat())
                        }
                        output.fd.sync()
                    }
                }
                if (bytesRead != expectedSize) {
                    throw java.io.IOException("Model size mismatch: got $bytesRead expected $expectedSize")
                }
                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actualSha.equals(expectedSha256, ignoreCase = true)) {
                    throw java.io.IOException("Model SHA-256 mismatch: $actualSha")
                }
            }
            destination.delete()
            if (!partFile.renameTo(destination)) {
                partFile.copyTo(destination, overwrite = true)
                partFile.delete()
            }
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        }
    }

    fun cancelDownload() {
        isDownloading = false
        onModelReady = null
    }
}

/**
 * Dialog that lets the user choose between quantized and full model.
 * Fixed button layout so Download Quantized, Download Full, and Cancel are clearly separated
 * in their own rows and never overlap.
 */
@Composable
fun ModelChoiceDialog(
    onChoose: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                Icons.Rounded.Psychology,
                contentDescription = null,
                modifier = Modifier.size(36.dp)
            )
        },
        title = { Text("Download AI Search Model") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Semantic search uses the all-MiniLM-L6-V2 ONNX model " +
                            "to understand file content by meaning, not just keywords.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    "Choose a model variant:",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "• Quantized (~23 MB) — Faster, smaller, slightly lower accuracy\n" +
                            "• Full (~90 MB) — Best accuracy, larger download",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = { onChoose("quantized") },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Download Quantized (~23 MB)")
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { onChoose("full") },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Download Full (~90 MB)")
                }
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        },
        dismissButton = null
    )
}

/**
 * Progress dialog shown during model download.
 */
@Composable
fun ModelDownloadProgressDialog(
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { /* non-dismissable */ },
        icon = { Icon(Icons.Rounded.Psychology, contentDescription = null) },
        title = { Text("Downloading AI Model") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    ModelDownloadManager.downloadStatus,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(16.dp))
                if (ModelDownloadManager.downloadProgress > 0) {
                    LinearProgressIndicator(
                        progress = { ModelDownloadManager.downloadProgress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${(ModelDownloadManager.downloadProgress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
        },
        dismissButton = null
    )
}
