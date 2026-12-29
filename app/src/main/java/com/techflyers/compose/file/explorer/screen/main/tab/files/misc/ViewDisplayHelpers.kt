package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

import androidx.compose.ui.text.style.TextAlign
import java.util.Locale

data class ItemBadgeData(
    val extAndMeta: String? = null,
    val extOnly: String? = null,
    val metaOnly: String? = null,
    val folderCount: String? = null,
    val apkVersionName: String? = null,
    val apkVersionCode: String? = null
)

object ViewDisplayHelpers {

    fun shouldShowBadge(
        rule: BadgeVisibilityRule,
        tileWidthDp: Float,
        isFolder: Boolean
    ): Boolean = when (rule) {
        BadgeVisibilityRule.AUTO -> GalleryBadgeMetadata.shouldShowGallerySplitBadges(tileWidthDp)
        BadgeVisibilityRule.ALWAYS -> true
        BadgeVisibilityRule.FILES_ONLY -> !isFolder
    }

    fun badgeShowsExtension(content: BadgeContent): Boolean =
        content == BadgeContent.EXT_AND_META || content == BadgeContent.EXT_ONLY

    fun badgeNeedsAsyncMetadata(content: BadgeContent): Boolean =
        content == BadgeContent.EXT_AND_META ||
            content == BadgeContent.META_ONLY ||
            content == BadgeContent.VERSION ||
            content == BadgeContent.FOLDER_COUNT

    fun formatApkVersion(
        versionName: String?,
        versionCode: String?,
        style: ApkVersionStyle = ApkVersionStyle.NAME
    ): String? {
        val rawName = versionName?.trim()?.takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
        val normalizedName = rawName?.let {
            if (it.startsWith("v", ignoreCase = true)) it else "v$it"
        }
        val cleanCode = versionCode?.trim()?.takeIf { it.isNotEmpty() && it != "0" }
        return when (style) {
            ApkVersionStyle.NAME -> normalizedName ?: cleanCode?.let { "#$it" }
            ApkVersionStyle.CODE -> cleanCode?.let { "#$it" } ?: normalizedName
            ApkVersionStyle.BOTH -> when {
                normalizedName != null && cleanCode != null -> "$normalizedName ($cleanCode)"
                normalizedName != null -> normalizedName
                cleanCode != null -> "#$cleanCode"
                else -> null
            }
        }
    }

    fun formatBadgeText(
        content: BadgeContent,
        isFolder: Boolean,
        extension: String,
        badgeData: ItemBadgeData?,
        sizeText: String?,
        dateText: String?,
        showFolderCount: Boolean = true,
        apkVersionStyle: ApkVersionStyle = ApkVersionStyle.NAME
    ): String? {
        if (content == BadgeContent.NONE) return null
        val cleanExt = extension.trim().uppercase(Locale.ROOT).takeIf { it.isNotEmpty() }
        val folderCountRaw = badgeData?.folderCount?.trim()?.takeIf { it.isNotEmpty() && showFolderCount }
        val formattedApkVersion = if (!isFolder) {
            formatApkVersion(badgeData?.apkVersionName, badgeData?.apkVersionCode, apkVersionStyle)
        } else null
        return when (content) {
            BadgeContent.NONE -> null
            BadgeContent.EXT_AND_META -> {
                if (isFolder) folderCountRaw
                else if (formattedApkVersion != null) {
                    GalleryBadgeMetadata.formatGalleryTopLeftBadge(cleanExt.orEmpty(), formattedApkVersion)
                } else {
                    badgeData?.extAndMeta?.takeIf { it.isNotBlank() } ?: cleanExt
                }
            }
            BadgeContent.EXT_ONLY -> {
                if (isFolder) null
                else badgeData?.extOnly?.takeIf { it.isNotBlank() } ?: cleanExt
            }
            BadgeContent.META_ONLY -> {
                if (isFolder) folderCountRaw
                else formattedApkVersion ?: badgeData?.metaOnly?.takeIf { it.isNotBlank() }
            }
            BadgeContent.VERSION -> formattedApkVersion
            BadgeContent.SIZE -> {
                if (isFolder) folderCountRaw
                else sizeText?.takeIf { it.isNotBlank() }
            }
            BadgeContent.DATE -> dateText?.takeIf { it.isNotBlank() }
            BadgeContent.FOLDER_COUNT -> {
                if (isFolder) folderCountRaw else null
            }
        }
    }

