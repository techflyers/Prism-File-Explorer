package com.techflyers.compose.file.explorer.screen.viewer.image.ui

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.webkit.MimeTypeMap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.VerticalDivider
import coil3.compose.AsyncImage
import com.techflyers.compose.file.explorer.common.ui.LocalAdaptiveLayout
import java.io.File
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.common.emptyString
import com.techflyers.compose.file.explorer.common.isValidAsFileName
import com.techflyers.compose.file.explorer.common.joinFileName
import com.techflyers.compose.file.explorer.common.splitFileName
import com.techflyers.compose.file.explorer.common.ui.FilenameExtensionInput
import com.techflyers.compose.file.explorer.common.ui.Space
import com.techflyers.compose.file.explorer.common.ui.autoShowKeyboard
import com.techflyers.compose.file.explorer.screen.main.MainActivity
import com.techflyers.compose.file.explorer.screen.main.tab.files.FilesTab
import com.techflyers.compose.file.explorer.screen.main.tab.files.holder.LocalFileHolder
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.ExtendedMetadataSheet
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.BorderOuter
import androidx.compose.material.icons.filled.Brightness5
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FilterCenterFocus
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Height
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.WidthFull
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import coil3.BitmapImage
import coil3.Image
import coil3.request.ImageRequest
import coil3.toBitmap
import com.techflyers.compose.file.explorer.App.Companion.logger
import com.techflyers.compose.file.explorer.R
import com.techflyers.compose.file.explorer.coil.image.MagickImageDecoder
import com.techflyers.compose.file.explorer.screen.preferences.constant.ImageDecoderMode
import com.techflyers.compose.file.explorer.screen.viewer.ViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.image.ImageEditorActivity
import com.techflyers.compose.file.explorer.screen.viewer.image.ImageViewerActivity
import com.techflyers.compose.file.explorer.screen.viewer.image.ImageViewerInstance
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.EpsPreviewExtractor
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.MagickDownloadDialog
import com.techflyers.compose.file.explorer.screen.viewer.image.magick.MagickEngine
import com.techflyers.compose.file.explorer.screen.viewer.image.misc.ImageErrorPolicy
import com.techflyers.compose.file.explorer.screen.viewer.image.misc.ImageInfo
import com.techflyers.compose.file.explorer.screen.viewer.image.misc.ImageInfo.Companion.extractImageInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import me.saket.telephoto.zoomable.DoubleClickToZoomListener
import me.saket.telephoto.zoomable.OverzoomEffect
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState
import com.techflyers.compose.file.explorer.screen.viewer.archive.ArchiveMediaQueueManager

private enum class ImageRenderBackend {
    UNKNOWN,
    HW,
    SW_BUILTIN,
    SW_MAGICK
}

