package com.techflyers.compose.file.explorer.screen.preferences.ui

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HistoryEdu
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import com.techflyers.compose.file.explorer.common.appJson
import com.techflyers.compose.file.explorer.screen.main.model.GithubRelease
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.BuildConfig
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.common.showMsg
import com.techflyers.compose.file.explorer.screen.main.ui.AppInfoDialog

private data class OssLicenseEntry(
    val name: String,
    val version: String,
    val license: String
)

private data class FaqEntry(
    val question: String,
    val answer: String
)

private data class ChangelogEntry(
    val version: String,
    val notes: List<String>
)

private val ossLibraries = listOf(
    OssLicenseEntry("AndroidX Core / AppCompat / Activity / Lifecycle", "1.19 / 1.8 / 1.13 / 2.11", "Apache-2.0"),
    OssLicenseEntry("Jetpack Compose BOM / Foundation / Material 3", "2026.12.00", "Apache-2.0"),
    OssLicenseEntry("AndroidX DataStore Preferences", "1.3.0", "Apache-2.0"),
    OssLicenseEntry("AndroidX Media3 (ExoPlayer / UI / Transformer)", "1.11.1", "Apache-2.0"),
    OssLicenseEntry("AndroidX WorkManager / Palette / ProfileInstaller", "2.12 / 1.1 / 1.4", "Apache-2.0"),
    OssLicenseEntry("Kotlinx Serialization JSON", "1.13.0", "Apache-2.0"),
    OssLicenseEntry("OkHttp & Okio", "5.5.1 / 3.18.2", "Apache-2.0"),
    OssLicenseEntry("Coil 3 (Compose, GIF, SVG, Video)", "3.6.3", "Apache-2.0"),
    OssLicenseEntry("jxl-coder-coil", "2.6.1", "Apache-2.0 / BSD-3-Clause"),
    OssLicenseEntry("avif-coder-coil", "3.0.0", "Apache-2.0 / BSD-2-Clause"),
    OssLicenseEntry("Telephoto zoomable-image-coil3", "0.19.0", "Apache-2.0"),
    OssLicenseEntry("SimpleStorage (anggrayudi)", "3.1.0", "Apache-2.0"),
    OssLicenseEntry("Cascade Compose", "2.3.0", "Apache-2.0"),
    OssLicenseEntry("Compose SwipeBox", "1.4.0", "Apache-2.0"),
    OssLicenseEntry("Reorderable (sh.calvin)", "3.1.0", "Apache-2.0"),
    OssLicenseEntry("Sora Editor (Core, Java, TextMate)", "0.23.6", "LGPL-2.1"),
    OssLicenseEntry("CommonMark (+ GFM & extensions)", "0.33.0", "BSD-2-Clause"),
    OssLicenseEntry("zip4j", "2.11.6", "Apache-2.0"),
    OssLicenseEntry("Apache Commons Compress & Commons Net", "1.28.0 / 3.13.0", "Apache-2.0"),
    OssLicenseEntry("XZ for Java (tukaani)", "1.12", "Public Domain (0BSD)"),
    OssLicenseEntry("smbj", "0.15.0", "Apache-2.0"),
    OssLicenseEntry("smbj-rpc (rapid7 dcerpc)", "0.12.13", "MIT"),
    OssLicenseEntry("SSHJ", "0.41.2", "Apache-2.0"),
    OssLicenseEntry("RTFParserKit", "1.16.0", "Apache-2.0"),
    OssLicenseEntry("LibVLC Android", "3.7.8", "LGPL-2.1+"),
    OssLicenseEntry("Filament (3D Viewer)", "1.82.0", "Apache-2.0"),
    OssLicenseEntry("ONNX Runtime Android", "1.23.2", "MIT"),
    if (BuildConfig.DISTRIBUTION_FLAVOR == "fdroid") {
        OssLicenseEntry("Tesseract4Android", "4.9.0", "Apache-2.0")
    } else {
        OssLicenseEntry("Google ML Kit Text Recognition", "16.0.1", "Google ML Kit Terms")
    },
    OssLicenseEntry("Android apksig", "9.5.3", "Apache-2.0"),
    OssLicenseEntry("desugar_jdk_libs", "2.1.5", "GPL-2.0 w/ Classpath Exception")
)

