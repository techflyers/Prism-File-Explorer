package com.techflyers.compose.file.explorer.screen.preferences.constant

enum class ImageDecoderMode {
    AUTO,
    MAGICK,
    BUILTIN;

    companion object {
        fun fromOrdinal(ordinal: Int): ImageDecoderMode {
            return entries.getOrElse(ordinal) { AUTO }
        }
    }
}
