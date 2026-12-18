package com.techflyers.compose.file.explorer.screen.viewer.image.ui

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.screen.viewer.image.misc.ImageErrorPolicy
import java.io.File
import java.io.FileNotFoundException

internal fun detectUnreadableOrEmptyImageError(
    context: Context,
    uri: Uri,
    explicitPath: String? = null
): String? {
    if (!explicitPath.isNullOrBlank()) {
        val file = File(explicitPath)
        if (file.exists()) {
            if (!file.isFile) return "Selected path is not a valid image file."
            if (!file.canRead()) return "Permission was denied while trying to open this image."
            if (file.length() <= 0L) return ImageErrorPolicy.formatReadableError(null, isEmptyFile = true)
            return null
        } else if (uri.scheme == "file" || uri.scheme.isNullOrBlank()) {
            return "This image file could not be found."
        }
    }

    if (uri.scheme == "file") {
        val path = uri.path ?: return "This image file could not be found."
        val file = File(path)
        if (!file.exists() || !file.isFile) return "This image file could not be found."
        if (!file.canRead()) return "Permission was denied while trying to open this image."
        if (file.length() <= 0L) return ImageErrorPolicy.formatReadableError(null, isEmptyFile = true)
        return null
    }

    return try {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
            if (afd.length == 0L && afd.length != AssetFileDescriptor.UNKNOWN_LENGTH) {
                ImageErrorPolicy.formatReadableError(null, isEmptyFile = true)
            } else {
                null
            }
        }
    } catch (_: FileNotFoundException) {
        "This image file could not be found."
    } catch (_: SecurityException) {
        "Permission was denied while trying to open this image."
    } catch (_: Throwable) {
        null
    }
}

@Composable
internal fun ImageOpenErrorDialog(
    message: String?,
    title: String = stringResource(R.string.failed_to_load_image),
    onClose: () -> Unit,
    onDismiss: () -> Unit = onClose
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = {
            Text(text = title)
        },
        text = {
            Text(text = ImageErrorPolicy.formatReadableError(message))
        },
        confirmButton = {
            TextButton(onClick = onClose) {
                Text(text = stringResource(R.string.close))
            }
        }
    )
}