private val faqEntries = listOf(
    FaqEntry(
        question = "Why can't I open Android/data or Android/obb?",
        answer = "Modern Android versions restrict direct access to app private folders. Grant Shizuku permission in Preferences → Shizuku & Root, or use the system Files app fallback when prompted."
    ),
    FaqEntry(
        question = "Why does Recents feel slow on older devices?",
        answer = "Recents now defaults to 500 items instead of Unlimited. Open Preferences → Recent Files and run Auto-tune for this device to adjust limits, thumbnails, and deep scanning automatically."
    ),
    FaqEntry(
        question = "How do I pinch-resize folders and Gallery previews?",
        answer = "Spread two fingers apart to enlarge previews / reduce columns, or pinch together to show more columns and compact items. Works in List, Grid, Gallery, and Detailed modes."
    ),
    FaqEntry(
        question = "How do I reset all open tabs back to my startup tabs?",
        answer = "Long-press the '+' button in the tab bar (or single-row toolbar) and confirm Reset to startup tabs."
    ),
    FaqEntry(
        question = "How do I unhide files I hid manually?",
        answer = "Open Preferences → File List → Manually Hidden Items to inspect and unhide individual entries or clear them all."
    ),
    FaqEntry(
        question = "Why did an SMB share fail with Access Denied?",
        answer = "Windows 10/11 servers with Enforce Encryption require SMBv3 encryption. Prism automatically retries with SMBv3 encryption enabled, and you can also toggle it per connection in Remote Connection settings."
    ),
    FaqEntry(
        question = "How do I swipe through images and videos together?",
        answer = "Open any image, video, or audio file from a folder, Categories, or Recents. Prism shares your current tab's filtered and sorted list across viewers so you can swipe seamlessly."
    )
)

