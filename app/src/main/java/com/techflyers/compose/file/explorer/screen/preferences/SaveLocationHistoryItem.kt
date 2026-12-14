package com.techflyers.compose.file.explorer.screen.preferences

import kotlinx.serialization.Serializable

@Serializable
data class SaveLocationHistoryItem(
    val path: String,
    val title: String,
    val isRemote: Boolean = false
)
