package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

import com.techflyers.compose.file.explorer.App.Companion.globalClass
import kotlinx.serialization.Serializable

@Serializable
enum class BadgeContent(val label: String) {
    NONE("Hidden"),
    EXT_AND_META("Ext • Info"),
    EXT_ONLY("Ext"),
    META_ONLY("Info"),
    VERSION("APK version"),
    SIZE("Size"),
    DATE("Date"),
    FOLDER_COUNT("Items")
}

@Serializable
enum class ApkVersionStyle(val label: String) {
    NAME("v1.2"),
    CODE("#12"),
    BOTH("v1.2 (12)")
}

@Serializable
enum class GalleryFilenamePosition(val label: String) {
    OVERLAY_BOTTOM("Overlay"),
    BELOW("Below"),
    HIDDEN("Hidden")
}

@Serializable
enum class GalleryNameVisibility(val label: String) {
    SHOW_ALL("Show all"),
    HIDE_MEDIA("Hide media"),
    HIDE_FOLDERS("Hide folders"),
    HIDE_FILES("Hide files"),
    HIDE_ALL("Hide all")
}

@Serializable
enum class GridNameVisibility(val label: String) {
    SHOW_ALL("Show all"),
    HIDE_MEDIA("Hide media"),
    HIDE_ALL("Hide all")
}

@Serializable
enum class TileAspectRatio(val label: String, val ratio: Float) {
    SQUARE("1:1", 1f),
    PORTRAIT_4_5("4:5", 4f / 5f),
    PORTRAIT_3_4("3:4", 3f / 4f),
    LANDSCAPE_4_3("4:3", 4f / 3f),
    LANDSCAPE_16_9("16:9", 16f / 9f)
}

@Serializable
enum class ItemSpacing(val label: String) {
    NONE("None"),
    COMPACT("Compact"),
    NORMAL("Normal"),
    COMFORTABLE("Relaxed")
}

@Serializable
enum class ThumbnailCornerStyle(val label: String, val radiusDp: Float) {
    SQUARE("Square", 0f),
    SMALL("Subtle", 4f),
    MEDIUM("Rounded", 8f),
    LARGE("Soft", 14f)
}

@Serializable
enum class FilenameTextAlignment(val label: String) {
    AUTO("Auto"),
    START("Left"),
    CENTER("Center")
}

@Serializable
enum class DateDisplayStyle(val label: String) {
    MODE_DEFAULT("Auto"),
    RELATIVE("Relative"),
    FULL("Full date")
}

@Serializable
enum class BadgeSizeStyle(val label: String) {
    COMPACT("Compact"),
    NORMAL("Normal"),
    LARGE("Large")
}

@Serializable
enum class GalleryBadgeOverlayStyle(val label: String) {
    DARK_PILL("Dark pill"),
    LIGHT_PILL("Theme pill"),
    TRANSLUCENT("Soft tint"),
    TEXT_ONLY("Text only")
}

@Serializable
enum class GalleryFilenameBackdrop(val label: String) {
    SCRIM_SOLID("Solid bar"),
    GRADIENT("Gradient"),
    NONE("Clear")
}

@Serializable
enum class ExtensionDisplayMode(val label: String) {
    AUTO("Auto"),
    SHOW("Show"),
    HIDE("Hide")
}

@Serializable
enum class BadgeVisibilityRule(val label: String) {
    AUTO("Auto"),
    ALWAYS("Always"),
    FILES_ONLY("Files only")
}

@Serializable
enum class DividerMode(val label: String) {
    AUTO("Auto"),
    SHOW("Show"),
    HIDE("Hide")
}