private val changelogEntries = listOf(
    ChangelogEntry(
        version = "v2.7+ (Current)",
        notes = listOf(
            "Long-press '+' to reset tabs to startup tabs; default focused startup tab; startup tab root acts as Back exit point (#182).",
            "Smoother extreme-left edge swipe to open sidebar; open bookmarks in new tab; free drag-and-drop reorder for drawer bookmarks & sections (#193); fixed unhiding Preferences/About App (#166).",
            "Added Gallery and Detailed display modes everywhere, 1–2 grid column counts (#173), independent per-mode column counts (#189), top Gallery badges, and pinch-to-resize in every mode (#174).",
            "Universal sorted media queue & seamless cross-media swiping across Image, Video, and Audio viewers.",
            "Image viewer: brightness retention & 100% max fix, 3-step double-tap zoom (#176), quick-zoom swipe-down fix (#181), infinite looping, persistent locks/zoom/rotation, edge-tap toggle, two-finger rotate (#190), transparent nav bar (#191), and auto-hide status bar (#192).",
            "Video player: keep screen on (#196), center double-tap zoom + drag smooth zoom (#177), long-press 2× speed (#178), two-finger rotate (#190), and system orientation override (#180).",
            "Audio player: fixed dark-mode Play/Pause contrast and added long-press artwork to restart track (#179).",
            "Preferences: collapsed by default with remembered state (#188) and expand/collapse-all toggle, standalone About section, safe preference import validation, default 500 recent limit (#175), and dynamic device-capacity tuner.",
            "File ops & SMB: fixed QuickSort 'Apply to this folder only', fixed Type sort folder ordering & instant refresh (#194), copy .txt/.md contents (#184), manual Hide/Unhide (#185), long-press Paste/Move all (#186), multi-tab copy/move (#187), SMBv3 encryption (#195), hide admin ($) shares (#197), live SMB status (#198), and #/% path safety (#199)."
        )
    ),
    ChangelogEntry(
        version = "v2.7",
        notes = listOf(
            "Converted Tectonic LaTeX engine to on-demand download model.",
            "Added adaptive large-screen layouts across media and document viewers.",
            "Added Recent Files startup tab and media gesture enhancements (#144–#148)."
        )
    ),
    ChangelogEntry(
        version = "v2.6",
        notes = listOf(
            "Added external USB/OTG drive support, NTFS, MuPDF, smbj SMB client, tree view, search upgrades, 3D viewer, and LibVLC fallback (#119–#143)."
        )
    )
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AboutContainer() {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var showAppInfoDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showLicensesDialog by remember { mutableStateOf(false) }
    var showFaqDialog by remember { mutableStateOf(false) }
    var showChangelogDialog by remember { mutableStateOf(false) }
    var latestGithubRelease by remember { mutableStateOf<GithubRelease?>(null) }
    var isLoadingChangelog by remember { mutableStateOf(false) }
    var changelogError by remember { mutableStateOf<String?>(null) }
    var changelogRetryNonce by remember { mutableStateOf(0) }

    if (showAppInfoDialog) {
        AppInfoDialog(
            show = true,
            onDismiss = { showAppInfoDialog = false },
            hasNewUpdate = BuildConfig.DISTRIBUTION_FLAVOR == "github" && globalClass.mainActivityManager.newUpdate != null
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text("Privacy Policy") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Prism File Explorer + is offline-first and respects your privacy.",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    val networkClause = if (BuildConfig.DISTRIBUTION_FLAVOR == "github") {
                        "remote servers (SMB/FTP/SFTP/WebDAV), update checks against GitHub Releases, or optional on-demand engine downloads."
                    } else {
                        "remote servers (SMB/FTP/SFTP/WebDAV) or optional on-demand engine downloads."
                    }
                    Text(
                        text = "• No analytics, tracking, telemetry, or advertising SDKs are included.\n" +
                            "• Your files, bookmarks, tags, hidden lists, and preferences stay exclusively on your device.\n" +
                            "• Network access is used only when you explicitly initiate it: $networkClause\n" +
                            "• Remote server passwords are encrypted at rest with Android Keystore AES-256-GCM.\n" +
                            "• Storage, Shizuku, and USB permissions are requested strictly to browse and manage files you select.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) { Text("Close") }
            }
        )
    }

    if (showLicensesDialog) {
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            title = { Text("Open-Source Libraries") },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(ossLibraries) { lib ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = lib.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "v${lib.version} • ${lib.license}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider(modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicensesDialog = false }) { Text("Close") }
            }
        )
    }

    if (showFaqDialog) {
        AlertDialog(
            onDismissRequest = { showFaqDialog = false },
            title = { Text("FAQ") },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(faqEntries) { entry ->
                        var open by remember { mutableStateOf(false) }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { open = !open }
                                .padding(vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = entry.question,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            AnimatedVisibility(visible = open) {
                                Text(
                                    text = entry.answer,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                            HorizontalDivider(modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFaqDialog = false }) { Text("Close") }
            }
        )
    }

    if (showChangelogDialog) {
        LaunchedEffect(showChangelogDialog, changelogRetryNonce) {
            if (latestGithubRelease == null && !isLoadingChangelog) {
                isLoadingChangelog = true
                changelogError = null
                val result = withContext(Dispatchers.IO) { fetchLatestGithubRelease() }
                latestGithubRelease = result.getOrNull()
                if (result.isFailure) {
                    changelogError = "Could not fetch latest tag from GitHub. Showing bundled notes."
                }
                isLoadingChangelog = false
            }
        }
        val hasRemoteMarkdown = latestGithubRelease?.let { hasRenderableMarkdown(it.body) } == true
        AlertDialog(
            onDismissRequest = { showChangelogDialog = false },
            title = {
                Text(
                    latestGithubRelease?.tagName?.takeIf { it.isNotBlank() }
                        ?.let { "Changelog ($it)" } ?: "Changelog"
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isLoadingChangelog) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                text = "Loading latest release notes from GitHub…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (changelogError != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = changelogError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { changelogRetryNonce++ }) {
                                Text("Retry")
                            }
                        }
                    } else if (latestGithubRelease != null && !hasRemoteMarkdown) {
                        val tag = latestGithubRelease?.tagName?.takeIf { it.isNotBlank() } ?: "latest release"
                        Text(
                            text = "No release notes were published for $tag. Showing bundled notes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val release = latestGithubRelease
                        if (release != null && hasRemoteMarkdown) {
                            item {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = release.tagName + (release.publishedAt.takeIf { it.length >= 10 }?.let { " • ${it.take(10)}" } ?: ""),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    ChangelogMarkdown(markdown = release.body)
                                }
                            }
                        }
                        items(changelogEntries) { entry ->
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = entry.version,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                entry.notes.forEach { note ->
                                    Text(
                                        text = "• $note",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(bottom = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showChangelogDialog = false }) { Text("Close") }
            }
        )
    }

    Container(
        sectionId = "about",
        title = stringResource(R.string.about),
        icon = Icons.Rounded.Info
    ) {
        val pkgInfo = remember(context) {
            runCatching {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }.getOrNull()
        }
        val versionCode = pkgInfo?.let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong()
        } ?: 0L
        val versionLabel = "v${pkgInfo?.versionName ?: "?"} ($versionCode)"
        Surface(
            color = Color.Transparent,
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { showAppInfoDialog = true },
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        val infoText = buildDiagnosticsReport(context)
                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cb?.setPrimaryClip(ClipData.newPlainText("Prism Diagnostics", infoText))
                        showMsg("Copied version, OS & plugin info to clipboard")
                    }
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${stringResource(R.string.app_name)} $versionLabel",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = if (BuildConfig.DISTRIBUTION_FLAVOR == "github") {
                            "Tap for app info & updates • Long-press to copy version, OS & plugins"
                        } else {
                            "Tap for app info • Long-press to copy version, OS & plugins"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (BuildConfig.DISTRIBUTION_FLAVOR == "github") {
            PreferenceDivider()

            PreferenceItem(
                label = "Check for Updates",
                supportingText = "Check GitHub Releases for newer versions",
                icon = Icons.Rounded.Update,
                onClick = {
                    globalClass.mainActivityManager.checkForUpdate()
                    showAppInfoDialog = true
                }
            )
        }

        PreferenceDivider()

        PreferenceItem(
            label = "Changelog",
            supportingText = "See what changed in recent versions",
            icon = Icons.Rounded.HistoryEdu,
            onClick = { showChangelogDialog = true }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "FAQ",
            supportingText = "Common questions about permissions, viewers, gestures & SMB",
            icon = Icons.Rounded.Quiz,
            onClick = { showFaqDialog = true }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Open-Source Libraries",
            supportingText = "Third-party libraries and their licenses",
            icon = Icons.Rounded.Code,
            onClick = { showLicensesDialog = true }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Privacy Policy",
            supportingText = "Offline-first commitment and permission disclosures",
            icon = Icons.Rounded.Policy,
            onClick = { showPrivacyDialog = true }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Source Code",
            supportingText = "View the Prism File Explorer repository on GitHub",
            icon = Icons.Rounded.Code,
            onClick = {
                runCatching {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://github.com/techflyers/Prism-File-Explorer")
                        )
                    )
                }.onFailure {
                    showMsg("No browser found to open GitHub")
                }
            }
        )

        PreferenceDivider()

        PreferenceItem(
            label = "Bug Report",
            supportingText = "Copy logs (if any) and open GitHub Issues",
            icon = Icons.Rounded.BugReport,
            onClick = {
                scope.launch {
                    val logs = withContext(Dispatchers.IO) {
                        globalClass.logger.exportLogsForBugReport()
                    }
                    if (!logs.isNullOrBlank()) {
                        val payload = formatBugReportPayload(
                            diagnostics = buildDiagnosticsReport(context),
                            logs = logs
                        )
                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cb?.setPrimaryClip(ClipData.newPlainText("Prism Bug Report", payload))
                        showMsg("Copied logs & device info to clipboard")
                    } else {
                        showMsg("No logs found — opening GitHub Issues")
                    }
                    runCatching {
                        context.startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/techflyers/Prism-File-Explorer/issues")
                            )
                        )
                    }.onFailure {
                        showMsg("No browser found to open GitHub Issues")
                    }
                }
            }
        )
    }
}

