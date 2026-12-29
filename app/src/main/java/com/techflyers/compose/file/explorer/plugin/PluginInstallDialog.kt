package com.techflyers.compose.file.explorer.plugin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.techflyers.prism.plugin.api.PluginCatalog
import com.techflyers.prism.plugin.api.PluginTrustVerifier
import com.techflyers.prism.plugin.api.PrismPlugin

/**
 * Store-compliant companion plugin dialog replacing runtime native-binary downloads on
 * Google Play (and F-Droid / GitHub once companion plugins ship in Phases 4–5).
 */
@Composable
fun PluginInstallDialog(
    plugin: PrismPlugin,
    icon: ImageVector = Icons.Rounded.Extension,
    contextBannerTitle: String? = null,
    contextBannerMessage: String? = null,
    secondaryFallbackLabel: String? = null,
    onSecondaryFallback: (() -> Unit)? = null,
    onPluginReady: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val distribution = HostPluginRegistry.distribution
    var state by remember(plugin) { mutableStateOf(HostPluginRegistry.inspect(context, plugin)) }
    val targetPackage = remember(plugin) { PluginCatalog.pluginPackageFor(plugin, distribution) }

    DisposableEffect(lifecycleOwner, plugin) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                state = HostPluginRegistry.inspect(context, plugin, bypassCache = true)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = when (state) {
                    is HostPluginRegistry.PluginInstallState.Untrusted -> Icons.Rounded.Warning
                    is HostPluginRegistry.PluginInstallState.NeedsUserConsent -> Icons.Rounded.Security
                    is HostPluginRegistry.PluginInstallState.InstalledTrusted -> Icons.Rounded.VerifiedUser
                    HostPluginRegistry.PluginInstallState.NotInstalled -> icon
                },
                contentDescription = null,
                tint = when (state) {
                    is HostPluginRegistry.PluginInstallState.Untrusted -> MaterialTheme.colorScheme.error
                    is HostPluginRegistry.PluginInstallState.NeedsUserConsent -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = plugin.displayName,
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
                    text = plugin.shortDescription,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                when (val current = state) {
                    HostPluginRegistry.PluginInstallState.NotInstalled -> {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Installed separately from ${distribution.storeDisplayName}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Package: $targetPackage",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    is HostPluginRegistry.PluginInstallState.InstalledTrusted -> {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val badge = if (current.viaUserConsent) "Trusted by you" else "Verified signature"
                                Text(
                                    text = "Installed v${current.versionName} • $badge",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = current.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }

                    is HostPluginRegistry.PluginInstallState.NeedsUserConsent -> {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Unrecognized signing certificate (v${current.versionName})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Text(
                                    text = "Approve only if you installed ${current.packageName} from a source you trust (for example F-Droid or your own build).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Text(
                                    text = PluginTrustVerifier.formatSha256Fingerprint(current.certSha256),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }

                    is HostPluginRegistry.PluginInstallState.Untrusted -> {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Signature verification failed",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = current.reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                if (!current.observedCertSha256.isNullOrBlank()) {
                                    Text(
                                        text = PluginTrustVerifier.formatSha256Fingerprint(current.observedCertSha256),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }
                }

                if (secondaryFallbackLabel != null && onSecondaryFallback != null) {
                    OutlinedButton(
                        onClick = onSecondaryFallback,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(secondaryFallbackLabel)
                    }
                }
            }
        },
        confirmButton = {
            when (val current = state) {
                HostPluginRegistry.PluginInstallState.NotInstalled -> {
                    Button(onClick = { HostPluginRegistry.openStorePage(context, plugin) }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Get on ${distribution.storeDisplayName}")
                    }
                }

                is HostPluginRegistry.PluginInstallState.NeedsUserConsent -> {
                    Button(
                        onClick = {
                            HostPluginRegistry.approveCertForPackage(
                                context = context,
                                packageName = current.packageName,
                                certSha256 = current.certSha256
                            )
                            state = HostPluginRegistry.inspect(context, plugin)
                            onPluginReady?.invoke()
                        }
                    ) {
                        Text("Trust & Continue")
                    }
                }

                is HostPluginRegistry.PluginInstallState.InstalledTrusted -> {
                    Button(onClick = {
                        onPluginReady?.invoke()
                        onDismiss()
                    }) {
                        Text("Continue")
                    }
                }

                is HostPluginRegistry.PluginInstallState.Untrusted -> {
                    Button(onClick = { HostPluginRegistry.openUninstallOrDetails(context, current.packageName) }) {
                        Text("Uninstall")
                    }
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val installed = state
                if (installed is HostPluginRegistry.PluginInstallState.InstalledTrusted) {
                    if (installed.viaUserConsent) {
                        TextButton(onClick = {
                            HostPluginRegistry.revokeApproval(context, installed.packageName)
                            state = HostPluginRegistry.inspect(context, plugin)
                        }) {
                            Text("Revoke Trust")
                        }
                    }
                    TextButton(onClick = {
                        HostPluginRegistry.openUninstallOrDetails(context, installed.packageName)
                    }) {
                        Text("Uninstall")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }
        }
    )
}
