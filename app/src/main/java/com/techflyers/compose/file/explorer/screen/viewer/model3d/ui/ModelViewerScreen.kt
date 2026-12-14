@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.techflyers.compose.file.explorer.screen.viewer.model3d.ui

import android.content.Intent
import android.net.Uri
import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.ExtendedMetadataSheet
import com.techflyers.compose.file.explorer.screen.viewer.model3d.ModelViewerInstance
import com.techflyers.compose.file.explorer.screen.viewer.model3d.engine.FilamentDownloadDialog
import com.techflyers.compose.file.explorer.screen.viewer.model3d.model.BackdropPreset
import com.techflyers.compose.file.explorer.screen.viewer.model3d.model.CameraPreset
import com.techflyers.compose.file.explorer.screen.viewer.model3d.model.ModelViewerState
import com.techflyers.compose.file.explorer.screen.viewer.model3d.model.UnitScaleMode
import java.io.File
import java.text.NumberFormat
import java.util.Locale

@Composable
fun ModelViewerScreen(
    instance: ModelViewerInstance,
    onBackPressed: () -> Unit,
    onToggleSystemBars: (Boolean) -> Unit,
    onOpenAsText: (Uri) -> Unit,
    onCaptureScreenshot: (SurfaceView?, String) -> Unit,
    onDelete: (Uri) -> Boolean
) {
    val context = LocalContext.current
    val state by instance.state.collectAsState()
    val payload by instance.loadedPayload.collectAsState()
    val activeUri by instance.activeUri.collectAsState()

    var surfaceViewRef by remember { mutableStateOf<SurfaceView?>(null) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        instance.loadModel(context)
    }

    LaunchedEffect(state.showChrome) {
        onToggleSystemBars(state.showChrome)
    }

    val fgColor = if (state.backdropPreset.isLight) Color(0xFF16191D) else Color.White
    val subFgColor = fgColor.copy(alpha = 0.72f)
    val bgHex = state.backdropPreset.clearRgb
    val fallbackBg = Color(bgHex[0].toFloat(), bgHex[1].toFloat(), bgHex[2].toFloat(), 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(fallbackBg)
    ) {
        if (payload != null || state.isLoaded) {
            ModelViewportView(
                state = state,
                payload = payload,
                instance = instance,
                onSurfaceViewReady = { surfaceViewRef = it },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Loading indicator
        if (state.isLoading) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                Text(
                    text = "Preparing 3D mesh…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = fgColor
                )
            }
        }

        // Error state
        state.errorMessage?.takeIf { !state.showEngineDownloadDialog }?.let { err ->
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(34.dp)
                    )
                    Text(
                        text = "Unable to Open 3D Model",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.canOpenAsText) {
                            OutlinedButton(onClick = { onOpenAsText(activeUri) }) {
                                Text("Open as Text")
                            }
                        }
                        Button(onClick = { instance.loadModel(context) }) {
                            Text("Retry")
                        }
                    }
                }
            }
        }

        // Immersive Top Overlay
        AnimatedVisibility(
            visible = state.showChrome,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.62f), Color.Transparent)
                        )
                    )
                    .windowInsetsPadding(
                        WindowInsets.systemBars.union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBackPressed) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val statLine = remember(state.formatLabel, state.triangleCount, state.vertexCount) {
                            val nf = NumberFormat.getIntegerInstance(Locale.getDefault())
                            if (state.triangleCount > 0) {
                                "${state.formatLabel} • ${nf.format(state.triangleCount)} tris • ${nf.format(state.vertexCount)} verts"
                            } else {
                                state.formatLabel
                            }
                        }
                        Text(
                            text = statLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { onCaptureScreenshot(surfaceViewRef, state.title) }) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = "Screenshot", tint = Color.White)
                    }
                    IconButton(onClick = { instance.setMetadataVisible(true) }) {
                        Icon(Icons.Rounded.DataObject, contentDescription = "Metadata", tint = Color.White)
                    }
                    IconButton(onClick = { shareModelUri(context, activeUri) }) {
                        Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.share), tint = Color.White)
                    }
                    IconButton(onClick = { openModelWith(context, activeUri) }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = stringResource(R.string.open_with), tint = Color.White)
                    }
                    IconButton(onClick = { showDeleteDialog = true }) {
                        Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.delete), tint = Color(0xFFFF8A80))
                    }
                }
            }
        }

        // Immersive Bottom Controls Dock
        AnimatedVisibility(
            visible = state.showChrome && !state.showEngineDownloadDialog,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                        )
                    )
                    .windowInsetsPadding(
                        WindowInsets.systemBars.union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // glTF Animation Timeline Bar
                if (state.animationNames.isNotEmpty()) {
                    AnimationTransportBar(
                        state = state,
                        onTogglePlay = { instance.toggleAnimationPlaying() },
                        onSeek = { instance.seekAnimation(it) },
                        onToggleLoop = { instance.toggleAnimationLoop() },
                        onSelectClip = { idx ->
                            instance.selectAnimation(idx, state.animationDurationSec)
                        }
                    )
                }

                // Camera Presets Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CameraPreset.entries.forEach { preset ->
                        val selected = state.activeCameraPreset == preset
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.16f),
                            modifier = Modifier.clickable { instance.selectPreset(preset) }
                        ) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // Main Quick-Action Pill Bar
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color.Black.copy(alpha = 0.62f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.playlist.size > 1) {
                            IconButton(onClick = { instance.previousModel(context) }) {
                                Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous", tint = Color.White)
                            }
                        }
                        IconButton(onClick = { instance.selectPreset(CameraPreset.FIT_ISO) }) {
                            Icon(Icons.Rounded.CenterFocusStrong, contentDescription = "Reset View", tint = Color.White)
                        }
                        IconButton(onClick = { instance.toggleAutoRotate() }) {
                            Icon(
                                imageVector = Icons.Rounded.Autorenew,
                                contentDescription = "Auto Rotate",
                                tint = if (state.autoRotate) MaterialTheme.colorScheme.primary else Color.White
                            )
                        }
                        if (state.hasGyroSensor) {
                            IconButton(onClick = { instance.toggleGyro() }) {
                                Icon(
                                    imageVector = Icons.Rounded.ScreenRotation,
                                    contentDescription = "Gyro Orbit",
                                    tint = if (state.gyroEnabled) MaterialTheme.colorScheme.primary else Color.White
                                )
                            }
                        }
                        IconButton(onClick = { instance.toggleGrid() }) {
                            Icon(
                                imageVector = Icons.Rounded.GridOn,
                                contentDescription = "Toggle Grid",
                                tint = if (state.showGrid) MaterialTheme.colorScheme.primary else Color.White
                            )
                        }
                        IconButton(onClick = { instance.setInspectorVisible(true) }) {
                            Icon(Icons.Rounded.Tune, contentDescription = "Scene & Lighting", tint = Color.White)
                        }
                        if (state.playlist.size > 1) {
                            IconButton(onClick = { instance.nextModel(context) }) {
                                Icon(Icons.Rounded.ChevronRight, contentDescription = "Next", tint = Color.White)
                            }
                        }
                    }
                }
            }
        }

        // Engine On-Demand Download Prompt
        if (state.showEngineDownloadDialog) {
            FilamentDownloadDialog(
                canOpenAsText = state.canOpenAsText,
                onOpenAsText = { onOpenAsText(activeUri) },
                onInstalledReady = { instance.onEngineInstalledReady(context) },
                onDismiss = {
                    instance.dismissDownloadDialog()
                    if (!state.isLoaded) onBackPressed()
                }
            )
        }

        // Scene & Lighting Inspector Sheet
        if (state.showInspectorSheet) {
            ModalBottomSheet(
                onDismissRequest = { instance.setInspectorVisible(false) },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ) {
                SceneInspectorSheetContent(state = state, instance = instance)
            }
        }

        // Metadata Sheet
        if (state.showMetadataSheet) {
            ExtendedMetadataSheet(
                uri = activeUri,
                displayNameHint = state.title,
                onDismiss = { instance.setMetadataVisible(false) }
            )
        }

        if (showDeleteDialog) {
            AlertDialog(
                onDismissRequest = { showDeleteDialog = false },
                title = { Text(stringResource(R.string.delete_confirmation)) },
                text = { Text("Delete \"${state.title}\"?") },
                confirmButton = {
                    TextButton(onClick = {
                        showDeleteDialog = false
                        if (onDelete(activeUri)) {
                            onBackPressed()
                        }
                    }) {
                        Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteDialog = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            )
        }
    }
}