private fun buildDiagnosticsReport(context: Context): String {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val memInfo = ActivityManager.MemoryInfo()
    am?.getMemoryInfo(memInfo)
    val ramGb = String.format(java.util.Locale.US, "%.1f GB", memInfo.totalMem / (1024.0 * 1024.0 * 1024.0))
    val plugins = detectInstalledPlugins(context)
    val pkgInfo = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0)
    }.getOrNull()
    val versionCode = pkgInfo?.let {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong()
    } ?: 0L
    return buildString {
        appendLine("App: ${context.getString(R.string.app_name)}")
        appendLine("Version: ${pkgInfo?.versionName ?: "?"} ($versionCode)")
        appendLine("Package: ${context.packageName}")
        appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
        appendLine("RAM: $ramGb (${Runtime.getRuntime().availableProcessors()} cores)")
        if (plugins.isNotEmpty()) {
            appendLine("Installed plugins:")
            plugins.forEach { appendLine("  - $it") }
        } else {
            appendLine("Installed plugins: none")
        }
    }.trim()
}

internal val PRISM_PLUGIN_PACKAGE_PREFIXES = listOf(
    "com.techflyers.prism.plugin.",
    "com.techflyers.compose.file.explorer.plugin."
)

internal fun isPrismPluginPackage(packageName: String): Boolean =
    PRISM_PLUGIN_PACKAGE_PREFIXES.any { packageName.startsWith(it) }

