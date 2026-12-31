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
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.math.roundToInt
import com.techflyers.compose.file.explorer.screen.viewer.media.MediaKind
import com.techflyers.compose.file.explorer.screen.viewer.media.MediaQueueManager
import me.saket.telephoto.zoomable.ZoomableState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.animation.core.snap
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import coil3.BitmapImage
import coil3.DrawableImage
import coil3.Image
import coil3.request.ImageRequest
import coil3.request.crossfade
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
import com.techflyers.compose.file.explorer.screen.viewer.image.misc.ImageZoomSequence
import com.techflyers.compose.file.explorer.screen.viewer.image.misc.ViewLockMath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
    var currentImageBackgroundColorIndex by remember { mutableIntStateOf(instance.savedBackgroundColorIndex.coerceIn(0, imageBackgroundColors.lastIndex)) }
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
    var rotationAngle by remember { mutableFloatStateOf(instance.savedRotationAngle) }
    var rawRotationAngle by remember { mutableFloatStateOf(instance.savedRawRotationAngle) }
    var isViewLocked by remember { mutableStateOf(instance.savedViewLocked) }
    var lockedZoomFactor by remember { mutableFloatStateOf(instance.savedLockedZoomFactor) }
    var lockedFocus by remember {
        mutableStateOf(
            if (instance.savedLockedCentroidX != null && instance.savedLockedCentroidY != null &&
                instance.savedLockedCentroidX!!.isFinite() && instance.savedLockedCentroidY!!.isFinite()
            ) {
                Offset(
                    instance.savedLockedCentroidX!!.coerceIn(0f, 1f),
                    instance.savedLockedCentroidY!!.coerceIn(0f, 1f)
                )
            } else null
        )
    }
    var captureCurrentTransformOnLock by remember { mutableStateOf(false) }
    var hasHandedOff by remember { mutableStateOf(false) }
    var suppressedAutoplayRealPage by remember { mutableIntStateOf(instance.savedSuppressAutoplayRealPage) }
    var lockRestoredForVirtualPage by remember { mutableIntStateOf(-1) }
    var viewerWidth by remember { mutableIntStateOf(0) }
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
    var lastSeenMutationCounter by remember {
        mutableStateOf(com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.getLastMutationCounter())
    }

    val scope = rememberCoroutineScope()
    var imageUris by remember { mutableStateOf(instance.imageList.ifEmpty { listOf(instance.uri) }) }
    var imagePaths by remember { mutableStateOf(instance.imagePaths) }
    val imageList = imageUris
    val mediaQueueSession = instance.mediaQueueSession
    val realCount = imageList.size
    val isLooping = realCount > 1
    val virtualPageCount = if (isLooping) realCount * 1000 else realCount
    val initialVirtualPage = remember(realCount, instance.initialIndex) {
        if (isLooping) {
            val mid = virtualPageCount / 2
            (mid - (mid % realCount)) + instance.initialIndex.coerceIn(0, realCount - 1)
        } else {
            0
        }
    }
    val pagerState = rememberPagerState(
        initialPage = initialVirtualPage,
        pageCount = { virtualPageCount.coerceAtLeast(1) }
    )

    val safeIndex = if (realCount > 0) ((pagerState.currentPage % realCount) + realCount) % realCount else 0
    val currentUri = imageList.getOrNull(safeIndex)
    val knownPath = imagePaths.getOrNull(safeIndex) ?: imageInfo?.path
    val currentResolvedPath by produceState(initialValue = knownPath, knownPath, currentUri) {
        if (knownPath != null) {
            value = knownPath
        } else {
            val act = context as? ImageViewerActivity
            value = if (act != null) {
                withContext(Dispatchers.IO) {
                    ImageViewerActivity.resolveFilePath(act, currentUri ?: instance.uri)
                }
            } else {
                null
            }
        }
    }

    val archiveSession = remember { (context as? ImageViewerActivity)?.intent?.let { ArchiveMediaQueueManager.getOrCreateSession(it) } }

    // Sync system bars (status bar + transparent nav bar) with controls visibility (#192)
    LaunchedEffect(showControls) {
        (context as? ImageViewerActivity)?.configureImmersiveWindow(showControls)
    }

    // Reapply persisted screen brightness across autorotate / configuration changes (Item 6)
    LaunchedEffect(instance.savedScreenBrightness) {
        val saved = instance.savedScreenBrightness
        if (saved != null) {
            (context as? ImageViewerActivity)?.applySavedBrightness(saved)
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var isLifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(
            lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        )
    }
    DisposableEffect(lifecycleOwner, mediaQueueSession, realCount) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            isLifecycleStarted = lifecycleOwner.lifecycle.currentState.isAtLeast(
                androidx.lifecycle.Lifecycle.State.STARTED
            )
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                hasHandedOff = false
                val latestMutCounter = com.techflyers.compose.file.explorer.screen.main.tab.files.provider.StorageProvider.getLastMutationCounter()
                if (latestMutCounter != lastSeenMutationCounter) {
                    lastSeenMutationCounter = latestMutCounter
                    magickRetryNonce++
                }
                val saved = instance.savedScreenBrightness
                if (saved != null) {
                    (context as? ImageViewerActivity)?.applySavedBrightness(saved)
                }
                val mq = mediaQueueSession
                if (mq != null && realCount > 0 && mq.lastActiveIndex in 0 until realCount) {
                    val targetReal = mq.lastActiveIndex
                    val currentReal = ((pagerState.currentPage % realCount) + realCount) % realCount
                    if (targetReal != currentReal) {
                        suppressedAutoplayRealPage = targetReal
                        instance.savedSuppressAutoplayRealPage = targetReal
                        val baseVirtual = if (isLooping) {
                            pagerState.currentPage - currentReal
                        } else 0
                        scope.launch {
                            pagerState.scrollToPage((baseVirtual + targetReal).coerceIn(0, (virtualPageCount - 1).coerceAtLeast(0)))
                        }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(safeIndex, archiveSession) {
        archiveSession?.let { session ->
            ArchiveMediaQueueManager.prefetchWindow(session, safeIndex, windowSize = 3)
        }
    }

    fun handoffToMediaQueue(rawIndex: Int) {
        val session = mediaQueueSession ?: return
        if (hasHandedOff || (context as? Activity)?.isFinishing == true) return
        hasHandedOff = true
        suppressedAutoplayRealPage = rawIndex
        instance.savedSuppressAutoplayRealPage = rawIndex
        try {
            MediaQueueManager.openEntry(
                context = context,
                session = session,
                rawIndex = rawIndex,
                replaceCurrent = false,
                openedFromQueueViewer = true,
                suppressAutoplayOnce = true
            )
        } catch (t: Throwable) {
            hasHandedOff = false
            throw t
        }
    }

    // Track current queue index and optionally auto-launch Video/Audio only when autoplay is opted in.
    LaunchedEffect(pagerState.settledPage, mediaQueueSession, prefs.mediaQueueAutoplay) {
        if (mediaQueueSession != null && mediaQueueSession.entries.isNotEmpty()) {
            val settledReal = ((pagerState.settledPage % mediaQueueSession.entries.size) + mediaQueueSession.entries.size) % mediaQueueSession.entries.size
            mediaQueueSession.lastActiveIndex = settledReal
            if (suppressedAutoplayRealPage >= 0 && settledReal != suppressedAutoplayRealPage) {
                suppressedAutoplayRealPage = -1
                instance.savedSuppressAutoplayRealPage = -1
            }
            val entry = mediaQueueSession.entries[settledReal]
            if (entry.kind != MediaKind.IMAGE &&
                MediaQueueManager.shouldAutoLaunchFromQueue(
                    autoplayEnabled = prefs.mediaQueueAutoplay,
                    suppressOnce = settledReal == suppressedAutoplayRealPage
                )
            ) {
                handoffToMediaQueue(settledReal)
            }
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
        if (!isViewLocked) {
            rotationAngle = 0f
            rawRotationAngle = 0f
            instance.savedRotationAngle = 0f
            instance.savedRawRotationAngle = 0f
        }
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
    var brightnessHudValue by rememberSaveable { mutableFloatStateOf(instance.savedScreenBrightness?.takeIf { it >= 0f } ?: 0.5f) }
    var brightnessAccumulated by rememberSaveable { mutableFloatStateOf(instance.savedScreenBrightness?.takeIf { it >= 0f } ?: 0.5f) }
    var brightnessSystem by rememberSaveable { mutableFloatStateOf(0.5f) }
    var brightnessIsAutomatic by rememberSaveable { mutableStateOf(instance.savedScreenBrightness == -1f) }
    var brightnessReachedAutoDuringGesture by remember { mutableStateOf(false) }

    LaunchedEffect(showBrightnessHud, brightnessHudCount, isAdjustingBrightness) {
        if (showBrightnessHud && !isAdjustingBrightness) {
            delay(1000)
            showBrightnessHud = false
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        if (!isViewLocked) {
            isCurrentPageZoomed = false
        }
    }

    fun adjustBrightness(delta: Float) {
        val act = context as? Activity ?: return
        val step = com.techflyers.compose.file.explorer.screen.viewer.media.BrightnessControlHelper
            .computeNextBrightness(
                baseBrightness = brightnessAccumulated,
                deltaFraction = delta,
                systemBrightness = brightnessSystem,
                wasAutomatic = brightnessIsAutomatic,
                reachedAutoDuringGesture = brightnessReachedAutoDuringGesture
            )
        val wroteSystem = com.techflyers.compose.file.explorer.screen.viewer.media.BrightnessControlHelper
            .applyBrightness(
                activity = act,
                step = step,
                useSystemBrightness = prefs.useSystemBrightness
            )
        instance.savedScreenBrightness = if (wroteSystem) null else step.appliedValue

        brightnessIsAutomatic = step.isAutomatic
        brightnessReachedAutoDuringGesture = step.isAutomatic
        brightnessAccumulated = if (step.isAutomatic) 0f else step.hudFraction

        showBrightnessHud = true
        brightnessHudValue = step.hudFraction
    }

    fun handleViewerTap(tapOffset: Offset) {
        if (prefs.imageViewerEdgeTapNavigation && imageList.size > 1 && !isCurrentPageZoomed && viewerWidth > 0) {
            when {
                tapOffset.x < viewerWidth * 0.20f ->
                    scope.launch { pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0)) }
                tapOffset.x > viewerWidth * 0.80f ->
                    scope.launch { pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(virtualPageCount - 1)) }
                else -> showControls = !showControls
            }
        } else {
            showControls = !showControls
        }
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
                viewerWidth = coords.size.width
                viewerHeight = coords.size.height
            }
            .pointerInput(viewerHeight) {
                if (viewerHeight <= 0) return@pointerInput
                var lastTapUpTimeMs = 0L
                var lastTapUpPos = Offset.Zero
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val pointerId = down.id
                    val downTimeMs = down.uptimeMillis
                    val touchSlop = viewConfiguration.touchSlop
                    val startX = down.position.x
                    val startY = down.position.y
                    // Do not intercept double-tap + vertical drag smooth zoom (#181)!
                    val isSecondTapOfDoubleTap = (downTimeMs - lastTapUpTimeMs) in 0L..viewConfiguration.doubleTapTimeoutMillis &&
                        (down.position - lastTapUpPos).getDistance() <= touchSlop * 5f
                    var isBrightnessDragging = false
                    var gestureRejected = isSecondTapOfDoubleTap
                    var hasMoved = false
                    var wasMultiTouch = false

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount == 0) {
                            if (isBrightnessDragging) {
                                isAdjustingBrightness = false
                                brightnessHudCount++
                            } else if (!wasMultiTouch && !hasMoved) {
                                lastTapUpTimeMs = event.changes.firstOrNull()?.uptimeMillis ?: android.os.SystemClock.uptimeMillis()
                                lastTapUpPos = down.position
                            } else {
                                lastTapUpTimeMs = 0L
                            }
                            break
                        }
                        if (pressedCount > 1 || event.changes.size > 1) {
                            wasMultiTouch = true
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
                            } else if (!wasMultiTouch && !hasMoved) {
                                lastTapUpTimeMs = change?.uptimeMillis ?: android.os.SystemClock.uptimeMillis()
                                lastTapUpPos = down.position
                            } else {
                                lastTapUpTimeMs = 0L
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
                            if (abs(dragX) > touchSlop || abs(dragY) > touchSlop) {
                                hasMoved = true
                            }
                            if (abs(dragX) > touchSlop && abs(dragX) >= abs(dragY)) {
                                gestureRejected = true
                            } else if (abs(dragY) > touchSlop && abs(dragY) > abs(dragX) * 1.5f) {
                                isBrightnessDragging = true
                                isAdjustingBrightness = true
                                val act = context as? Activity
                                val lp = act?.window?.attributes
                                val usingSystem = com.techflyers.compose.file.explorer.screen.viewer.media.BrightnessControlHelper
                                    .canWriteSystemBrightness(context, prefs.useSystemBrightness)
                                val systemBrightness = com.techflyers.compose.file.explorer.screen.viewer.media.BrightnessControlHelper
                                    .readSystemBrightnessFraction(context)
                                val systemAuto = com.techflyers.compose.file.explorer.screen.viewer.media.BrightnessControlHelper
                                    .isSystemBrightnessAutomatic(context)
                                val isAuto = if (usingSystem) systemAuto else (lp == null || lp.screenBrightness < 0f)
                                val currentBrightness = if (usingSystem || lp == null || lp.screenBrightness < 0f) {
                                    systemBrightness
                                } else {
                                    lp.screenBrightness.coerceIn(0f, 1f)
                                }
                                brightnessSystem = systemBrightness
                                brightnessAccumulated = currentBrightness
                                brightnessIsAutomatic = isAuto
                                brightnessReachedAutoDuringGesture = false
                                adjustBrightness(change.positionChange().y / viewerHeight.toFloat())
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
            beyondViewportPageCount = prefs.viewerOffscreenPages.coerceIn(1, 3),
            key = { page -> page }
        ) { virtualPage ->
            val page = if (realCount > 0) ((virtualPage % realCount) + realCount) % realCount else 0
            val mqEntry = mediaQueueSession?.entries?.getOrNull(page)
            if (mqEntry != null && mqEntry.kind != MediaKind.IMAGE) {
                val previewModel = remember(mqEntry.path, mqEntry.uri) {
                    File(mqEntry.path).takeIf { mqEntry.path.isNotBlank() && it.isFile } ?: mqEntry.uri
                }
                val previewRequest = remember(context, previewModel) {
                    ImageRequest.Builder(context)
                        .data(previewModel)
                        .size(720)
                        .build()
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .clickable {
                            handoffToMediaQueue(page)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = previewRequest,
                        contentDescription = mqEntry.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.55f))
                    )
                    Column(
                        modifier = Modifier.padding(horizontal = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.6f),
                            modifier = Modifier
                                .size(76.dp)
                                .border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (mqEntry.kind == MediaKind.VIDEO) Icons.Rounded.PlayArrow else Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(44.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = mqEntry.displayName,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (mqEntry.kind == MediaKind.VIDEO) "Tap to play video" else "Tap to play audio",
                            color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                return@HorizontalPager
            }
            val pageUri = imageList.getOrNull(page) ?: return@HorizontalPager
            val zoomableState = rememberZoomableState(
                zoomSpec = ZoomSpec(
                    maxZoomFactor = 1000f,
                    overzoomEffect = OverzoomEffect.NoLimits
                )
            )
            val imageState = rememberZoomableImageState(zoomableState)

            // Wait until the image is displayed and measured before restoring/recording view lock (Item 13).
            LaunchedEffect(pagerState.currentPage, isViewLocked) {
                if (pagerState.currentPage == virtualPage) {
                    if (isViewLocked) {
                        lockRestoredForVirtualPage = -1
                        snapshotFlow {
                            val transform = zoomableState.contentTransformation
                            @Suppress("DEPRECATION")
                            val contentSize = transform.contentSize
                            imageState.isImageDisplayed &&
                                transform.isSpecified &&
                                contentSize.width > 0f &&
                                contentSize.width.isFinite() &&
                                contentSize.height > 0f &&
                                contentSize.height.isFinite() &&
                                transform.scale.scaleX > 0f &&
                                transform.scale.scaleX.isFinite() &&
                                transform.scale.scaleY > 0f &&
                                transform.scale.scaleY.isFinite() &&
                                viewerWidth > 0 &&
                                viewerHeight > 0
                        }.first { it }
                        if (captureCurrentTransformOnLock) {
                            captureCurrentTransformOnLock = false
                            if (pagerState.currentPage == virtualPage && isViewLocked) {
                                lockRestoredForVirtualPage = virtualPage
                            }
                        } else if (lockedZoomFactor > 1.02f) {
                            val targetZoom = lockedZoomFactor.coerceIn(1f, zoomableState.zoomSpec.maximum.factor)
                            val initialTransform = zoomableState.contentTransformation
                            @Suppress("DEPRECATION")
                            val initialContentSize = initialTransform.contentSize
                            val initialUz = initialTransform.scaleMetadata.userZoom
                            val targetFocus = lockedFocus
                            var restored = false
                            try {
                                if (initialUz <= 1.001f) {
                                    val centroidPair = targetFocus?.let { focus ->
                                        ViewLockMath.computeZoomToCentroid(
                                            focusX = focus.x,
                                            focusY = focus.y,
                                            contentWidth = initialContentSize.width,
                                            contentHeight = initialContentSize.height,
                                            baseScaleX = initialTransform.scale.scaleX,
                                            baseScaleY = initialTransform.scale.scaleY,
                                            baseOffsetX = initialTransform.offset.x,
                                            baseOffsetY = initialTransform.offset.y,
                                            targetZoom = targetZoom,
                                            viewerWidth = viewerWidth.toFloat(),
                                            viewerHeight = viewerHeight.toFloat()
                                        )
                                    }
                                    val targetCentroid = if (centroidPair != null) {
                                        Offset(centroidPair.first, centroidPair.second)
                                    } else {
                                        Offset(viewerWidth / 2f, viewerHeight / 2f)
                                    }
                                    val finalZoom = ImageZoomSequence.toTelephotoFinalZoom(
                                        targetUserZoom = targetZoom,
                                        initialScaleX = initialTransform.scaleMetadata.initialScale.scaleX,
                                        initialScaleY = initialTransform.scaleMetadata.initialScale.scaleY
                                    )
                                    if (finalZoom != null) {
                                        zoomableState.zoomTo(
                                            zoomFactor = finalZoom,
                                            centroid = targetCentroid,
                                            animationSpec = snap()
                                        )
                                    } else {
                                        zoomableState.zoomBy(
                                            zoomFactor = targetZoom / initialUz.coerceAtLeast(0.01f),
                                            centroid = targetCentroid,
                                            animationSpec = snap()
                                        )
                                    }
                                    val applied = withTimeoutOrNull(500L) {
                                        snapshotFlow { zoomableState.contentTransformation }
                                            .first {
                                                it.isSpecified &&
                                                    abs(it.scaleMetadata.userZoom - targetZoom) <= maxOf(0.05f, targetZoom * 0.02f)
                                            }
                                    }
                                    restored = applied != null
                                } else {
                                    if (abs(initialUz - targetZoom) > 0.01f) {
                                        val finalZoom = ImageZoomSequence.toTelephotoFinalZoom(
                                            targetUserZoom = targetZoom,
                                            initialScaleX = initialTransform.scaleMetadata.initialScale.scaleX,
                                            initialScaleY = initialTransform.scaleMetadata.initialScale.scaleY
                                        )
                                        if (finalZoom != null) {
                                            zoomableState.zoomTo(
                                                zoomFactor = finalZoom,
                                                centroid = Offset(viewerWidth / 2f, viewerHeight / 2f),
                                                animationSpec = snap()
                                            )
                                        } else {
                                            zoomableState.zoomBy(
                                                zoomFactor = targetZoom / initialUz.coerceAtLeast(0.01f),
                                                centroid = Offset(viewerWidth / 2f, viewerHeight / 2f),
                                                animationSpec = snap()
                                            )
                                        }
                                    }
                                    val afterZoom = withTimeoutOrNull(500L) {
                                        snapshotFlow { zoomableState.contentTransformation }
                                            .first {
                                                it.isSpecified &&
                                                    abs(it.scaleMetadata.userZoom - targetZoom) <= maxOf(0.05f, targetZoom * 0.02f)
                                            }
                                    }
                                    if (afterZoom != null) {
                                        if (targetFocus != null) {
                                            @Suppress("DEPRECATION")
                                            val afterContentSize = afterZoom.contentSize
                                            val panPair = ViewLockMath.computeRestorePanDelta(
                                                focusX = targetFocus.x,
                                                focusY = targetFocus.y,
                                                contentWidth = afterContentSize.width,
                                                contentHeight = afterContentSize.height,
                                                scaleX = afterZoom.scale.scaleX,
                                                scaleY = afterZoom.scale.scaleY,
                                                offsetX = afterZoom.offset.x,
                                                offsetY = afterZoom.offset.y,
                                                viewerWidth = viewerWidth.toFloat(),
                                                viewerHeight = viewerHeight.toFloat()
                                            )
                                            if (panPair != null && (abs(panPair.first) > 0.5f || abs(panPair.second) > 0.5f)) {
                                                val beforeOffset = afterZoom.offset
                                                zoomableState.panBy(
                                                    offset = Offset(panPair.first, panPair.second),
                                                    animationSpec = snap()
                                                )
                                                withTimeoutOrNull(150L) {
                                                    snapshotFlow { zoomableState.contentTransformation.offset }
                                                        .first { it != beforeOffset }
                                                }
                                            }
                                        }
                                        restored = true
                                    }
                                }
                            } catch (t: CancellationException) {
                                throw t
                            } catch (_: Throwable) {
                            }
                            if (restored && pagerState.currentPage == virtualPage && isViewLocked) {
                                lockRestoredForVirtualPage = virtualPage
                            }
                        } else {
                            var ready = true
                            if (zoomableState.contentTransformation.scaleMetadata.userZoom > 1.02f) {
                                ready = false
                                try {
                                    zoomableState.resetZoom(animationSpec = snap())
                                    val resetApplied = withTimeoutOrNull(500L) {
                                        snapshotFlow { zoomableState.contentTransformation }
                                            .first { it.isSpecified && it.scaleMetadata.userZoom <= 1.02f }
                                    }
                                    ready = resetApplied != null
                                } catch (t: CancellationException) {
                                    throw t
                                } catch (_: Throwable) {
                                }
                            }
                            if (ready && pagerState.currentPage == virtualPage && isViewLocked) {
                                lockRestoredForVirtualPage = virtualPage
                            }
                        }
                    } else {
                        lockRestoredForVirtualPage = -1
                        try {
                            zoomableState.resetZoom()
                        } catch (t: CancellationException) {
                            throw t
                        } catch (_: Throwable) {
                        }
                    }
                }
            }

            LaunchedEffect(pagerState.currentPage, zoomableState.contentTransformation, isViewLocked, lockRestoredForVirtualPage) {
                if (pagerState.currentPage == virtualPage) {
                    val transform = zoomableState.contentTransformation
                    if (transform.isSpecified) {
                        isCurrentPageZoomed = transform.scaleMetadata.userZoom > 1.02f
                        if (isViewLocked && lockRestoredForVirtualPage == virtualPage) {
                            val uz = transform.scaleMetadata.userZoom.coerceAtLeast(1f)
                            lockedZoomFactor = uz
                            instance.savedLockedZoomFactor = uz
                            if (uz > 1.02f) {
                                @Suppress("DEPRECATION")
                                val contentSize = transform.contentSize
                                val focus = ViewLockMath.captureNormalizedFocus(
                                    offsetX = transform.offset.x,
                                    offsetY = transform.offset.y,
                                    scaleX = transform.scale.scaleX,
                                    scaleY = transform.scale.scaleY,
                                    contentWidth = contentSize.width,
                                    contentHeight = contentSize.height,
                                    viewerWidth = viewerWidth.toFloat(),
                                    viewerHeight = viewerHeight.toFloat()
                                )
                                if (focus != null) {
                                    lockedFocus = Offset(focus.x, focus.y)
                                    instance.savedLockedCentroidX = focus.x
                                    instance.savedLockedCentroidY = focus.y
                                }
                            } else {
                                lockedFocus = null
                                instance.savedLockedCentroidX = null
                                instance.savedLockedCentroidY = null
                            }
                        }
                    }
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                val targetPath = imagePaths.getOrNull(page)
                var isExtracted by remember(pageUri, targetPath) {
                    mutableStateOf(targetPath == null || ArchiveMediaQueueManager.isExtractedMemoryOnly(targetPath))
                }

                LaunchedEffect(pageUri, targetPath, archiveSession) {
                    if (targetPath != null && !isExtracted) {
                        val alreadyOnDisk = withContext(Dispatchers.IO) {
                            ArchiveMediaQueueManager.isExtracted(targetPath)
                        }
                        if (alreadyOnDisk) {
                            isExtracted = true
                        } else if (archiveSession != null) {
                            try {
                                ArchiveMediaQueueManager.ensureExtracted(archiveSession, page)
                            } catch (t: Throwable) {
                                if (t is CancellationException) throw t
                                logger.logError(t)
                            }
                            isExtracted = withContext(Dispatchers.IO) {
                                ArchiveMediaQueueManager.isExtracted(targetPath)
                            }
                        }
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
                        if (pagerState.currentPage != virtualPage) {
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
                    val magickInstalled = remember(context, magickRetryNonce) {
                        MagickEngine.isEngineAvailableFast(context)
                    }

                    LaunchedEffect(pageUri, shouldUseMagick, frameIndex, magickRetryNonce, magickInstalled, preflightChecked) {
                        if (!preflightChecked || (isError && !magickMissingError)) return@LaunchedEffect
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
                        if (!MagickEngine.isEngineAvailable(context)) {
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
                            if (shouldPrompt && virtualPage == pagerState.currentPage && !autoPromptedForPage) {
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
                            if (virtualPage == pagerState.currentPage) {
                                imageDimensions = "${decoded.originalWidth}" to "${decoded.originalHeight}"
                            }
                        } else if (forceMagickSwGlobal && !forceMagickIntent && forceMagickByUri[uriKey] != true) {
                            // Global MAGICK preference couldn't decode; record native/plugin error and fall back cleanly to built-in Coil.
                            val fallbackReason = MagickEngine.lastErrorFor(uri = pageUri, explicitPath = targetPath)
                                ?: "ImageMagick could not decode this image."
                            magickFailedError = fallbackReason
                            if (fallbackReason.contains("not bundled in this plugin build", ignoreCase = true) ||
                                fallbackReason.contains("not trusted", ignoreCase = true)
                            ) {
                                globalClass.showMsg("$fallbackReason Falling back to built-in viewer.")
                            }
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
                        if (virtualPage == pagerState.currentPage && !showMagickDownloadDialog && !errorDialogDismissed) {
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
                            targetPath?.let(::File) ?: pageUri
                        } else {
                            Unit
                        }

                        if (activeModelData !== Unit) {
                            val isPageActive = virtualPage == pagerState.currentPage && isLifecycleStarted
                            val activeAnimatable = remember(image) {
                                ((image as? DrawableImage)?.drawable as? android.graphics.drawable.Animatable)
                            }
                            LaunchedEffect(activeAnimatable, isPageActive) {
                                if (activeAnimatable != null) {
                                    if (isPageActive) activeAnimatable.start() else activeAnimatable.stop()
                                }
                            }
                            androidx.compose.runtime.SideEffect {
                                if (!isPageActive) {
                                    activeAnimatable?.stop()
                                }
                            }
                            DisposableEffect(activeAnimatable) {
                                onDispose {
                                    activeAnimatable?.stop()
                                }
                            }
                            ZoomableAsyncImage(
                                model = ImageRequest.Builder(LocalContext.current)
                                    .data(activeModelData)
                                    .crossfade(false)
                                    .apply {
                                        if (magickRetryNonce > 0 && activeModelData !is Bitmap) {
                                            val key = "${targetPath ?: pageUri}#r$magickRetryNonce"
                                            memoryCacheKey(key)
                                            diskCacheKey(key)
                                        }
                                        if (bypassMagickByUri[uriKey] == true) {
                                            extras[MagickImageDecoder.BYPASS_MAGICK_KEY] = true
                                        } else {
                                            extras[MagickImageDecoder.ALLOW_ANY_FORMAT_KEY] = true
                                        }
                                    }
                                    .listener(
                                        onSuccess = { _, state ->
                                            if (virtualPage != pagerState.currentPage || !isLifecycleStarted) {
                                                ((state.image as? DrawableImage)?.drawable as? android.graphics.drawable.Animatable)?.stop()
                                            }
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
                                            if (virtualPage == pagerState.currentPage && magickBitmap == null) {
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
                                                if (MagickEngine.isEngineAvailable(context) && magickFallbackPolicy != 2) {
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
                                                    ) && virtualPage == pagerState.currentPage && !autoPromptedForPage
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
                                onClick = { offset -> handleViewerTap(offset) },
                                onDoubleClick = remember {
                                    object : DoubleClickToZoomListener {
                                        override suspend fun onDoubleClick(state: ZoomableState, centroid: Offset) {
                                            val transform = state.contentTransformation
                                            val cur = transform.scaleMetadata.userZoom
                                            val nextUserZoom = ImageZoomSequence.nextUserZoom(cur)
                                            if (nextUserZoom == null) {
                                                state.resetZoom()
                                            } else {
                                                val finalZoom = ImageZoomSequence.toTelephotoFinalZoom(
                                                    targetUserZoom = nextUserZoom,
                                                    initialScaleX = transform.scaleMetadata.initialScale.scaleX,
                                                    initialScaleY = transform.scaleMetadata.initialScale.scaleY
                                                )
                                                if (finalZoom != null) {
                                                    state.zoomTo(zoomFactor = finalZoom, centroid = centroid)
                                                } else {
                                                    state.zoomBy(
                                                        zoomFactor = nextUserZoom / cur.coerceAtLeast(0.01f),
                                                        centroid = centroid
                                                    )
                                                }
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        if (virtualPage == pagerState.currentPage || isViewLocked) {
                                            val rad = Math.toRadians(rotationAngle.toDouble())
                                            val sinA = abs(kotlin.math.sin(rad)).toFloat()
                                            val cosA = abs(kotlin.math.cos(rad)).toFloat()
                                            val w = imageDimensions.first.toFloatOrNull() ?: 0f
                                            val h = imageDimensions.second.toFloatOrNull() ?: 0f
                                            val fitScale = if (w > 0f && h > 0f && sinA > 0.01f) {
                                                val aspect = w / h
                                                val req = maxOf(cosA + sinA * aspect, cosA + sinA / aspect)
                                                if (req > 1f) 1f / req else 1f
                                            } else 1f
                                            rotationZ = rotationAngle
                                            scaleX = fitScale
                                            scaleY = fitScale
                                        }
                                    }
                                    .background(imageBackgroundColors[currentImageBackgroundColorIndex])
                            )
                        }

                        if (isLoading) LoadingState()

                        LaunchedEffect(image, pagerState.currentPage) {
                            if (image != null && virtualPage == pagerState.currentPage && magickBitmap == null) {
                                image?.let {
                                    imageDimensions = "${it.width}" to "${it.height}"
                                }
                            }
                        }

                        LaunchedEffect(image) {
                            val currentImage = image
                            if (currentImage != null && virtualPage == pagerState.currentPage) {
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
                        "${(brightnessHudValue * 100).roundToInt()}%"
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
            modifier = Modifier.statusBarsPadding(),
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
                } else if (MagickEngine.isEngineAvailable(context)) {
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
                            val openIntent = com.techflyers.compose.file.explorer.common.IntentUriHelper.buildViewIntent(
                                uri = openUri,
                                mimeType = mimeType
                            )
                            runCatching {
                                context.startActivity(
                                    com.techflyers.compose.file.explorer.common.IntentUriHelper.createGrantingChooser(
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
                isLocked = isViewLocked,
                onToggleLock = {
                    isViewLocked = !isViewLocked
                    instance.savedViewLocked = isViewLocked
                    if (isViewLocked) {
                        captureCurrentTransformOnLock = true
                    } else {
                        captureCurrentTransformOnLock = false
                        lockedZoomFactor = 1f
                        lockedFocus = null
                        lockRestoredForVirtualPage = -1
                        instance.savedLockedZoomFactor = 1f
                        instance.savedLockedCentroidX = null
                        instance.savedLockedCentroidY = null
                    }
                    globalClass.showMsg(if (isViewLocked) "View locks preserved across swipes" else "View locks unlocked")
                },
                onInvertBackgroundColors = {
                    val nextBg = (currentImageBackgroundColorIndex + 1) % imageBackgroundColors.size
                    currentImageBackgroundColorIndex = nextBg
                    instance.savedBackgroundColorIndex = nextBg
                },
                onRotate = {
                    rawRotationAngle = (rotationAngle + 90f) % 360f
                    rotationAngle = rawRotationAngle
                    instance.savedRawRotationAngle = rawRotationAngle
                    instance.savedRotationAngle = rotationAngle
                },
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

        // Large-screen landscape: subtle left/right navigation chevrons (loop-aware)
        if (isLargeLandscape && imageList.size > 1) {
            androidx.compose.animation.AnimatedVisibility(
                visible = showControls,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 16.dp)
            ) {
                Surface(
                    onClick = { scope.launch { pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0)) } },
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
                visible = showControls,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 16.dp)
            ) {
                Surface(
                    onClick = { scope.launch { pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(virtualPageCount - 1)) } },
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
                        val openUri = com.techflyers.compose.file.explorer.common.IntentUriHelper.toShareableUri(context, currentUri)
                        val mimeType = com.techflyers.compose.file.explorer.common.IntentUriHelper.resolveMimeType(context, openUri, "image/*")
                        val openIntent = com.techflyers.compose.file.explorer.common.IntentUriHelper.buildViewIntent(openUri, mimeType)
                        runCatching {
                            context.startActivity(
                                com.techflyers.compose.file.explorer.common.IntentUriHelper.createGrantingChooser(
                                    openIntent,
                                    context.getString(R.string.open_with)
                                )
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
                            val deletedIndex = safeIndex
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
                                } else {
                                    val targetRealIndex = if (deletedIndex >= remainingUris.size) {
                                        remainingUris.lastIndex
                                    } else {
                                        deletedIndex
                                    }
                                    val newVirtualTarget = if (remainingUris.size > 1) {
                                        val newMid = (remainingUris.size * 1000) / 2
                                        (newMid - (newMid % remainingUris.size)) + targetRealIndex
                                    } else {
                                        0
                                    }
                                    isDeleting = true
                                    scope.launch {
                                        try {
                                            imageUris = remainingUris
                                            imagePaths = remainingPaths
                                            pagerState.scrollToPage(newVirtualTarget)
                                        } finally {
                                            isDeleting = false
                                        }
                                    }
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
    isLocked: Boolean,
    onToggleLock: () -> Unit,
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
        modifier = modifier.fillMaxWidth().navigationBarsPadding().padding(24.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ActionButton(
            icon = if (isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
            onClick = onToggleLock,
            tint = if (isLocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            backgroundColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isLocked) 0.28f else 0.15f)
        )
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