@Serializable
data class ViewConfigs(
    val viewType: ViewType = ViewType.LIST,
    val columnCount: Int = 1,
    val listColumnCount: Int = 1,
    val detailedColumnCount: Int = 1,
    val gridColumnCount: Int = 4,
    val galleryColumnCount: Int = 3,
    val cropThumbnails: Boolean = false,
    val galleryMode: Boolean = false,
    val hideMediaNames: Boolean = false,
    val itemSize: Int = globalClass.preferencesManager.itemSize,
    val filenameMaxLines: Int = globalClass.preferencesManager.filenameMaxLines,

    // Shared display customizations
    val thumbnailCornerStyle: ThumbnailCornerStyle = ThumbnailCornerStyle.SMALL,
    val itemSpacing: ItemSpacing = ItemSpacing.NORMAL,
    val extensionDisplayMode: ExtensionDisplayMode = ExtensionDisplayMode.AUTO,
    val filenameAlignment: FilenameTextAlignment = FilenameTextAlignment.AUTO,
    val dateDisplayStyle: DateDisplayStyle = DateDisplayStyle.MODE_DEFAULT,
    val showPinIndicator: Boolean = true,
    val showHiddenIndicator: Boolean = true,
    val showLockAndSymlinkBadges: Boolean = true,
    val showSourceFolderBadges: Boolean = true,
    val showSizeTint: Boolean = true,

    // Gallery mode customizations
    val galleryTopLeftBadge: BadgeContent = BadgeContent.EXT_AND_META,
    val galleryTopRightBadge: BadgeContent = BadgeContent.SIZE,
    val galleryBottomLeftBadge: BadgeContent = BadgeContent.NONE,
    val galleryBottomRightBadge: BadgeContent = BadgeContent.NONE,
    val galleryBadgeVisibilityRule: BadgeVisibilityRule = BadgeVisibilityRule.AUTO,
    val galleryBadgeStyle: GalleryBadgeOverlayStyle = GalleryBadgeOverlayStyle.DARK_PILL,
    val galleryBadgeSize: BadgeSizeStyle = BadgeSizeStyle.NORMAL,
    val galleryBadgeOpacityPercent: Int = 62,
    val galleryStripExtWhenBadged: Boolean = true,
    val galleryShowMediaTypeIndicator: Boolean = false,
    val galleryIconSizePercent: Int = 44,
    val apkVersionStyle: ApkVersionStyle = ApkVersionStyle.NAME,
    val galleryNameVisibility: GalleryNameVisibility = GalleryNameVisibility.SHOW_ALL,
    val galleryFilenamePosition: GalleryFilenamePosition = GalleryFilenamePosition.OVERLAY_BOTTOM,
    val galleryFilenameBackdrop: GalleryFilenameBackdrop = GalleryFilenameBackdrop.SCRIM_SOLID,
    val galleryFilenameOpacityPercent: Int = 60,
    val galleryShowSizeWithName: Boolean = false,
    val galleryShowDateWithName: Boolean = false,
    val galleryShowFolderCount: Boolean = true,
    val galleryAspectRatio: TileAspectRatio = TileAspectRatio.SQUARE,
    val galleryShowSelectionRing: Boolean = true,

    // Grid mode customizations
    val gridAspectRatio: TileAspectRatio = TileAspectRatio.SQUARE,
    val gridCornerBadgeTopLeft: BadgeContent = BadgeContent.NONE,
    val gridCornerBadgeTopRight: BadgeContent = BadgeContent.NONE,
    val gridBadgeStyle: GalleryBadgeOverlayStyle = GalleryBadgeOverlayStyle.DARK_PILL,
    val gridBadgeSize: BadgeSizeStyle = BadgeSizeStyle.COMPACT,
    val gridBadgeOpacityPercent: Int = 62,
    val gridNameVisibility: GridNameVisibility = GridNameVisibility.SHOW_ALL,
    val gridShowMetadataLine: Boolean = true,
    val gridShowSize: Boolean = true,
    val gridShowDate: Boolean = false,
    val gridShowFolderCount: Boolean = true,
    val gridShowExtraMeta: Boolean = true,

    // List mode customizations
    val listShowIcons: Boolean = true,
    val listShowMetadataLine: Boolean = true,
    val listShowSize: Boolean = true,
    val listShowDate: Boolean = true,
    val listShowFolderCount: Boolean = true,
    val listShowExtraMeta: Boolean = true,
    val listRightBadge: BadgeContent = BadgeContent.NONE,
    val listBadgeStyle: GalleryBadgeOverlayStyle = GalleryBadgeOverlayStyle.LIGHT_PILL,
    val listDividerMode: DividerMode = DividerMode.AUTO,

    // Detailed mode customizations
    val detailedShowPreview: Boolean = true,
    val detailedShowTextSnippet: Boolean = true,
    val detailedTextSnippetLines: Int = 1,
    val detailedRightBadge: BadgeContent = BadgeContent.EXT_AND_META,
    val detailedBadgeStyle: GalleryBadgeOverlayStyle = GalleryBadgeOverlayStyle.LIGHT_PILL,
    val detailedShowSize: Boolean = true,
    val detailedShowDate: Boolean = true,
    val detailedShowFolderCount: Boolean = true,
    val detailedShowExtraMeta: Boolean = false,
    val detailedDividerMode: DividerMode = DividerMode.AUTO
) {
    fun effectiveViewType(): ViewType =
        if (viewType == ViewType.GRID && galleryMode) ViewType.GALLERY else viewType

    fun effectiveColumnCount(): Int = when (effectiveViewType()) {
        ViewType.LIST -> listColumnCount.coerceIn(1, 5)
        ViewType.DETAILED -> detailedColumnCount.coerceIn(1, 3)
        ViewType.GRID -> gridColumnCount.coerceIn(1, 8)
        ViewType.GALLERY -> galleryColumnCount.coerceIn(1, 8)
    }

    fun effectiveGalleryNameVisibility(): GalleryNameVisibility =
        if (galleryNameVisibility == GalleryNameVisibility.SHOW_ALL && hideMediaNames) {
            GalleryNameVisibility.HIDE_MEDIA
        } else {
            galleryNameVisibility
        }

    fun isGallery(): Boolean = effectiveViewType() == ViewType.GALLERY

    fun isGridOrGallery(): Boolean = effectiveViewType().let {
        it == ViewType.GRID || it == ViewType.GALLERY
    }

    fun withViewType(newType: ViewType): ViewConfigs {
        val nextCols = when (newType) {
            ViewType.LIST -> listColumnCount.coerceIn(1, 5)
            ViewType.DETAILED -> detailedColumnCount.coerceIn(1, 3)
            ViewType.GRID -> gridColumnCount.coerceIn(1, 8)
            ViewType.GALLERY -> galleryColumnCount.coerceIn(1, 8)
        }
        return copy(
            viewType = newType,
            galleryMode = newType == ViewType.GALLERY,
            columnCount = nextCols
        )
    }

    fun withColumnCountForCurrentMode(newCount: Int): ViewConfigs = when (effectiveViewType()) {
        ViewType.LIST -> newCount.coerceIn(1, 5).let { copy(listColumnCount = it, columnCount = it) }
        ViewType.DETAILED -> newCount.coerceIn(1, 3).let { copy(detailedColumnCount = it, columnCount = it) }
        ViewType.GRID -> newCount.coerceIn(1, 8).let { copy(gridColumnCount = it, columnCount = it) }
        ViewType.GALLERY -> newCount.coerceIn(1, 8).let { copy(galleryColumnCount = it, columnCount = it, galleryMode = true) }
    }

    fun resetCustomizationsFor(mode: ViewType): ViewConfigs = when (mode) {
        ViewType.GALLERY -> copy(
            hideMediaNames = false,
            galleryTopLeftBadge = BadgeContent.EXT_AND_META,
            galleryTopRightBadge = BadgeContent.SIZE,
            galleryBottomLeftBadge = BadgeContent.NONE,
            galleryBottomRightBadge = BadgeContent.NONE,
            galleryBadgeVisibilityRule = BadgeVisibilityRule.AUTO,
            galleryBadgeStyle = GalleryBadgeOverlayStyle.DARK_PILL,
            galleryBadgeSize = BadgeSizeStyle.NORMAL,
            galleryBadgeOpacityPercent = 62,
            galleryStripExtWhenBadged = true,
            galleryShowMediaTypeIndicator = false,
            galleryIconSizePercent = 44,
            apkVersionStyle = ApkVersionStyle.NAME,
            galleryNameVisibility = GalleryNameVisibility.SHOW_ALL,
            galleryFilenamePosition = GalleryFilenamePosition.OVERLAY_BOTTOM,
            galleryFilenameBackdrop = GalleryFilenameBackdrop.SCRIM_SOLID,
            galleryFilenameOpacityPercent = 60,
            galleryShowSizeWithName = false,
            galleryShowDateWithName = false,
            galleryShowFolderCount = true,
            galleryAspectRatio = TileAspectRatio.SQUARE,
            galleryShowSelectionRing = true
        )
        ViewType.GRID -> copy(
            gridAspectRatio = TileAspectRatio.SQUARE,
            gridCornerBadgeTopLeft = BadgeContent.NONE,
            gridCornerBadgeTopRight = BadgeContent.NONE,
            gridBadgeStyle = GalleryBadgeOverlayStyle.DARK_PILL,
            gridBadgeSize = BadgeSizeStyle.COMPACT,
            gridBadgeOpacityPercent = 62,
            gridNameVisibility = GridNameVisibility.SHOW_ALL,
            gridShowMetadataLine = true,
            gridShowSize = true,
            gridShowDate = false,
            gridShowFolderCount = true,
            gridShowExtraMeta = true
        )
        ViewType.LIST -> copy(
            listShowIcons = true,
            listShowMetadataLine = true,
            listShowSize = true,
            listShowDate = true,
            listShowFolderCount = true,
            listShowExtraMeta = true,
            listRightBadge = BadgeContent.NONE,
            listBadgeStyle = GalleryBadgeOverlayStyle.LIGHT_PILL,
            listDividerMode = DividerMode.AUTO
        )
        ViewType.DETAILED -> copy(
            detailedShowPreview = true,
            detailedShowTextSnippet = true,
            detailedTextSnippetLines = 1,
            detailedRightBadge = BadgeContent.EXT_AND_META,
            detailedBadgeStyle = GalleryBadgeOverlayStyle.LIGHT_PILL,
            detailedShowSize = true,
            detailedShowDate = true,
            detailedShowFolderCount = true,
            detailedShowExtraMeta = false,
            detailedDividerMode = DividerMode.AUTO
        )
    }

    companion object {
        fun defaults(itemSize: Int, filenameMaxLines: Int = 1): ViewConfigs = ViewConfigs(
            viewType = ViewType.LIST,
            columnCount = 1,
            listColumnCount = 1,
            detailedColumnCount = 1,
            gridColumnCount = 4,
            galleryColumnCount = 3,
            cropThumbnails = false,
            galleryMode = false,
            hideMediaNames = false,
            itemSize = itemSize,
            filenameMaxLines = filenameMaxLines
        )
    }
}