@Composable
private fun AnimationTransportBar(
    state: ModelViewerState,
    onTogglePlay: () -> Unit,
    onSeek: (Float) -> Unit,
    onToggleLoop: () -> Unit,
    onSelectClip: (Int) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.Black.copy(alpha = 0.62f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = onTogglePlay, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = if (state.isAnimationPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White
                    )
                }
                Slider(
                    value = state.animationCurrentSec.coerceIn(0f, state.animationDurationSec.coerceAtLeast(0.01f)),
                    onValueChange = onSeek,
                    valueRange = 0f..state.animationDurationSec.coerceAtLeast(0.01f),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = String.format(Locale.US, "%.1fs / %.1fs", state.animationCurrentSec, state.animationDurationSec),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White
                )
                IconButton(onClick = onToggleLoop, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Repeat,
                        contentDescription = "Loop",
                        tint = if (state.isAnimationLooping) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.55f)
                    )
                }
            }
            if (state.animationNames.size > 1) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.animationNames.forEachIndexed { index, clipName ->
                        FilterChip(
                            selected = index == state.selectedAnimationIndex,
                            onClick = { onSelectClip(index) },
                            label = { Text(clipName, maxLines = 1) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SceneInspectorSheetContent(
    state: ModelViewerState,
    instance: ModelViewerInstance
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "3D Scene & Studio Lighting",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )

        Text("Backdrop", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BackdropPreset.entries.forEach { preset ->
                FilterChip(
                    selected = state.backdropPreset == preset,
                    onClick = { instance.setBackdrop(preset) },
                    label = { Text(preset.label) }
                )
            }
        }

        Column {
            Text(
                text = "Ambient IBL Intensity (${(state.iblIntensity / 1000f).toInt()}k lux)",
                style = MaterialTheme.typography.labelMedium
            )
            Slider(
                value = state.iblIntensity,
                onValueChange = { instance.setIblIntensity(it) },
                valueRange = 5_000f..80_000f
            )
        }

        Column {
            Text(
                text = "Key Light Azimuth (${state.lightAngleDeg.toInt()}°)",
                style = MaterialTheme.typography.labelMedium
            )
            Slider(
                value = state.lightAngleDeg,
                onValueChange = { instance.setLightAngle(it) },
                valueRange = 0f..360f
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Studio Reference Grid", style = MaterialTheme.typography.bodyMedium)
            Switch(checked = state.showGrid, onCheckedChange = { instance.toggleGrid() })
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Directional Shadows", style = MaterialTheme.typography.bodyMedium)
            Switch(checked = state.showShadows, onCheckedChange = { instance.toggleShadows() })
        }

        Text("Display Scale", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            UnitScaleMode.entries.forEach { mode ->
                FilterChip(
                    selected = state.unitScale == mode,
                    onClick = { instance.setUnitScale(mode) },
                    label = { Text(mode.label) }
                )
            }
        }

        if (state.materialVariants.isNotEmpty()) {
            Text("Material Variants", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                state.materialVariants.forEachIndexed { idx, variant ->
                    FilterChip(
                        selected = state.selectedVariantIndex == idx,
                        onClick = { instance.selectMaterialVariant(idx) },
                        label = { Text(variant) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

private fun shareModelUri(context: android.content.Context, uri: Uri) {
    val shareUri = resolveShareableUri(context, uri)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "application/octet-stream"
        putExtra(Intent.EXTRA_STREAM, shareUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.share)))
    }.onFailure {
        globalClass.showMsg(R.string.no_app_can_open_file)
    }
}

private fun openModelWith(context: android.content.Context, uri: Uri) {
    val openUri = resolveShareableUri(context, uri)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(openUri, "model/*")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.open_with)))
    }.onFailure {
        globalClass.showMsg(R.string.no_app_can_open_file)
    }
}

private fun resolveShareableUri(context: android.content.Context, uri: Uri): Uri {
    if (uri.scheme == "file") {
        val file = uri.path?.let { File(it) }
        if (file != null && file.exists()) {
            return runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
            }.getOrDefault(uri)
        }
    }
    return uri
}