    fun formatDisplayName(
        displayName: String,
        extension: String,
        isFolder: Boolean,
        extMode: ExtensionDisplayMode,
        globalHideExt: Boolean,
        stripWhenBadged: Boolean,
        visibleBadgesShowExt: Boolean
    ): Pair<String, Boolean> {
        if (isFolder || extension.isBlank()) return displayName to true
        val shouldHideExt = when (extMode) {
            ExtensionDisplayMode.HIDE -> true
            ExtensionDisplayMode.SHOW -> stripWhenBadged && visibleBadgesShowExt
            ExtensionDisplayMode.AUTO -> globalHideExt || (stripWhenBadged && visibleBadgesShowExt)
        }
        return if (shouldHideExt) {
            val stripped = GalleryBadgeMetadata.stripExtensionForGalleryBadge(
                displayName = displayName,
                extension = extension,
                isFolder = false,
                badgeShowsExtension = true
            )
            stripped to (stripped != displayName)
        } else {
            displayName to false
        }
    }

    fun shouldShowGalleryName(
        visibility: GalleryNameVisibility,
        position: GalleryFilenamePosition,
        isFolder: Boolean,
        isMedia: Boolean
    ): Boolean {
        if (position == GalleryFilenamePosition.HIDDEN) return false
        return when (visibility) {
            GalleryNameVisibility.SHOW_ALL -> true
            GalleryNameVisibility.HIDE_MEDIA -> isFolder || !isMedia
            GalleryNameVisibility.HIDE_FOLDERS -> !isFolder
            GalleryNameVisibility.HIDE_FILES -> isFolder
            GalleryNameVisibility.HIDE_ALL -> false
        }
    }

    fun shouldShowGridName(
        visibility: GridNameVisibility,
        isMedia: Boolean
    ): Boolean = when (visibility) {
        GridNameVisibility.SHOW_ALL -> true
        GridNameVisibility.HIDE_MEDIA -> !isMedia
        GridNameVisibility.HIDE_ALL -> false
    }

    fun resolveTextAlign(alignment: FilenameTextAlignment, modeDefault: TextAlign): TextAlign = when (alignment) {
        FilenameTextAlignment.AUTO -> modeDefault
        FilenameTextAlignment.START -> TextAlign.Start
        FilenameTextAlignment.CENTER -> TextAlign.Center
    }

    fun resolveDividerVisible(mode: DividerMode, globalShowDivider: Boolean): Boolean = when (mode) {
        DividerMode.AUTO -> globalShowDivider
        DividerMode.SHOW -> true
        DividerMode.HIDE -> false
    }

    fun resolveGalleryGapDp(spacing: ItemSpacing): Float = when (spacing) {
        ItemSpacing.NONE -> 0f
        ItemSpacing.COMPACT -> 1f
        ItemSpacing.NORMAL -> 1f
        ItemSpacing.COMFORTABLE -> 4f
    }

    fun resolveGridPaddingDp(spacing: ItemSpacing): Float = when (spacing) {
        ItemSpacing.NONE -> 1f
        ItemSpacing.COMPACT -> 3f
        ItemSpacing.NORMAL -> 6f
        ItemSpacing.COMFORTABLE -> 10f
    }

    fun resolveListVerticalSpaceDp(spacing: ItemSpacing, baseSpaceDp: Float): Float = when (spacing) {
        ItemSpacing.NONE -> 0f
        ItemSpacing.COMPACT -> (baseSpaceDp * 0.5f).coerceAtLeast(1f)
        ItemSpacing.NORMAL -> baseSpaceDp
        ItemSpacing.COMFORTABLE -> baseSpaceDp + 6f
    }

