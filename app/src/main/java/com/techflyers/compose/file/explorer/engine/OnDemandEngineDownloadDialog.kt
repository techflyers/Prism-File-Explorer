package com.techflyers.compose.file.explorer.engine

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Reusable on-demand download & installation dialog following Prism's LibreOffice / Tectonic
 * engine UX for optional native engines (LibVLC, Google Filament 3D).
 */
@Composable
fun OnDemandEngineDownloadDialog(
    state: OnDemandEngineState,
    engineTitle: String,
    engineSubtitle: String,
    estimatedDownloadBytes: Long,
    icon: ImageVector = Icons.Rounded.CloudDownload,
    contextBannerTitle: String? = null,
    contextBannerMessage: String? = null,
    secondaryFallbackLabel: String? = null,
    onSecondaryFallback: (() -> Unit)? = null,
    onInstall: () -> Unit,
    onCancelDownload: () -> Unit,
    onResetEngine: () -> Unit,
    onDismiss: () -> Unit
) {
    val isBusy = state is OnDemandEngineState.Downloading || state is OnDemandEngineState.Installing

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() else onCancelDownload() },
        icon = {
            Icon(
                imageVector = if (state is OnDemandEngineState.Failed || state is OnDemandEngineState.Unsupported) {
                    Icons.Rounded.ErrorOutline
                } else {
                    icon
                },
                contentDescription = null,
                tint = if (state is OnDemandEngineState.Failed || state is OnDemandEngineState.Unsupported) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = engineTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!contextBannerTitle.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = contextBannerTitle,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            if (!contextBannerMessage.isNullOrBlank()) {
                                Text(
                                    text = contextBannerMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }

                Text(
                    text = engineSubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                when (state) {
                    is OnDemandEngineState.Unsupported -> {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = "${state.reason} (ABI: ${state.abi})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    is OnDemandEngineState.NotInstalled -> {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Download size (device ABI only)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = formatBytesCompact(estimatedDownloadBytes),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    is OnDemandEngineState.Downloading -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val pctText = state.progress?.let { "${(it * 100f).roundToInt()}%" } ?: "…"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = state.statusLabel ?: "Downloading binaries…",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = pctText,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (state.progress != null) {
                                LinearProgressIndicator(
                                    progress = { state.progress.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                    strokeCap = StrokeCap.Round
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    strokeCap = StrokeCap.Round
                                )
                            }
                            val totalLabel = if (state.totalBytes > 0L) {
                                "${formatBytesCompact(state.bytesDownloaded)} / ${formatBytesCompact(state.totalBytes)}"
                            } else {
                                formatBytesCompact(state.bytesDownloaded)
                            }
                            Text(
                                text = totalLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    is OnDemandEngineState.Installing -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = state.statusLabel ?: "Verifying & installing native libraries…",
                                style = MaterialTheme.typography.labelMedium
                            )
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                strokeCap = StrokeCap.Round
                            )
                        }
                    }

                    is OnDemandEngineState.Failed -> {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = state.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    is OnDemandEngineState.Installed -> {
                        Text(
                            text = "Installed v${state.version} (${state.abi}, ${formatBytesCompact(state.sizeBytes)}).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                AnimatedVisibility(visible = secondaryFallbackLabel != null && onSecondaryFallback != null && !isBusy) {
                    if (secondaryFallbackLabel != null && onSecondaryFallback != null) {
                        OutlinedButton(
                            onClick = onSecondaryFallback,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(secondaryFallbackLabel)
                        }
                    }
                }
            }
        },
        confirmButton = {
            when (state) {
                is OnDemandEngineState.NotInstalled -> {
                    Button(onClick = onInstall) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Download (${formatBytesCompact(estimatedDownloadBytes)})")
                    }
                }

                is OnDemandEngineState.Failed -> {
                    if (state.retryable) {
                        Button(onClick = onInstall) {
                            Text("Retry")
                        }
                    }
                }

                is OnDemandEngineState.Installed -> {
                    Button(onClick = onDismiss) {
                        Text("Continue")
                    }
                }

                else -> {}
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (state is OnDemandEngineState.Failed) {
                    TextButton(onClick = onResetEngine) {
                        Text("Reset")
                    }
                }
                TextButton(
                    onClick = {
                        if (isBusy) onCancelDownload() else onDismiss()
                    }
                ) {
                    Text(if (isBusy) "Cancel" else "Close")
                }
            }
        }
    )
}

internal fun formatBytesCompact(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    return if (mb < 100.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        String.format(Locale.US, "%.0f MB", mb)
    }
}