internal fun formatBugReportPayload(diagnostics: String, logs: String): String =
    buildString {
        appendLine(diagnostics.trim())
        appendLine()
        appendLine(logs.trim())
    }.trim()

internal fun parseReleaseBodyLines(body: String): List<String> =
    body.lineSequence()
        .map { it.trim().removePrefix("- ").removePrefix("* ").removePrefix("• ").trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .toList()

private fun fetchLatestGithubRelease(): Result<GithubRelease> = runCatching {
    val connection = (URL("https://api.github.com/repos/techflyers/Prism-File-Explorer/releases/latest")
        .openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 10000
        readTimeout = 6000
        setRequestProperty("Accept", "application/vnd.github.v3+json")
        setRequestProperty("User-Agent", "Prism-File-Explorer")
    }
    try {
        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            error("HTTP ${connection.responseCode}")
        }
        val text = connection.inputStream.bufferedReader().use { it.readText() }
        appJson.decodeFromString<GithubRelease>(text)
    } finally {
        connection.disconnect()
    }
}

@Suppress("DEPRECATION")
private fun detectInstalledPlugins(context: Context): List<String> {
    return try {
        val pm = context.packageManager
        val pkgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
        } else {
            pm.getInstalledPackages(0)
        }
        pkgs.filter { isPrismPluginPackage(it.packageName) }
            .distinctBy { it.packageName }
            .map { info ->
                val ver = info.versionName ?: "?"
                "${info.packageName} ($ver)"
            }
            .sorted()
    } catch (_: Exception) {
        emptyList()
    }
}
