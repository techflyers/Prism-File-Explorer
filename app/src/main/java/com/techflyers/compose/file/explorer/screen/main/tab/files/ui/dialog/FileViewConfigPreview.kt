package com.techflyers.compose.file.explorer.screen.main.tab.files.ui.dialog

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.BadgeSizeStyle
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.DateDisplayStyle
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.GalleryBadgeOverlayStyle
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.GalleryFilenameBackdrop
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.GalleryFilenamePosition
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ItemBadgeData
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ViewConfigs
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ViewDisplayHelpers
import com.techflyers.compose.file.explorer.screen.main.tab.files.misc.ViewType
import com.techflyers.compose.file.explorer.screen.main.tab.files.ui.formatFolderItemCount

@Composable
internal fun CollapsibleConfigSection(
    title: String,
    subtitle: String? = null,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content
                )
            }
        }
    }
}

@Composable
internal fun <T> OptionChipRow(
    label: String,
    options: List<T>,
    selected: T,
    optionLabel: (T) -> String,
    onSelected: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelected(option) },
                    label = {
                        Text(
                            text = optionLabel(option),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                )
            }
        }
    }
}

@Composable
internal fun StyledViewBadge(
    text: String,
    style: GalleryBadgeOverlayStyle,
    sizeStyle: BadgeSizeStyle,
    opacityPercent: Int,
    effectiveCols: Int,
    modifier: Modifier = Modifier
) {
    val alpha = (opacityPercent.coerceIn(20, 100) / 100f)
    val fontSize = ViewDisplayHelpers.badgeFontSizeSp(sizeStyle, effectiveCols).sp
    val padH = ViewDisplayHelpers.badgeHorizontalPaddingDp(sizeStyle).dp
    val padV = ViewDisplayHelpers.badgeVerticalPaddingDp(sizeStyle).dp
    val scheme = MaterialTheme.colorScheme

    if (style == GalleryBadgeOverlayStyle.TEXT_ONLY) {
        Text(
            text = text,
            color = Color.White,
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.85f),
                    offset = Offset(0f, 1f),
                    blurRadius = 3f
                )
            ),
            modifier = modifier.padding(horizontal = 2.dp, vertical = 1.dp)
        )
        return
    }

    val containerColor = when (style) {
        GalleryBadgeOverlayStyle.DARK_PILL -> Color.Black.copy(alpha = alpha)
        GalleryBadgeOverlayStyle.LIGHT_PILL -> scheme.secondaryContainer.copy(alpha = alpha)
        GalleryBadgeOverlayStyle.TRANSLUCENT -> scheme.surface.copy(alpha = alpha)
        GalleryBadgeOverlayStyle.TEXT_ONLY -> Color.Transparent
    }
    val contentColor = when (style) {
        GalleryBadgeOverlayStyle.DARK_PILL -> Color.White
        GalleryBadgeOverlayStyle.LIGHT_PILL -> scheme.onSecondaryContainer
        GalleryBadgeOverlayStyle.TRANSLUCENT -> scheme.onSurface
        GalleryBadgeOverlayStyle.TEXT_ONLY -> Color.White
    }

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
    ) {
        Text(
            text = text,
            color = contentColor,
            fontSize = fontSize,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = padH, vertical = padV)
        )
    }
}

@Composable
internal fun DisplayModeLivePreview(
    configs: ViewConfigs,
    modifier: Modifier = Modifier
) {
    val effectiveType = configs.effectiveViewType()
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Preview",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold
            )
            when (effectiveType) {
                ViewType.GALLERY -> GalleryPreviewRow(configs)
                ViewType.GRID -> GridPreviewRow(configs)
                ViewType.LIST -> ListPreviewRows(configs)
                ViewType.DETAILED -> DetailedPreviewRows(configs)
            }
        }
    }
}