private data class ImageTopBarAction(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val tint: Color? = null,
    val badgeText: String? = null,
    val isDestructive: Boolean = false,
    val onClick: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageViewerScreen(instance: ImageViewerInstance) {
    val defaultColor = MaterialTheme.colorScheme.surface
    var dominantColor by remember { mutableStateOf(defaultColor) }
    var secondaryColor by remember { mutableStateOf(defaultColor) }
    val imageBackgroundColors = listOf(Color.Transparent, Color.White, Color.Gray, Color.Black)
    var currentImageBackgroundColorIndex by remember { mutableIntStateOf(0) }
    val adaptive = LocalAdaptiveLayout.current
    val isLargeLandscape = adaptive.isLargeScreenLandscape
    var showControls by remember { mutableStateOf(true) }
    var showInfo by remember { mutableStateOf(false) }
    var showFullExifSheet by remember { mutableStateOf(false) }
    var showDeleteConfirmation by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showConvertFormatDialog by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    var imageInfo by remember { mutableStateOf<ImageInfo?>(null) }
    var rotationAngle by remember { mutableFloatStateOf(0f) }
    var imageDimensions by remember { mutableStateOf("" to "") }
    var contentScale by remember { mutableStateOf(ContentScale.Fit) }
    val context = LocalContext.current

    val prefs = globalClass.preferencesManager
    val imageDecoderMode = remember { ImageDecoderMode.fromOrdinal(prefs.imageDecoderMode) }
    val magickFallbackPolicy = remember { prefs.magickFallbackPolicy }
    val forceMagickSwGlobal = remember { imageDecoderMode == ImageDecoderMode.MAGICK }
    val forceMagickIntent = remember(instance.id) { instance.preferMagick }
    val forceMagickByUri = remember { mutableStateMapOf<String, Boolean>() }
    val bypassMagickByUri = remember { mutableStateMapOf<String, Boolean>() }
    val usingMagickByUri = remember { mutableStateMapOf<String, Boolean>() }
    val renderBackendByUri = remember { mutableStateMapOf<String, ImageRenderBackend>() }
    val frameIndexByUri = remember { mutableStateMapOf<String, Int>() }
    val frameCountByUri = remember { mutableStateMapOf<String, Int>() }
    var showMagickDownloadDialog by remember { mutableStateOf(false) }
    var magickPromptReason by remember { mutableStateOf<String?>(null) }
    var magickRetryNonce by remember { mutableIntStateOf(0) }

    val scope = rememberCoroutineScope()
    var imageUris by remember { mutableStateOf(instance.imageList.ifEmpty { listOf(instance.uri) }) }
    var imagePaths by remember { mutableStateOf(instance.imagePaths) }
    val imageList = imageUris
    val pagerState = rememberPagerState(
        initialPage = instance.initialIndex.coerceIn(0, (imageList.size - 1).coerceAtLeast(0)),
        pageCount = { imageList.size }
    )

    val safeIndex = pagerState.currentPage.coerceIn(0, (imageList.size - 1).coerceAtLeast(0))
    val currentUri = imageList.getOrNull(safeIndex)
    val currentResolvedPath = imagePaths.getOrNull(safeIndex) ?: imageInfo?.path ?: (context as? ImageViewerActivity)?.let { ImageViewerActivity.resolveFilePath(it, currentUri ?: instance.uri) }

    val archiveSession = remember { (context as? ImageViewerActivity)?.intent?.let { ArchiveMediaQueueManager.getOrCreateSession(it) } }

    LaunchedEffect(pagerState.currentPage, archiveSession) {
        archiveSession?.let { session ->
            ArchiveMediaQueueManager.prefetchWindow(session, pagerState.currentPage, windowSize = 3)
        }
    }

    if (imageList.isEmpty() || currentUri == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        )
        return
    }

    LaunchedEffect(currentUri) {
        rotationAngle = 0f
        imageDimensions = "" to ""
        val resolvedPath = imagePaths.getOrNull(safeIndex)
        withContext(Dispatchers.IO) {
            val info = extractImageInfo(currentUri, explicitPath = resolvedPath)
            withContext(Dispatchers.Main) {
                imageInfo = info
                if (info.dimensions.contains("×")) {
                    val parts = info.dimensions.split("×").map { it.trim() }
                    if (parts.size == 2) {
                        imageDimensions = parts[0] to parts[1]
                    }
                }
            }
        }
    }

    LaunchedEffect(imageDimensions, imageInfo) {
        if (imageDimensions.first.isNotEmpty() && imageDimensions.second.isNotEmpty()) {
            val newDims = "${imageDimensions.first} × ${imageDimensions.second}"
            if (imageInfo != null && imageInfo?.dimensions != newDims) {
                imageInfo = imageInfo?.copy(dimensions = newDims)
            }
        }
    }

    // Vertical brightness swipe gesture state
    var viewerHeight by remember { mutableIntStateOf(0) }
    var isCurrentPageZoomed by remember { mutableStateOf(false) }
    var showBrightnessHud by remember { mutableStateOf(false) }
    var isAdjustingBrightness by remember { mutableStateOf(false) }
    var brightnessHudCount by remember { mutableIntStateOf(0) }
    var brightnessHudValue by remember { mutableFloatStateOf(0.5f) }
    var brightnessAccumulated by remember { mutableFloatStateOf(0.5f) }
    var brightnessSystem by remember { mutableFloatStateOf(0.5f) }
    var brightnessIsAutomatic by remember { mutableStateOf(false) }
    var brightnessReachedAutoDuringGesture by remember { mutableStateOf(false) }

    LaunchedEffect(showBrightnessHud, brightnessHudCount, isAdjustingBrightness) {
        if (showBrightnessHud && !isAdjustingBrightness) {
            delay(1000)
            showBrightnessHud = false
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        isCurrentPageZoomed = false
    }

    fun adjustBrightness(delta: Float) {
        val act = context as? Activity ?: return
        val lp = act.window.attributes

        if (brightnessIsAutomatic && brightnessReachedAutoDuringGesture && delta >= 0f) {
            lp.screenBrightness = -1f
            act.window.attributes = lp
            showBrightnessHud = true
            brightnessHudValue = brightnessSystem
            return
        }

        val baseBrightness = if (brightnessIsAutomatic) brightnessSystem else brightnessAccumulated
        val nextBrightness = (baseBrightness - delta).coerceIn(0f, 1f)
        val useAutomaticBrightness = nextBrightness <= 0f
        lp.screenBrightness = if (useAutomaticBrightness) -1f else nextBrightness
        act.window.attributes = lp

        brightnessIsAutomatic = useAutomaticBrightness
        brightnessReachedAutoDuringGesture = useAutomaticBrightness
        brightnessAccumulated = if (useAutomaticBrightness) 0f else nextBrightness

        showBrightnessHud = true
        brightnessHudValue = if (useAutomaticBrightness) brightnessSystem else nextBrightness
    }

    val canUseBrightnessGesture by rememberUpdatedState(
        !showInfo && !showDeleteConfirmation && !showRenameDialog &&
            !showConvertFormatDialog && !showMagickDownloadDialog
    )
    val currentPageZoomedState by rememberUpdatedState(isCurrentPageZoomed)
    val pagerScrollingState by rememberUpdatedState(pagerState.isScrollInProgress)

    Row(modifier = Modifier.fillMaxSize()) {
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .onGloballyPositioned { coords ->
                viewerHeight = coords.size.height
            }
            .pointerInput(viewerHeight) {
                if (viewerHeight <= 0) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val pointerId = down.id
                    val touchSlop = viewConfiguration.touchSlop
                    val startX = down.position.x
                    val startY = down.position.y
                    var isBrightnessDragging = false
                    var gestureRejected = false

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount == 0) {
                            if (isBrightnessDragging) {
                                isAdjustingBrightness = false
                                brightnessHudCount++
                            }
                            break
                        }
                        if (pressedCount > 1 || event.changes.size > 1) {
                            if (isBrightnessDragging) {
                                isBrightnessDragging = false
                                isAdjustingBrightness = false
                                brightnessHudCount++
                            }
                            gestureRejected = true
                            continue
                        }
                        if (gestureRejected) continue

                        val change = event.changes.firstOrNull { it.id == pointerId }
                        if (change == null || change.changedToUp()) {
                            if (isBrightnessDragging) {
                                isAdjustingBrightness = false
                                brightnessHudCount++
                            }
                            break
                        }

                        if (!isBrightnessDragging) {
                            if (!canUseBrightnessGesture || currentPageZoomedState || pagerScrollingState) {
                                gestureRejected = true
                                continue
                            }
                            val dragX = change.position.x - startX
                            val dragY = change.position.y - startY
                            if (abs(dragX) > touchSlop && abs(dragX) >= abs(dragY)) {
                                gestureRejected = true
                            } else if (abs(dragY) > touchSlop && abs(dragY) > abs(dragX) * 1.5f) {
                                isBrightnessDragging = true
                                isAdjustingBrightness = true
                                val act = context as? Activity
                                val lp = act?.window?.attributes
                                val currentBrightness = if (lp == null || lp.screenBrightness < 0f) {
                                    try {
                                        android.provider.Settings.System.getInt(
                                            context.contentResolver,
                                            android.provider.Settings.System.SCREEN_BRIGHTNESS
                                        ) / 255f
                                    } catch (_: Exception) {
                                        0.5f
                                    }
                                } else {
                                    lp.screenBrightness
                                }
                                val normalizedBrightness = currentBrightness.coerceIn(0f, 1f)
                                brightnessSystem = normalizedBrightness
                                brightnessAccumulated = normalizedBrightness
                                brightnessIsAutomatic = lp == null || lp.screenBrightness < 0f
                                brightnessReachedAutoDuringGesture = false
                                adjustBrightness(dragY / viewerHeight.toFloat())
                                change.consume()
                            }
                        } else {
                            val deltaY = change.positionChange().y
                            if (deltaY != 0f) {
                                adjustBrightness(deltaY / viewerHeight.toFloat())
                            }
                            change.consume()
                        }
                    }
                }
            }
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        dominantColor.copy(alpha = 0.8f),
                        secondaryColor.copy(alpha = 0.8f)
                    )
                )
            )
    ) {
        // Always leave userScrollEnabled = true. Telephoto participates in nested
        // scroll: when zoomed out, horizontal drags go to the pager; when zoomed in,
        // they pan the image. Gating on zoomFraction is unsafe — for some aspect
        // ratios (e.g. tall screenshots vs wide photos) zoomFraction reports 1.0
        // even when fully zoomed out, which permanently locked swipe (telephoto #152).
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            userScrollEnabled = true,
            beyondViewportPageCount = 1,
            key = { page -> imageList.getOrNull(page)?.toString() ?: page.toString() }
        ) { page ->
            val pageUri = imageList.getOrNull(page) ?: return@HorizontalPager
            val zoomableState = rememberZoomableState(
                zoomSpec = ZoomSpec(
                    maxZoomFactor = 1000f,
                    overzoomEffect = OverzoomEffect.NoLimits
                )
            )
            val imageState = rememberZoomableImageState(zoomableState)

            // Reset zoom only when navigating *to* this page. Do not key on
            // isScrollInProgress or zoom level — that would reset while the user
            // is intentionally zoomed in. Fresh reset on arrival avoids leftover
            // transforms from a previous aspect-ratio image locking nested scroll.
            LaunchedEffect(pagerState.currentPage) {
                if (pagerState.currentPage == page) {
                    try {
                        zoomableState.resetZoom()
                    } catch (_: Throwable) {
                    }
                }
            }

            LaunchedEffect(pagerState.currentPage, zoomableState.contentTransformation) {
                if (pagerState.currentPage == page) {
                    val transform = zoomableState.contentTransformation
                    isCurrentPageZoomed = transform.isSpecified && transform.scaleMetadata.userZoom > 1.02f
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                val targetPath = imagePaths.getOrNull(page)
                var isExtracted by remember(pageUri, targetPath) {
                    mutableStateOf(targetPath == null || ArchiveMediaQueueManager.isExtracted(targetPath))
                }

                LaunchedEffect(pageUri, isExtracted) {
                    if (!isExtracted && targetPath != null && archiveSession != null) {
                        try {
                            ArchiveMediaQueueManager.ensureExtracted(archiveSession, page)
                        } catch (t: Throwable) {
                            if (t is CancellationException) throw t
                            logger.logError(t)
                        }
                        isExtracted = ArchiveMediaQueueManager.isExtracted(targetPath)
                    }
                }

                if (!isExtracted) {
                    LoadingState(text = stringResource(R.string.extracting_media))
                } else {
                    val uriKey = pageUri.toString()
                    var image by remember(pageUri) { mutableStateOf<Image?>(null) }
                    var magickBitmap by remember(pageUri) { mutableStateOf<Bitmap?>(null) }
                    var isError by remember(pageUri) { mutableStateOf(false) }
                    var errorReason by remember(pageUri) { mutableStateOf<String?>(null) }
                    var magickFailedError by remember(pageUri) { mutableStateOf<String?>(null) }
                    var magickMissingError by remember(pageUri) { mutableStateOf(false) }
                    var isLoading by remember(pageUri) { mutableStateOf(true) }
                    var autoPromptedForPage by remember(pageUri) { mutableStateOf(false) }
                    var preflightChecked by remember(pageUri, isExtracted, magickRetryNonce) { mutableStateOf(false) }
                    var preflightEmpty by remember(pageUri, isExtracted, magickRetryNonce) { mutableStateOf(false) }
                    var errorDialogDismissed by remember(pageUri) { mutableStateOf(false) }

                    LaunchedEffect(pagerState.currentPage) {
                        if (pagerState.currentPage != page) {
                            errorDialogDismissed = false
                        }
                    }

                    LaunchedEffect(pageUri, isExtracted, magickRetryNonce) {
                        preflightChecked = false
                        val checkErr = withContext(Dispatchers.IO) {
                            detectUnreadableOrEmptyImageError(context, pageUri, targetPath)
                        }
                        if (checkErr != null) {
                            preflightEmpty = checkErr.contains("empty (0 bytes)", ignoreCase = true)
                            isError = true
                            isLoading = false
                            usingMagickByUri[uriKey] = false
                            renderBackendByUri[uriKey] = ImageRenderBackend.UNKNOWN
                            errorReason = checkErr
                        } else {
                            preflightEmpty = false
                        }
                        preflightChecked = true
                    }

                    val shouldUseMagick = ((forceMagickSwGlobal || forceMagickIntent) && bypassMagickByUri[uriKey] != true) ||
                        (forceMagickByUri[uriKey] == true)
                    val frameIndex = frameIndexByUri[uriKey] ?: 0
                    val magickInstalled = MagickEngine.isInstalled(context)

                    LaunchedEffect(pageUri, shouldUseMagick, frameIndex, magickRetryNonce, magickInstalled, preflightChecked) {
                        if (!preflightChecked || isError) return@LaunchedEffect
                        if (!shouldUseMagick) {
                            magickBitmap = null
                            usingMagickByUri[uriKey] = false
                            renderBackendByUri[uriKey] = ImageRenderBackend.UNKNOWN
                            if (magickMissingError) {
                                magickMissingError = false
                                isError = false
                                isLoading = true
                            }
                            return@LaunchedEffect
                        }
                        if (!MagickEngine.isInstalled(context)) {
                            if (forceMagickSwGlobal && !forceMagickIntent && forceMagickByUri[uriKey] != true && magickFallbackPolicy == 2) {
                                bypassMagickByUri[uriKey] = true
                                return@LaunchedEffect
                            }
                            val ext = ImageErrorPolicy.extractExtension(targetPath ?: pageUri.toString())
                            val shouldPrompt = ImageErrorPolicy.shouldPromptMagickDownload(
                                extension = ext,
                                isEmptyFile = preflightEmpty,
                                isMagickInstalled = false,
                                magickFallbackPolicy = magickFallbackPolicy,
                                explicitMagickRequested = true
                            )
                            if (shouldPrompt && page == pagerState.currentPage && !autoPromptedForPage) {
                                autoPromptedForPage = true
                                magickPromptReason = "ImageMagick SW engine is configured to open this image."
                                showMagickDownloadDialog = true
                            }
                            magickMissingError = true
                            isLoading = false
                            isError = true
                            errorReason = "ImageMagick engine is required to open this image."
                            return@LaunchedEffect
                        }
                        magickMissingError = false
                        isLoading = true
                        isError = false
                        errorReason = null
                        magickFailedError = null
                        renderBackendByUri[uriKey] = ImageRenderBackend.UNKNOWN
                        val decoded = try {
                            MagickEngine.decodeToBitmap(
                                context = context,
                                uri = pageUri,
                                explicitPath = targetPath,
                                maxDimension = 4096,
                                frameIndex = frameIndex
                            )
                        } catch (t: Throwable) {
                            if (t is CancellationException) throw t
                            logger.logError(t)
                            null
                        }
                        if (decoded != null) {
                            magickBitmap = decoded.bitmap
                            usingMagickByUri[uriKey] = true
                            renderBackendByUri[uriKey] = ImageRenderBackend.SW_MAGICK
                            frameCountByUri[uriKey] = decoded.frameCount
                            isLoading = false
                            isError = false
                            if (page == pagerState.currentPage) {
                                imageDimensions = "${decoded.originalWidth}" to "${decoded.originalHeight}"
                            }
                        } else if (forceMagickSwGlobal && !forceMagickIntent && forceMagickByUri[uriKey] != true) {
                            // Global MAGICK preference couldn't decode; record native error and fall back cleanly to built-in Coil.
                            magickFailedError = MagickEngine.lastErrorFor(uri = pageUri, explicitPath = targetPath)
                                ?: "ImageMagick could not decode this image."
                            bypassMagickByUri[uriKey] = true
                            usingMagickByUri[uriKey] = false
                            renderBackendByUri[uriKey] = ImageRenderBackend.UNKNOWN
                        } else {
                            val err = MagickEngine.lastErrorFor(uri = pageUri, explicitPath = targetPath)
                                ?: "ImageMagick could not decode this image."
                            val readable = ImageErrorPolicy.formatReadableError(err, isEmptyFile = preflightEmpty)
                            magickFailedError = readable
                            isLoading = false
                            isError = true
                            usingMagickByUri[uriKey] = false
                            renderBackendByUri[uriKey] = ImageRenderBackend.UNKNOWN
                            errorReason = readable
                        }
                    }

                    if (isError) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(imageBackgroundColors[currentImageBackgroundColorIndex])
                                .clickable(
                                    interactionSource = null,
                                    indication = null,
                                    onClick = {
                                        showControls = !showControls
                                        errorDialogDismissed = false
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = stringResource(R.string.failed_to_load_image),
                                modifier = Modifier.size(48.dp),
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                            )
                        }
                        if (page == pagerState.currentPage && !showMagickDownloadDialog && !errorDialogDismissed) {
                            val isSingleImage = imageList.size <= 1
                            ImageOpenErrorDialog(
                                message = ImageErrorPolicy.formatReadableError(errorReason, isEmptyFile = preflightEmpty),
                                onClose = { (context as? ViewerActivity)?.finish() },
                                onDismiss = {
                                    if (isSingleImage) {
                                        (context as? ViewerActivity)?.finish()
                                    } else {
                                        errorDialogDismissed = true
                                    }
                                }
                            )
                        }
                    } else {
                        val activeModelData: Any = if (!preflightChecked) {
                            Unit
                        } else if (shouldUseMagick && magickBitmap != null) {
                            magickBitmap!!
                        } else if (!shouldUseMagick) {
                            targetPath?.let(::File)?.takeIf { it.isFile } ?: pageUri
                        } else {
                            Unit
                        }

                        if (activeModelData !== Unit) {
                            ZoomableAsyncImage(
                                model = ImageRequest.Builder(LocalContext.current)
                                    .data(activeModelData)
                                    .apply {
                                        if (bypassMagickByUri[uriKey] == true) {
                                            extras[MagickImageDecoder.BYPASS_MAGICK_KEY] = true
                                        } else {
                                            extras[MagickImageDecoder.ALLOW_ANY_FORMAT_KEY] = true
                                        }
                                    }
                                    .listener(
                                        onSuccess = { _, state ->
                                            image = state.image
                                            isLoading = false
                                            magickFailedError = null
                                            if (renderBackendByUri[uriKey] != ImageRenderBackend.SW_MAGICK) {
                                                val decoderBackend = MagickImageDecoder.lastDecoderBackend(targetPath, pageUri)
                                                renderBackendByUri[uriKey] = when (decoderBackend) {
                                                    MagickImageDecoder.BACKEND_MAGICK -> {
                                                        usingMagickByUri[uriKey] = true
                                                        ImageRenderBackend.SW_MAGICK
                                                    }
                                                    MagickImageDecoder.BACKEND_BUILTIN_SW -> {
                                                        usingMagickByUri[uriKey] = false
                                                        ImageRenderBackend.SW_BUILTIN
                                                    }
                                                    else -> {
                                                        val bmpConfig = (state.image as? BitmapImage)?.bitmap?.config
                                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                                                            bmpConfig == Bitmap.Config.HARDWARE
                                                        ) {
                                                            ImageRenderBackend.HW
                                                        } else {
                                                            ImageRenderBackend.SW_BUILTIN
                                                        }
                                                    }
                                                }
                                            }
                                            if (page == pagerState.currentPage && magickBitmap == null) {
                                                state.image?.let {
                                                    imageDimensions = "${it.width}" to "${it.height}"
                                                }
                                            }
                                        },
                                        onError = { _, error ->
                                            logger.logError(error.throwable)
                                            val errMsg = error.throwable.message ?: "Unsupported or unreadable image format"
                                            val pureVectorEps = errMsg == EpsPreviewExtractor.UNSUPPORTED_VECTOR_EPS_MESSAGE ||
                                                errMsg.contains("Ghostscript", ignoreCase = true)
                                            if (pureVectorEps) {
                                                isError = true
                                                isLoading = false
                                                renderBackendByUri[uriKey] = ImageRenderBackend.UNKNOWN
                                                errorReason = errMsg
                                                return@listener
                                            }
                                            if (error.throwable is MagickImageDecoder.MagickDecodeException) {
                                                // MagickImageDecoder already probed via native ImageMagick and got a real error.
                                                val readable = ImageErrorPolicy.formatReadableError(errMsg)
                                                magickFailedError = readable
                                                isError = true
                                                isLoading = false
                                                renderBackendByUri[uriKey] = ImageRenderBackend.UNKNOWN
                                                errorReason = readable
                                                return@listener
                                            }
                                            if (bypassMagickByUri[uriKey] == true && magickFailedError != null) {
                                                // Native ImageMagick already failed before falling back to Built-in Coil; surface native error.
                                                isError = true
                                                isLoading = false
                                                renderBackendByUri[uriKey] = ImageRenderBackend.UNKNOWN
                                                errorReason = magickFailedError
                                                return@listener
                                            }
                                            if (!shouldUseMagick && imageDecoderMode != ImageDecoderMode.BUILTIN) {
                                                if (MagickEngine.isInstalled(context) && magickFallbackPolicy != 2) {
                                                    forceMagickByUri[uriKey] = true
                                                    isLoading = true
                                                    isError = false
                                                    errorReason = null
                                                    return@listener
                                                }
                                                val readable = ImageErrorPolicy.formatReadableError(errMsg, isEmptyFile = preflightEmpty)
                                                isError = true
                                                isLoading = false
                                                renderBackendByUri[uriKey] = ImageRenderBackend.UNKNOWN
                                                errorReason = readable
                                                val ext = ImageErrorPolicy.extractExtension(targetPath ?: pageUri.toString())
                                                if (ImageErrorPolicy.shouldPromptMagickDownload(
                                                        extension = ext,
                                                        isEmptyFile = preflightEmpty,
                                                        isMagickInstalled = magickInstalled,
                                                        magickFallbackPolicy = magickFallbackPolicy,
                                                        explicitMagickRequested = false
                                                    ) && page == pagerState.currentPage && !autoPromptedForPage
                                                ) {
                                                    autoPromptedForPage = true
                                                    magickPromptReason = readable
                                                    showMagickDownloadDialog = true
                                                }
                                            } else {
                                                isError = true
                                                isLoading = false
                                                renderBackendByUri[uriKey] = ImageRenderBackend.UNKNOWN
                                                errorReason = magickFailedError ?: ImageErrorPolicy.formatReadableError(errMsg, isEmptyFile = preflightEmpty)
                                            }
                                        }
                                    ).build(),
                                contentDescription = null,
                                contentScale = contentScale,
                                state = imageState,
                                onClick = { showControls = !showControls },
                                onDoubleClick = DoubleClickToZoomListener.cycle(maxZoomFactor = 3f),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        if (page == pagerState.currentPage) {
                                            rotationZ = rotationAngle
                                        }
                                    }
                                    .background(imageBackgroundColors[currentImageBackgroundColorIndex])
                            )
                        }

                        if (isLoading) LoadingState()

                        LaunchedEffect(image, pagerState.currentPage) {
                            if (image != null && page == pagerState.currentPage && magickBitmap == null) {
                                image?.let {
                                    imageDimensions = "${it.width}" to "${it.height}"
                                }
                            }
                        }

                        LaunchedEffect(image) {
                            val currentImage = image
                            if (currentImage != null && page == pagerState.currentPage) {
                                try {
                                    withContext(Dispatchers.Default) {
                                        val w = currentImage.width
                                        val h = currentImage.height
                                        if (w <= 0 || h <= 0) return@withContext
                                        val scale = minOf(1f, 256f / maxOf(w, h))
                                        val targetW = (w * scale).toInt().coerceAtLeast(1)
                                        val targetH = (h * scale).toInt().coerceAtLeast(1)
                                        val sampled = currentImage.toBitmap(targetW, targetH)
                                        val swBitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                                            sampled.config == Bitmap.Config.HARDWARE
                                        ) {
                                            sampled.copy(Bitmap.Config.ARGB_8888, false) ?: return@withContext
                                        } else {
                                            sampled
                                        }
                                        val palette = Palette.from(swBitmap).generate()
                                        val dominant = Color(palette.getDominantColor(defaultColor.toArgb()))
                                        val secondary = Color(palette.getMutedColor(defaultColor.toArgb()))
                                        withContext(Dispatchers.Main) {
                                            dominantColor = dominant
                                            secondaryColor = secondary
                                        }
                                    }
                                } catch (t: Throwable) {
                                    if (t is CancellationException) throw t
                                }
                            }
                        }
                    }
                }
        }
    }

        // Brightness Gesture HUD Overlay
        androidx.compose.animation.AnimatedVisibility(
            visible = showBrightnessHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.CenterStart)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .padding(horizontal = 32.dp)
                    .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Brightness5,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (brightnessIsAutomatic) {
                        stringResource(R.string.auto_brightness)
                    } else {
                        "${(brightnessHudValue * 100).toInt()}%"
                    },
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(spring(stiffness = Spring.StiffnessMedium)),
            exit = fadeOut(spring(stiffness = Spring.StiffnessMedium))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(
                        TopAppBarDefaults.MediumAppBarCollapsedHeight
                                + WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                                + 8.dp
                    )
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                defaultColor.copy(alpha = 0.8f),
                                defaultColor.copy(alpha = 0.4f)
                            )
                        )
                    )
            )
        }

        androidx.compose.animation.AnimatedVisibility(
            modifier = Modifier.align(Alignment.BottomCenter),
            visible = showControls,
            enter = fadeIn(spring(stiffness = Spring.StiffnessMedium)),
            exit = fadeOut(spring(stiffness = Spring.StiffnessMedium))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(
                        TopAppBarDefaults.MediumAppBarCollapsedHeight
                                + WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                    )
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                defaultColor.copy(alpha = 0.4f),
                                defaultColor.copy(alpha = 0.8f)
                            )
                        )
                    )
            )
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = showControls,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut()
        ) {
            val isCurrentUsingMagick = usingMagickByUri[currentUri.toString()] == true
            val currentBackend = renderBackendByUri[currentUri.toString()] ?: if (isCurrentUsingMagick) {
                ImageRenderBackend.SW_MAGICK
            } else {
                ImageRenderBackend.UNKNOWN
            }
            val rendererBadgeText = when (currentBackend) {
                ImageRenderBackend.HW -> "HW"
                ImageRenderBackend.SW_BUILTIN, ImageRenderBackend.SW_MAGICK -> "SW"
                ImageRenderBackend.UNKNOWN -> null
            }
            val subtitle = remember(imageInfo, safeIndex, imageList.size, currentBackend) {
                buildString {
                    imageInfo?.let { info ->
                        append("${info.size} • ${info.dimensions}")
                    }
                    if (imageList.size > 1) {
                        if (isNotEmpty()) append(" • ")
                        append("${safeIndex + 1} / ${imageList.size}")
                    }
                    when (currentBackend) {
                        ImageRenderBackend.HW -> {
                            if (isNotEmpty()) append(" • ")
                            append("HW")
                        }
                        ImageRenderBackend.SW_BUILTIN -> {
                            if (isNotEmpty()) append(" • ")
                            append("SW (Built-in)")
                        }
                        ImageRenderBackend.SW_MAGICK -> {
                            if (isNotEmpty()) append(" • ")
                            append("SW (ImageMagick)")
                        }
                        ImageRenderBackend.UNKNOWN -> Unit
                    }
                }
            }
            val toggleMagickDecoder: () -> Unit = {
                val key = currentUri.toString()
                if (isCurrentUsingMagick) {
                    forceMagickByUri[key] = false
                    bypassMagickByUri[key] = true
                    renderBackendByUri[key] = ImageRenderBackend.UNKNOWN
                } else if (MagickEngine.isInstalled(context)) {
                    bypassMagickByUri[key] = false
                    forceMagickByUri[key] = true
                    renderBackendByUri[key] = ImageRenderBackend.UNKNOWN
                    magickRetryNonce++
                } else {
                    magickPromptReason =
                        "Switch to ImageMagick (libMagickWand) software image engine."
                    showMagickDownloadDialog = true
                }
            }
            val topBarActions = buildList {
                add(
                    ImageTopBarAction(
                        id = "share",
                        label = stringResource(R.string.share),
                        icon = Icons.Rounded.Share,
                        onClick = {
                            val shareUri = resolveShareableImageUri(context, currentUri, currentResolvedPath)
                            val mimeType = resolveImageMimeType(
                                context = context,
                                uri = shareUri,
                                fallbackName = currentResolvedPath ?: imageInfo?.name
                            )
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = mimeType
                                putExtra(Intent.EXTRA_STREAM, shareUri)
                                clipData = ClipData.newRawUri(imageInfo?.name ?: "Image", shareUri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching {
                                context.startActivity(
                                    Intent.createChooser(
                                        shareIntent,
                                        context.getString(R.string.share)
                                    )
                                )
                            }.onFailure {
                                globalClass.showMsg("No app available to share this image")
                            }
                        }
                    )
                )
                add(
                    ImageTopBarAction(
                        id = "info",
                        label = stringResource(R.string.extended_metadata),
                        icon = Icons.Default.Info,
                        onClick = { showInfo = true }
                    )
                )
                add(
                    ImageTopBarAction(
                        id = "delete",
                        label = stringResource(R.string.delete),
                        icon = Icons.Default.Delete,
                        isDestructive = true,
                        onClick = { showDeleteConfirmation = true }
                    )
                )
                add(
                    ImageTopBarAction(
                        id = "convert",
                        label = "Convert format",
                        icon = Icons.Rounded.Transform,
                        onClick = { showConvertFormatDialog = true }
                    )
                )
                add(
                    ImageTopBarAction(
                        id = "magick",
                        label = if (isCurrentUsingMagick) {
                            "Use built-in decoder"
                        } else {
                            "ImageMagick SW engine"
                        },
                        icon = Icons.Rounded.AutoFixHigh,
                        tint = if (isCurrentUsingMagick) MaterialTheme.colorScheme.primary else null,
                        badgeText = if (isCurrentUsingMagick) "SW" else rendererBadgeText,
                        onClick = toggleMagickDecoder
                    )
                )
                add(
                    ImageTopBarAction(
                        id = "open_with",
                        label = stringResource(R.string.open_with),
                        icon = Icons.Default.OpenInNew,
                        onClick = {
                            val openUri = resolveShareableImageUri(context, currentUri, currentResolvedPath)
                            val mimeType = resolveImageMimeType(
                                context = context,
                                uri = openUri,
                                fallbackName = currentResolvedPath ?: imageInfo?.name
                            )
                            val openIntent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(openUri, mimeType)
                                clipData = ClipData.newRawUri(imageInfo?.name ?: "Image", openUri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching {
                                context.startActivity(
                                    Intent.createChooser(
                                        openIntent,
                                        context.getString(R.string.open_with)
                                    )
                                )
                            }.onFailure {
                                globalClass.showMsg("No app available to open this image")
                            }
                        }
                    )
                )
                if (currentResolvedPath != null) {
                    add(
                        ImageTopBarAction(
                            id = "locate",
                            label = stringResource(R.string.locate),
                            icon = Icons.Rounded.MyLocation,
                            onClick = {
                                val file = File(currentResolvedPath)
                                if (file.exists()) {
                                    val localHolder = LocalFileHolder(file)
                                    val activeTab = globalClass.mainActivityManager.getActiveTab()
                                    if (activeTab is FilesTab) {
                                        globalClass.mainActivityManager.replaceCurrentTabWith(
                                            FilesTab(source = localHolder)
                                        )
                                    } else {
                                        globalClass.mainActivityManager.addTabAndSelect(
                                            FilesTab(source = localHolder)
                                        )
                                    }
                                    val intent = Intent(context, MainActivity::class.java).apply {
                                        flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                                    }
                                    context.startActivity(intent)
                                    (context as? ViewerActivity)?.finish()
                                } else {
                                    globalClass.showMsg(R.string.file_not_found)
                                }
                            }
                        )
                    )
                }
            }

            DynamicImageViewerTopBar(
                title = imageInfo?.name ?: (currentUri.lastPathSegment
                    ?: stringResource(R.string.unknown)),
                subtitle = subtitle,
                canRename = currentResolvedPath != null,
                rendererBadge = rendererBadgeText,
                isSwMagick = currentBackend == ImageRenderBackend.SW_MAGICK,
                onRendererBadgeClick = toggleMagickDecoder,
                actions = topBarActions,
                resetMenuKey = currentUri,
                onBack = { (context as? ViewerActivity)?.finish() },
                onRenameClick = { showRenameDialog = true }
            )
        }

        androidx.compose.animation.AnimatedVisibility(
            modifier = Modifier.align(Alignment.BottomCenter),
            visible = showControls,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut()
        ) {
            BottomControls(
                onInvertBackgroundColors = {
                    currentImageBackgroundColorIndex =
                        (currentImageBackgroundColorIndex + 1) % imageBackgroundColors.size
                },
                onRotate = { rotationAngle = (rotationAngle + 90f) % 360f },
                onEdit = {
                    val editIntent = Intent(context, ImageEditorActivity::class.java).apply {
                        data = currentUri
                        putExtra("extra_file_path", imageInfo?.path)
                        putExtra("extra_prefer_magick", usingMagickByUri[currentUri.toString()] == true)
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                    }
                    context.startActivity(editIntent)
                },
                onContentScale = { contentScale = it },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        // Large-screen landscape: subtle left/right navigation chevrons
        if (isLargeLandscape && imageList.size > 1) {
            androidx.compose.animation.AnimatedVisibility(
                visible = showControls && safeIndex > 0,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 16.dp)
            ) {
                Surface(
                    onClick = { scope.launch { pagerState.animateScrollToPage((safeIndex - 1).coerceAtLeast(0)) } },
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.45f),
                    contentColor = Color.White,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = "Previous Image",
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = showControls && safeIndex < imageList.lastIndex,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 16.dp)
            ) {
                Surface(
                    onClick = { scope.launch { pagerState.animateScrollToPage((safeIndex + 1).coerceAtMost(imageList.lastIndex)) } },
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.45f),
                    contentColor = Color.White,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Next Image",
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }
        }

        // Large-screen landscape: interactive bottom thumbnail filmstrip
        if (isLargeLandscape && imageList.size > 1) {
            val stripState = rememberLazyListState()
            LaunchedEffect(safeIndex) {
                if (safeIndex in imageList.indices) {
                    stripState.animateScrollToItem((safeIndex - 2).coerceAtLeast(0))
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = showControls,
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 92.dp, start = 24.dp, end = 24.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                    tonalElevation = 6.dp,
                    shadowElevation = 6.dp
                ) {
                    LazyRow(
                        state = stripState,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        itemsIndexed(imageList, key = { idx, uri -> idx.toString() + uri.toString() }) { idx, uri ->
                            val isSelected = idx == safeIndex
                            val thumbData: Any = imagePaths.getOrNull(idx)?.let(::File)?.takeIf { it.isFile } ?: uri
                            Box(
                                modifier = Modifier
                                    .size(width = if (isSelected) 64.dp else 52.dp, height = if (isSelected) 48.dp else 40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(
                                        width = if (isSelected) 2.5.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable { scope.launch { pagerState.animateScrollToPage(idx) } }
                            ) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(thumbData)
                                        .size(160)
                                        .build(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            }
        }

        val currentUriKey = currentUri.toString()
        val activeFrameCount = frameCountByUri[currentUriKey] ?: 1
        val activeFrameIndex = (frameIndexByUri[currentUriKey] ?: 0).coerceIn(0, (activeFrameCount - 1).coerceAtLeast(0))
        if (((!isLargeLandscape && imageList.size > 1) || (usingMagickByUri[currentUriKey] == true && activeFrameCount > 1)) && showControls) {
            androidx.compose.animation.AnimatedVisibility(
                visible = showControls,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (isLargeLandscape && imageList.size > 1) 162.dp else 100.dp),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (!isLargeLandscape && imageList.size > 1) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
                        ) {
                            Text(
                                text = "${safeIndex + 1} / ${imageList.size}",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    if (usingMagickByUri[currentUriKey] == true && activeFrameCount > 1) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        frameIndexByUri[currentUriKey] =
                                            if (activeFrameIndex <= 0) activeFrameCount - 1 else activeFrameIndex - 1
                                    },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                        contentDescription = "Previous Frame",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    text = "Page ${activeFrameIndex + 1}/$activeFrameCount",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                IconButton(
                                    onClick = {
                                        frameIndexByUri[currentUriKey] =
                                            (activeFrameIndex + 1) % activeFrameCount
                                    },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = "Next Frame",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showMagickDownloadDialog) {
            val dialogUriKey = currentUri.toString()
            MagickDownloadDialog(
                errorSummary = magickPromptReason,
                secondaryFallbackLabel = if (forceMagickSwGlobal && bypassMagickByUri[dialogUriKey] != true) {
                    "Use Built-in Viewer"
                } else {
                    "Open with External App"
                },
                onSecondaryFallback = {
                    showMagickDownloadDialog = false
                    if (forceMagickSwGlobal && bypassMagickByUri[dialogUriKey] != true) {
                        bypassMagickByUri[dialogUriKey] = true
                    } else {
                        val openIntent = Intent(Intent.ACTION_VIEW).apply {
                            data = currentUri
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        runCatching {
                            context.startActivity(
                                Intent.createChooser(openIntent, context.getString(R.string.open_with))
                            )
                        }
                    }
                },
                onInstalledReady = {
                    showMagickDownloadDialog = false
                    bypassMagickByUri[dialogUriKey] = false
                    forceMagickByUri[dialogUriKey] = true
                    magickRetryNonce++
                },
                onDismiss = {
                    showMagickDownloadDialog = false
                    if (forceMagickSwGlobal) {
                        bypassMagickByUri[dialogUriKey] = true
                    }
                }
            )
        }

        if (showConvertFormatDialog) {
            val resolvedPath = currentResolvedPath ?: (context as? ImageViewerActivity)?.let {
                currentUri?.let { uri -> ImageViewerActivity.resolveFilePath(it, uri) }
            }
            val resolvedFile = resolvedPath?.let { File(it) }?.takeIf { it.exists() }

            if (resolvedFile != null) {
                com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog.ConvertImageFormatDialog(
                    show = showConvertFormatDialog,
                    targetFiles = listOf(LocalFileHolder(resolvedFile)),
                    tab = null,
                    onDismissRequest = { showConvertFormatDialog = false }
                )
            } else {
                android.widget.Toast.makeText(context, "Cannot resolve image file for format conversion", android.widget.Toast.LENGTH_SHORT).show()
                showConvertFormatDialog = false
            }
        }

        if ((!isLargeLandscape && showInfo) || showFullExifSheet) {
            ExtendedMetadataSheet(
                uri = currentUri,
                extraFilePath = currentResolvedPath,
                displayNameHint = imageInfo?.name,
                onDismiss = {
                    if (showFullExifSheet) showFullExifSheet = false
                    else showInfo = false
                }
            )
        }

        if (showDeleteConfirmation) {
            AlertDialog(
                onDismissRequest = {
                    if (!isDeleting) showDeleteConfirmation = false
                },
                title = { Text(stringResource(R.string.delete_confirmation)) },
                text = { Text(stringResource(R.string.delete_confirmation_message)) },
                confirmButton = {
                    TextButton(
                        enabled = !isDeleting,
                        onClick = {
                            val deletedIndex = pagerState.currentPage.coerceIn(0, imageList.lastIndex)
                            val path = imagePaths.getOrNull(deletedIndex)
                                ?: imageInfo?.path
                                ?: ImageViewerActivity.resolveFilePath(context, currentUri)
                            val uriToDelete = imageList[deletedIndex]
                            val viewerActivity = context as? ViewerActivity

                            val deleted = if (!path.isNullOrEmpty() && java.io.File(path).exists()) {
                                java.io.File(path).delete()
                            } else {
                                runCatching { context.contentResolver.delete(uriToDelete, null, null) }.getOrDefault(0) > 0
                            }

                            if (deleted) {
                                viewerActivity?.onFileDeleted(path)
                                val remainingUris = imageList.filterIndexed { index, _ -> index != deletedIndex }
                                val remainingPaths = if (imagePaths.size == imageList.size) {
                                    imagePaths.filterIndexed { index, _ -> index != deletedIndex }
                                } else {
                                    imagePaths
                                }

                                showDeleteConfirmation = false

                                if (remainingUris.isEmpty()) {
                                    imageUris = emptyList()
                                    imagePaths = emptyList()
                                    viewerActivity?.finish()
                                } else if (deletedIndex == imageList.lastIndex) {
                                    // At last image: must go back to previous image
                                    val targetPage = deletedIndex - 1
                                    isDeleting = true
                                    scope.launch {
                                        try {
                                            pagerState.animateScrollToPage(targetPage)
                                        } catch (_: Exception) {
                                            pagerState.scrollToPage(targetPage)
                                        } finally {
                                            imageUris = remainingUris
                                            imagePaths = remainingPaths
                                            isDeleting = false
                                        }
                                    }
                                } else {
                                    // Not at last image: advance to next image (which moves into deletedIndex)
                                    imageUris = remainingUris
                                    imagePaths = remainingPaths
                                }
                            } else {
                                showDeleteConfirmation = false
                            }
                        }
                    ) {
                        Text(stringResource(R.string.confirm))
                    }
                },
                dismissButton = {
                    TextButton(
                        enabled = !isDeleting,
                        onClick = { showDeleteConfirmation = false }
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            )
        }

        if (showRenameDialog && currentResolvedPath != null) {
            val currentFile = File(currentResolvedPath)
            var newNameInput by remember(currentFile.absolutePath, currentFile.name) {
                mutableStateOf(currentFile.name)
            }
            var error by remember(currentFile.absolutePath) { mutableStateOf("") }

            LaunchedEffect(newNameInput) {
                val parent = currentFile.parentFile
                val targetFile = if (parent != null) File(parent, newNameInput) else null
                val isSameFileCaseChange = targetFile != null && targetFile.exists() && targetFile.name.equals(currentFile.name, ignoreCase = true)
                error = if (newNameInput.isBlank() || newNameInput == currentFile.name) {
                    emptyString
                } else if (!newNameInput.isValidAsFileName()) {
                    globalClass.getString(R.string.invalid_file_name)
                } else if (targetFile != null && targetFile.exists() && !isSameFileCaseChange) {
                    globalClass.getString(R.string.similar_file_exists)
                } else {
                    emptyString
                }
            }

            val canRename = error.isEmpty() && newNameInput.isNotBlank() && newNameInput != currentFile.name

            val executeRename: () -> Unit = {
                if (canRename) {
                    scope.launch {
                        val parent = currentFile.parentFile
                        if (parent != null) {
                            val newFile = File(parent, newNameInput)
                            val isSameFileCaseChange = newFile.exists() && newFile.name.equals(currentFile.name, ignoreCase = true)
                            if (newFile.exists() && !isSameFileCaseChange) {
                                globalClass.showMsg(R.string.similar_file_exists)
                                return@launch
                            }
                            var renamed = currentFile.renameTo(newFile)
                            if (!renamed && currentFile.name.equals(newNameInput, ignoreCase = true)) {
                                val tempFile = File(parent, "${currentFile.name}_tmp_${System.currentTimeMillis()}")
                                if (currentFile.renameTo(tempFile)) {
                                    renamed = tempFile.renameTo(newFile)
                                    if (!renamed) {
                                        tempFile.renameTo(currentFile)
                                    }
                                }
                            }
                            if (renamed) {
                                android.media.MediaScannerConnection.scanFile(
                                    context,
                                    arrayOf(currentFile.absolutePath, newFile.absolutePath),
                                    null,
                                    null
                                )
                                val newUri = try {
                                    androidx.core.content.FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.provider",
                                        newFile
                                    )
                                } catch (_: Exception) {
                                    android.net.Uri.fromFile(newFile)
                                }
                                withContext(Dispatchers.Main) {
                                    val newPaths = imagePaths.toMutableList()
                                    val newUris = imageUris.toMutableList()
                                    if (safeIndex in newPaths.indices) {
                                        newPaths[safeIndex] = newFile.absolutePath
                                        imagePaths = newPaths
                                    }
                                    if (safeIndex in newUris.indices) {
                                        newUris[safeIndex] = newUri
                                        imageUris = newUris
                                    }
                                    imageInfo = extractImageInfo(newUri, explicitPath = newFile.absolutePath)
                                    showRenameDialog = false
                                    globalClass.mainActivityManager.refreshAllTabs()
                                }
                            } else {
                                globalClass.showMsg(R.string.unable_to_continue_task)
                            }
                        }
                    }
                } else if (newNameInput == currentFile.name) {
                    showRenameDialog = false
                } else if (error.isNotEmpty()) {
                    globalClass.showMsg(error)
                }
            }

            Dialog(onDismissRequest = { showRenameDialog = false }) {
                Card(
                    shape = RoundedCornerShape(6.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Column {
                            Text(
                                modifier = Modifier.fillMaxWidth(),
                                text = stringResource(R.string.rename),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Space(8.dp)
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }

                        FilenameExtensionInput(
                            initialFullName = newNameInput,
                            onFullNameChanged = { newNameInput = it },
                            onConfirm = { executeRename() },
                            modifier = Modifier.fillMaxWidth(),
                            isFolder = false,
                            label = stringResource(R.string.name),
                            extensionLabel = stringResource(R.string.extension),
                            isError = error.isNotEmpty()
                        )

                        if (error.isNotEmpty()) {
                            Text(
                                text = error,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = { showRenameDialog = false },
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.cancel),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }

                            Button(
                                modifier = Modifier.weight(1f),
                                onClick = executeRename,
                                enabled = canRename,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.rename),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (isLargeLandscape && showInfo) {
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        ImageInspectorPanel(
            width = adaptive.inspectorWidth,
            imageInfo = imageInfo,
            currentIndex = safeIndex,
            totalCount = imageList.size,
            onOpenFullExif = { showFullExifSheet = true },
            onClose = { showInfo = false }
        )
    }
    }
}

@Composable
private fun ImageInspectorPanel(
    width: androidx.compose.ui.unit.Dp,
    imageInfo: ImageInfo?,
    currentIndex: Int,
    totalCount: Int,
    onOpenFullExif: () -> Unit,
    onClose: () -> Unit
) {
    Surface(
        modifier = Modifier.width(width).fillMaxHeight(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Image Inspector",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", modifier = Modifier.size(18.dp))
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            if (totalCount > 1) {
                InfoRow("Position", "${currentIndex + 1} of $totalCount")
            }
            if (imageInfo != null) {
                InfoRow(stringResource(R.string.name), imageInfo.name)
                InfoRow(stringResource(R.string.dimensions), imageInfo.dimensions)
                InfoRow(stringResource(R.string.size), imageInfo.size)
                InfoRow(stringResource(R.string.format), imageInfo.format)
                InfoRow(stringResource(R.string.last_modified), imageInfo.lastModified)
                InfoRow(stringResource(R.string.path), imageInfo.path)
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onOpenFullExif,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.extended_metadata))
            }
        }
    }
}

@Composable
private fun LoadingState(text: String = stringResource(R.string.loading_image)) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier.size(48.dp),
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 4.dp
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
private fun BottomControls(
    onInvertBackgroundColors: () -> Unit,
    onRotate: () -> Unit,
    onEdit: () -> Unit,
    onContentScale: (ContentScale) -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentScales = listOf(
        ContentScale.Fit, ContentScale.Crop, ContentScale.FillWidth,
        ContentScale.FillHeight, ContentScale.FillBounds, ContentScale.Inside
    )
    var selectedContentScale by remember { mutableStateOf(contentScales[0]) }

    Row(
        modifier = modifier.fillMaxWidth().padding(24.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ActionButton(
            icon = Icons.Default.InvertColors,
            onClick = onInvertBackgroundColors,
            backgroundColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
        )
        ActionButton(
            icon = when (selectedContentScale) {
                ContentScale.Fit -> Icons.Default.FitScreen
                ContentScale.Crop -> Icons.Default.Crop
                ContentScale.FillWidth -> Icons.Default.WidthFull
                ContentScale.FillHeight -> Icons.Default.Height
                ContentScale.FillBounds -> Icons.Default.BorderOuter
                else -> Icons.Default.FilterCenterFocus
            },
            onClick = {
                val idx = contentScales.indexOf(selectedContentScale)
                selectedContentScale = contentScales[if (idx == contentScales.lastIndex) 0 else idx + 1]
                onContentScale(selectedContentScale)
            },
            backgroundColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
        )
        ActionButton(
            icon = Icons.AutoMirrored.Filled.RotateRight,
            onClick = onRotate,
            backgroundColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
        )
        ActionButton(
            icon = Icons.Default.Edit,
            onClick = onEdit,
            backgroundColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
        )
    }
}

@Composable
private fun ActionButton(
    icon: ImageVector,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    backgroundColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(48.dp).clip(CircleShape).background(backgroundColor)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImageInfoBottomSheet(imageInfo: ImageInfo, onDismiss: () -> Unit) {
    val bottomSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = bottomSheetState,
        dragHandle = {
            Surface(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                shape = RoundedCornerShape(16.dp)
            ) {
                Box(modifier = Modifier.size(width = 32.dp, height = 4.dp))
            }
        }
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(24.dp)) {
            Text(
                text = "Image Details",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 16.dp)
            )
            InfoRow(stringResource(R.string.name), imageInfo.name)
            InfoRow(stringResource(R.string.size), imageInfo.size)
            InfoRow(stringResource(R.string.dimensions), imageInfo.dimensions)
            InfoRow(stringResource(R.string.format), imageInfo.format)
            InfoRow(stringResource(R.string.last_modified), imageInfo.lastModified)
            InfoRow(stringResource(R.string.path), imageInfo.path)
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(2f)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DynamicImageViewerTopBar(
    title: String,
    subtitle: String,
    canRename: Boolean,
    rendererBadge: String? = null,
    isSwMagick: Boolean = false,
    onRendererBadgeClick: () -> Unit = {},
    actions: List<ImageTopBarAction>,
    resetMenuKey: Any?,
    onBack: () -> Unit,
    onRenameClick: () -> Unit
) {
    var menuExpanded by remember(resetMenuKey) { mutableStateOf(false) }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        // Guarantee room for the Back button (48.dp), optional HW/SW badge (52.dp), and filename
        // + metadata (~260.dp) so phones overflow cleanly while keeping the HW/SW pill visible.
        val badgeReserved = if (rendererBadge != null) 52.dp else 0.dp
        val reservedHeaderWidth = 308.dp + badgeReserved
        val availableActionsWidth = (maxWidth - reservedHeaderWidth).coerceAtLeast(48.dp)
        val totalSlots = (availableActionsWidth / 48.dp).toInt().coerceAtLeast(1)

        val inlineActions: List<ImageTopBarAction>
        val overflowActions: List<ImageTopBarAction>
        if (actions.size <= totalSlots) {
            inlineActions = actions
            overflowActions = emptyList()
        } else {
            val inlineCount = (totalSlots - 1).coerceAtLeast(0)
            inlineActions = actions.take(inlineCount)
            overflowActions = actions.drop(inlineCount)
        }

        TopAppBar(
            title = {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = canRename, onClick = onRenameClick)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = title,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (canRename) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = stringResource(R.string.rename),
                                modifier = Modifier.size(13.dp),
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                            )
                        }
                    }
                    if (subtitle.isNotEmpty()) {
                        Text(
                            text = subtitle,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            actions = {
                if (rendererBadge != null) {
                    Surface(
                        onClick = onRendererBadgeClick,
                        shape = RoundedCornerShape(8.dp),
                        color = when {
                            isSwMagick -> MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                            rendererBadge == "SW" -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
                            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
                        },
                        modifier = Modifier.padding(end = 2.dp)
                    ) {
                        Text(
                            text = rendererBadge,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = when {
                                isSwMagick -> MaterialTheme.colorScheme.primary
                                rendererBadge == "SW" -> MaterialTheme.colorScheme.onSecondaryContainer
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }
                }
                inlineActions.forEach { action ->
                    IconButton(onClick = action.onClick) {
                        Icon(
                            imageVector = action.icon,
                            contentDescription = action.label,
                            tint = action.tint ?: MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                if (overflowActions.isNotEmpty()) {
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Menu,
                                contentDescription = stringResource(R.string.options),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            overflowActions.forEach { action ->
                                val itemTint = when {
                                    action.isDestructive -> MaterialTheme.colorScheme.error
                                    action.tint != null -> action.tint
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                                DropdownMenuItem(
                                    leadingIcon = {
                                        Icon(
                                            imageVector = action.icon,
                                            contentDescription = null,
                                            tint = itemTint,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    text = {
                                        Text(
                                            text = action.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (action.isDestructive) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                Color.Unspecified
                                            }
                                        )
                                    },
                                    trailingIcon = action.badgeText?.let { badge ->
                                        {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                            ) {
                                                Text(
                                                    text = badge,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        action.onClick()
                                    }
                                )
                            }
                        }
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
        )
    }
}

private fun resolveShareableImageUri(
    context: android.content.Context,
    uri: Uri,
    resolvedPath: String?
): Uri {
    val file = resolvedPath?.let(::File)?.takeIf { it.exists() }
        ?: uri.path?.takeIf { uri.scheme == "file" }?.let(::File)?.takeIf { it.exists() }
    if (file != null) {
        runCatching {
            androidx.core.content.FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                file
            )
        }.getOrNull()?.let { return it }
    }
    return uri
}

private fun resolveImageMimeType(
    context: android.content.Context,
    uri: Uri,
    fallbackName: String?
): String {
    context.contentResolver.getType(uri)
        ?.takeIf { it.isNotBlank() && it != "*/*" }
        ?.let { return it }
    val ext = (fallbackName ?: uri.lastPathSegment ?: "")
        .substringAfterLast('.', "")
        .lowercase()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        ?.takeIf { it.isNotBlank() }
        ?: "image/*"
}