    fun resolveDetailedVerticalPaddingDp(spacing: ItemSpacing): Float = when (spacing) {
        ItemSpacing.NONE -> 3f
        ItemSpacing.COMPACT -> 5f
        ItemSpacing.NORMAL -> 6f
        ItemSpacing.COMFORTABLE -> 12f
    }

    fun resolveDateText(
        timestampMs: Long,
        style: DateDisplayStyle,
        modeDefaultRelative: Boolean,
        formatRelative: (Long) -> String,
        formatFull: (Long) -> String
    ): String {
        if (timestampMs <= 0L) return ""
        return when (style) {
            DateDisplayStyle.RELATIVE -> formatRelative(timestampMs)
            DateDisplayStyle.FULL -> formatFull(timestampMs)
            DateDisplayStyle.MODE_DEFAULT -> {
                if (modeDefaultRelative) formatRelative(timestampMs) else formatFull(timestampMs)
            }
        }
    }

    fun filterFileDetailsLeft(
        rawLeft: String,
        isFolder: Boolean,
        sizeText: String?,
        showSize: Boolean,
        showFolderCount: Boolean,
        showExtraMeta: Boolean
    ): String {
        val clean = rawLeft.trim()
        if (isFolder) {
            return if (showFolderCount) clean else ""
        }
        if (clean.isEmpty()) {
            return if (showSize && !sizeText.isNullOrBlank()) sizeText else ""
        }
        if (showSize && showExtraMeta) return clean
        val normalizedSize = sizeText?.trim().orEmpty()
        val parts = clean.split(" • ").map { it.trim() }.filter { it.isNotEmpty() }
        val filtered = parts.filter { part ->
            val isSizePart = normalizedSize.isNotEmpty() && part.equals(normalizedSize, ignoreCase = true)
            if (isSizePart) showSize else showExtraMeta
        }
        return filtered.joinToString(" • ")
    }

    fun badgeFontSizeSp(sizeStyle: BadgeSizeStyle, effectiveCols: Int): Float {
        val dense = effectiveCols >= 5
        return when (sizeStyle) {
            BadgeSizeStyle.COMPACT -> if (dense) 7f else 8.5f
            BadgeSizeStyle.NORMAL -> if (dense) 8f else 10f
            BadgeSizeStyle.LARGE -> if (dense) 9.5f else 11.5f
        }
    }

    fun badgeHorizontalPaddingDp(sizeStyle: BadgeSizeStyle): Float = when (sizeStyle) {
        BadgeSizeStyle.COMPACT -> 4f
        BadgeSizeStyle.NORMAL -> 5f
        BadgeSizeStyle.LARGE -> 7f
    }

    fun badgeVerticalPaddingDp(sizeStyle: BadgeSizeStyle): Float = when (sizeStyle) {
        BadgeSizeStyle.COMPACT -> 1f
        BadgeSizeStyle.NORMAL -> 2f
        BadgeSizeStyle.LARGE -> 3f
    }

    fun needsGalleryBadgeFetch(configs: ViewConfigs, isFolder: Boolean): Boolean {
        val slots = listOf(
            configs.galleryTopLeftBadge,
            configs.galleryTopRightBadge,
            configs.galleryBottomLeftBadge,
            configs.galleryBottomRightBadge
        )
        if (slots.any { badgeNeedsAsyncMetadata(it) }) return true
        return isFolder && configs.galleryShowFolderCount &&
            (configs.galleryShowSizeWithName || slots.any { it == BadgeContent.SIZE })
    }

    fun needsGridBadgeFetch(configs: ViewConfigs): Boolean =
        badgeNeedsAsyncMetadata(configs.gridCornerBadgeTopLeft) ||
            badgeNeedsAsyncMetadata(configs.gridCornerBadgeTopRight)
}