@Composable
private fun GalleryPreviewRow(configs: ViewConfigs) {
    val gap = ViewDisplayHelpers.resolveGalleryGapDp(configs.itemSpacing).dp
    val corner = configs.thumbnailCornerStyle.radiusDp.dp
    val nameVis = configs.effectiveGalleryNameVisibility()
    val cols = configs.effectiveColumnCount()
    val showPin = configs.showPinIndicator
    val globalHideExt = globalClass.preferencesManager.hideFileExtensions
    val dateLabel = when (configs.dateDisplayStyle) {
        DateDisplayStyle.FULL -> "Dec 24"
        else -> "2h ago"
    }

    data class Sample(
        val name: String,
        val ext: String,
        val isFolder: Boolean,
        val isMedia: Boolean,
        val isVideo: Boolean,
        val isApk: Boolean,
        val badgeData: ItemBadgeData,
        val sizeText: String?,
        val dateText: String,
        val gradient: List<Color>,
        val pinned: Boolean
    )

    val samples = listOf(
        Sample(
            name = "clip.mp4",
            ext = "mp4",
            isFolder = false,
            isMedia = true,
            isVideo = true,
            isApk = false,
            badgeData = ItemBadgeData("MP4 • 01:24", "MP4", "01:24", null),
            sizeText = "18 MB",
            dateText = dateLabel,
            gradient = listOf(Color(0xFF0F766E), Color(0xFF38BDF8)),
            pinned = true
        ),
        Sample(
            name = "Prism.apk",
            ext = "apk",
            isFolder = false,
            isMedia = false,
            isVideo = false,
            isApk = true,
            badgeData = ItemBadgeData("APK • v2.8", "APK", "v2.8", null, apkVersionName = "2.8", apkVersionCode = "20800"),
            sizeText = "43 MB",
            dateText = dateLabel,
            gradient = listOf(Color(0xFF1E3A8A), Color(0xFF2563EB)),
            pinned = false
        ),
        Sample(
            name = "Trips",
            ext = "",
            isFolder = true,
            isMedia = false,
            isVideo = false,
            isApk = false,
            badgeData = ItemBadgeData(null, null, null, "12"),
            sizeText = null,
            dateText = "Yesterday",
            gradient = listOf(Color(0xFFD97706), Color(0xFFF59E0B)),
            pinned = false
        )
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(maxOf(gap, 4.dp))
    ) {
        samples.forEach { sample ->
            Column(modifier = Modifier.weight(1f)) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(configs.galleryAspectRatio.ratio)
                        .clip(RoundedCornerShape(corner))
                        .background(Brush.linearGradient(sample.gradient))
                ) {
                    val showBadges = ViewDisplayHelpers.shouldShowBadge(
                        configs.galleryBadgeVisibilityRule,
                        maxWidth.value,
                        sample.isFolder
                    )
                    val tl = if (showBadges) ViewDisplayHelpers.formatBadgeText(
                        configs.galleryTopLeftBadge, sample.isFolder, sample.ext,
                        sample.badgeData, sample.sizeText, sample.dateText, configs.galleryShowFolderCount, configs.apkVersionStyle
                    ) else null
                    val tr = if (showBadges) ViewDisplayHelpers.formatBadgeText(
                        configs.galleryTopRightBadge, sample.isFolder, sample.ext,
                        sample.badgeData, sample.sizeText, sample.dateText, configs.galleryShowFolderCount, configs.apkVersionStyle
                    ) else null
                    val bl = if (showBadges) ViewDisplayHelpers.formatBadgeText(
                        configs.galleryBottomLeftBadge, sample.isFolder, sample.ext,
                        sample.badgeData, sample.sizeText, sample.dateText, configs.galleryShowFolderCount, configs.apkVersionStyle
                    ) else null
                    val br = if (showBadges) ViewDisplayHelpers.formatBadgeText(
                        configs.galleryBottomRightBadge, sample.isFolder, sample.ext,
                        sample.badgeData, sample.sizeText, sample.dateText, configs.galleryShowFolderCount, configs.apkVersionStyle
                    ) else null

                    val visibleExtShown = (tl != null && ViewDisplayHelpers.badgeShowsExtension(configs.galleryTopLeftBadge)) ||
                        (tr != null && ViewDisplayHelpers.badgeShowsExtension(configs.galleryTopRightBadge)) ||
                        (bl != null && ViewDisplayHelpers.badgeShowsExtension(configs.galleryBottomLeftBadge)) ||
                        (br != null && ViewDisplayHelpers.badgeShowsExtension(configs.galleryBottomRightBadge))

                    val (shownName, _) = ViewDisplayHelpers.formatDisplayName(
                        displayName = sample.name,
                        extension = sample.ext,
                        isFolder = sample.isFolder,
                        extMode = configs.extensionDisplayMode,
                        globalHideExt = globalHideExt,
                        stripWhenBadged = configs.galleryStripExtWhenBadged,
                        visibleBadgesShowExt = visibleExtShown
                    )

                    val showName = ViewDisplayHelpers.shouldShowGalleryName(
                        nameVis, configs.galleryFilenamePosition, sample.isFolder, sample.isMedia
                    )
                    val showOverlayName = showName && configs.galleryFilenamePosition == GalleryFilenamePosition.OVERLAY_BOTTOM

                    val previewIconFraction = configs.galleryIconSizePercent.coerceIn(28, 75) / 100f
                    Icon(
                        imageVector = when {
                            sample.isFolder -> Icons.Rounded.Folder
                            sample.isVideo -> Icons.Rounded.PlayArrow
                            sample.isApk -> Icons.Rounded.Android
                            else -> Icons.Rounded.Description
                        },
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .then(
                                if (sample.isVideo && configs.galleryShowMediaTypeIndicator) {
                                    Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.45f))
                                        .padding(4.dp)
                                } else {
                                    Modifier.fillMaxSize(
                                        if (sample.isApk) (previewIconFraction + 0.08f).coerceAtMost(0.8f)
                                        else previewIconFraction
                                    )
                                }
                            )
                    )

                    if (tl != null || tr != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            if (tl != null) {
                                StyledViewBadge(
                                    text = tl,
                                    style = configs.galleryBadgeStyle,
                                    sizeStyle = configs.galleryBadgeSize,
                                    opacityPercent = configs.galleryBadgeOpacityPercent,
                                    effectiveCols = cols,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                            } else Spacer(Modifier.width(0.dp))
                            if (tr != null) {
                                Spacer(Modifier.width(2.dp))
                                StyledViewBadge(
                                    text = tr,
                                    style = configs.galleryBadgeStyle,
                                    sizeStyle = configs.galleryBadgeSize,
                                    opacityPercent = configs.galleryBadgeOpacityPercent,
                                    effectiveCols = cols
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                    ) {
                        if (bl != null || br != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                if (bl != null) {
                                    StyledViewBadge(
                                        text = bl,
                                        style = configs.galleryBadgeStyle,
                                        sizeStyle = configs.galleryBadgeSize,
                                        opacityPercent = configs.galleryBadgeOpacityPercent,
                                        effectiveCols = cols,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                } else Spacer(Modifier.width(0.dp))
                                if (br != null) {
                                    Spacer(Modifier.width(2.dp))
                                    StyledViewBadge(
                                        text = br,
                                        style = configs.galleryBadgeStyle,
                                        sizeStyle = configs.galleryBadgeSize,
                                        opacityPercent = configs.galleryBadgeOpacityPercent,
                                        effectiveCols = cols
                                    )
                                }
                            }
                        }
                        if (showOverlayName) {
                            val backdropAlpha = (configs.galleryFilenameOpacityPercent.coerceIn(10, 100) / 100f)
                            val overlayMod = when (configs.galleryFilenameBackdrop) {
                                GalleryFilenameBackdrop.SCRIM_SOLID ->
                                    Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = backdropAlpha))
                                GalleryFilenameBackdrop.GRADIENT ->
                                    Modifier.background(
                                        Brush.verticalGradient(
                                            listOf(Color.Transparent, Color.Black.copy(alpha = backdropAlpha))
                                        )
                                    )
                                GalleryFilenameBackdrop.NONE -> Modifier
                            }
                            val textColor = when (configs.galleryFilenameBackdrop) {
                                GalleryFilenameBackdrop.GRADIENT -> Color.White
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                            val subText = listOfNotNull(
                                if (configs.galleryShowSizeWithName) {
                                    if (sample.isFolder) {
                                        if (configs.galleryShowFolderCount) formatFolderItemCount(sample.badgeData.folderCount) else null
                                    } else sample.sizeText
                                } else null,
                                if (configs.galleryShowDateWithName) sample.dateText else null
                            ).joinToString(" • ")
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(overlayMod)
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                horizontalAlignment = when (
                                    ViewDisplayHelpers.resolveTextAlign(configs.filenameAlignment, TextAlign.Center)
                                ) {
                                    TextAlign.Start -> Alignment.Start
                                    else -> Alignment.CenterHorizontally
                                }
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (showPin && sample.pinned) {
                                        Icon(
                                            Icons.Rounded.PushPin,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(9.dp).padding(end = 1.dp)
                                        )
                                    }
                                    Text(
                                        text = shownName,
                                        color = textColor,
                                        fontSize = 9.sp,
                                        maxLines = configs.filenameMaxLines.coerceIn(1, 2),
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = ViewDisplayHelpers.resolveTextAlign(configs.filenameAlignment, TextAlign.Center)
                                    )
                                }
                                if (subText.isNotEmpty()) {
                                    Text(
                                        text = subText,
                                        color = textColor.copy(alpha = 0.8f),
                                        fontSize = 7.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
                val showBelowName = ViewDisplayHelpers.shouldShowGalleryName(
                    nameVis, configs.galleryFilenamePosition, sample.isFolder, sample.isMedia
                ) && configs.galleryFilenamePosition == GalleryFilenamePosition.BELOW
                if (showBelowName) {
                    val subText = listOfNotNull(
                        if (configs.galleryShowSizeWithName) {
                            if (sample.isFolder) {
                                if (configs.galleryShowFolderCount) formatFolderItemCount(sample.badgeData.folderCount) else null
                            } else sample.sizeText
                        } else null,
                        if (configs.galleryShowDateWithName) sample.dateText else null
                    ).joinToString(" • ")
                    val (shownName, _) = ViewDisplayHelpers.formatDisplayName(
                        sample.name, sample.ext, sample.isFolder, configs.extensionDisplayMode,
                        globalHideExt, configs.galleryStripExtWhenBadged, false
                    )
                    Text(
                        text = shownName,
                        fontSize = 9.sp,
                        maxLines = configs.filenameMaxLines.coerceIn(1, 2),
                        overflow = TextOverflow.Ellipsis,
                        textAlign = ViewDisplayHelpers.resolveTextAlign(configs.filenameAlignment, TextAlign.Center),
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                    )
                    if (subText.isNotEmpty()) {
                        Text(
                            text = subText,
                            fontSize = 7.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = ViewDisplayHelpers.resolveTextAlign(configs.filenameAlignment, TextAlign.Center),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GridPreviewRow(configs: ViewConfigs) {
    val corner = configs.thumbnailCornerStyle.radiusDp.dp
    val pad = ViewDisplayHelpers.resolveGridPaddingDp(configs.itemSpacing).dp
    val cols = configs.effectiveColumnCount()
    val globalHideExt = globalClass.preferencesManager.hideFileExtensions
    val dateLabel = if (configs.dateDisplayStyle == DateDisplayStyle.RELATIVE) "2h ago" else "Dec 24"
    val align = ViewDisplayHelpers.resolveTextAlign(
        configs.filenameAlignment,
        if (cols == 1) TextAlign.Start else TextAlign.Center
    )

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(
            Triple("photo.jpg", ItemBadgeData("JPG • 4K", "JPG", "4K", null), "4.2 MB" to true),
            Triple("notes.pdf", ItemBadgeData("PDF • 8p", "PDF", "8p", null), "1.1 MB" to false)
        ).forEach { (name, data, sizeAndMedia) ->
            val (sizeStr, isMedia) = sizeAndMedia
            val ext = name.substringAfterLast('.')
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = pad * 0.5f),
                horizontalAlignment = if (align == TextAlign.Start) Alignment.Start else Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .aspectRatio(configs.gridAspectRatio.ratio)
                        .clip(RoundedCornerShape(corner))
                        .background(
                            if (isMedia) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.tertiaryContainer
                        )
                ) {
                    Icon(
                        imageVector = if (isMedia) Icons.Rounded.PlayArrow else Icons.Rounded.Description,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.align(Alignment.Center).size(26.dp)
                    )
                    val tl = ViewDisplayHelpers.formatBadgeText(
                        configs.gridCornerBadgeTopLeft, false, ext, data, sizeStr, dateLabel, configs.gridShowFolderCount, configs.apkVersionStyle
                    )
                    val tr = ViewDisplayHelpers.formatBadgeText(
                        configs.gridCornerBadgeTopRight, false, ext, data, sizeStr, dateLabel, configs.gridShowFolderCount, configs.apkVersionStyle
                    )
                    if (tl != null) {
                        StyledViewBadge(
                            tl, configs.gridBadgeStyle, configs.gridBadgeSize, configs.gridBadgeOpacityPercent, cols,
                            Modifier.align(Alignment.TopStart).padding(3.dp)
                        )
                    }
                    if (tr != null) {
                        StyledViewBadge(
                            tr, configs.gridBadgeStyle, configs.gridBadgeSize, configs.gridBadgeOpacityPercent, cols,
                            Modifier.align(Alignment.TopEnd).padding(3.dp)
                        )
                    }
                }
                if (ViewDisplayHelpers.shouldShowGridName(configs.gridNameVisibility, isMedia)) {
                    val (shownName, _) = ViewDisplayHelpers.formatDisplayName(
                        name, ext, false, configs.extensionDisplayMode, globalHideExt, false, false
                    )
                    Text(
                        text = shownName,
                        fontSize = 10.sp,
                        maxLines = configs.filenameMaxLines.coerceIn(1, 2),
                        overflow = TextOverflow.Ellipsis,
                        textAlign = align,
                        modifier = Modifier.fillMaxWidth().padding(top = 3.dp)
                    )
                }
                if (configs.gridShowMetadataLine) {
                    val meta = listOfNotNull(
                        if (configs.gridShowSize) sizeStr else null,
                        if (configs.gridShowExtraMeta) data.metaOnly else null,
                        if (configs.gridShowDate) dateLabel else null
                    ).joinToString(" • ")
                    if (meta.isNotEmpty()) {
                        Text(
                            text = meta,
                            fontSize = 8.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = align,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ListPreviewRows(configs: ViewConfigs) {
    val corner = configs.thumbnailCornerStyle.radiusDp.dp
    val vPad = ViewDisplayHelpers.resolveListVerticalSpaceDp(configs.itemSpacing, 4f).dp
    val showDivider = ViewDisplayHelpers.resolveDividerVisible(
        configs.listDividerMode, globalClass.preferencesManager.showFileListDivider
    )
    val dateLabel = if (configs.dateDisplayStyle == DateDisplayStyle.RELATIVE) "2h ago" else "Dec 24, 14:20"
    val globalHideExt = globalClass.preferencesManager.hideFileExtensions

    Column(modifier = Modifier.fillMaxWidth()) {
        val (shownDoc, _) = ViewDisplayHelpers.formatDisplayName(
            "report.pdf", "pdf", false, configs.extensionDisplayMode, globalHideExt, false, false
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = maxOf(vPad, 2.dp)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (configs.listShowIcons) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(corner))
                        .background(MaterialTheme.colorScheme.tertiaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Description, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onTertiaryContainer)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(shownDoc, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (configs.listShowMetadataLine) {
                    val left = listOfNotNull(
                        if (configs.listShowSize) "1.1 MB" else null,
                        if (configs.listShowExtraMeta) "8 pages" else null
                    ).joinToString(" • ")
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(left, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        if (configs.listShowDate) {
                            Text(dateLabel, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
            val rightBadge = ViewDisplayHelpers.formatBadgeText(
                configs.listRightBadge, false, "pdf", ItemBadgeData("PDF • 8p", "PDF", "8p", null), "1.1 MB", dateLabel
            )
            if (rightBadge != null) {
                StyledViewBadge(rightBadge, configs.listBadgeStyle, BadgeSizeStyle.COMPACT, 90, 1)
            }
        }
        if (showDivider) {
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = maxOf(vPad, 2.dp)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (configs.listShowIcons) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(corner))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Folder, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Projects", fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                if (configs.listShowMetadataLine) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            if (configs.listShowFolderCount) "3 folders • 12 files" else "",
                            fontSize = 9.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        if (configs.listShowDate) {
                            Text(dateLabel, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailedPreviewRows(configs: ViewConfigs) {
    val corner = configs.thumbnailCornerStyle.radiusDp.dp
    val vPad = ViewDisplayHelpers.resolveDetailedVerticalPaddingDp(configs.itemSpacing).dp
    val dateLabel = if (configs.dateDisplayStyle == DateDisplayStyle.FULL) "Dec 24, 14:20" else "2h ago"
    val globalHideExt = globalClass.preferencesManager.hideFileExtensions
    val (shownName, _) = ViewDisplayHelpers.formatDisplayName(
        "main.kt", "kt", false, configs.extensionDisplayMode, globalHideExt, false, false
    )
    val snippetLines = configs.detailedTextSnippetLines.coerceIn(1, 3)
    val sampleSnippet = listOf(
        "fun main() {",
        "    println(\"Hello Prism\")",
        "}"
    ).take(snippetLines).joinToString("\n")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = vPad * 0.5f),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (configs.detailedShowPreview) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(corner))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Description, null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(shownName, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = configs.filenameMaxLines.coerceIn(1, 2))
            if (configs.detailedShowTextSnippet) {
                Text(
                    text = sampleSnippet,
                    fontSize = 9.sp,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = snippetLines,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val meta = listOfNotNull(
                    if (configs.detailedShowSize) "14 KB" else null,
                    if (configs.detailedShowExtraMeta) "Kotlin" else null,
                    if (configs.detailedShowDate) dateLabel else null
                ).joinToString(" • ")
                Text(
                    text = meta,
                    fontSize = 8.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                val badge = ViewDisplayHelpers.formatBadgeText(
                    configs.detailedRightBadge, false, "kt", ItemBadgeData("KT", "KT", null, null), "14 KB", dateLabel
                )
                if (badge != null) {
                    StyledViewBadge(badge, configs.detailedBadgeStyle, BadgeSizeStyle.COMPACT, 92, 1)
                }
            }
        }
    }
}
