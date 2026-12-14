package com.techflyers.compose.file.explorer.screen.viewer.document.core

import android.content.Context
import android.net.Uri
import com.techflyers.compose.file.explorer.screen.viewer.pdf.core.MuPdfEngine
import java.io.File

object PdfSecurityService {

    class PasswordRequiredException : IllegalStateException("PDF password required")

    fun isPasswordProtected(context: Context, uri: Uri): Boolean {
        PlatformPdf.needsPassword(context, uri)?.let { return it }
        return try {
            MuPdfEngine.useDocument(context, uri) { doc ->
                doc.needsPassword()
            }
        } catch (error: Exception) {
            if (isPasswordError(error)) true else throw error
        }
    }

    fun decryptToCache(context: Context, uri: Uri, password: String): File {
        val outputDirectory = File(context.cacheDir, "decrypted_pdfs").apply { mkdirs() }
        val output = File(outputDirectory, "unlocked_${System.currentTimeMillis()}.pdf")
        try {
            if (PlatformPdf.removePassword(context, uri, password, output)) return output
            MuPdfEngine.usePdfDocument(context, uri, password) { doc ->
                doc.save(output.absolutePath, "encrypt=none")
            }
        } catch (error: Exception) {
            output.delete()
            if (error is PasswordRequiredException || isPasswordError(error)) {
                throw PasswordRequiredException()
            }
            throw error
        }
        return output
    }

    private fun isPasswordError(error: Throwable): Boolean {
        var current: Throwable? = error
        while (current != null) {
            val message = current.message.orEmpty()
            if (current is PasswordRequiredException ||
                message.contains("password", ignoreCase = true) ||
                message.contains("encrypted", ignoreCase = true)
            ) {
                return true
            }
            current = current.cause
        }
        return false
    }
}
