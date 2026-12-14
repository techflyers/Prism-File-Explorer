package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

import kotlinx.serialization.Serializable

@Serializable
data class RecentOpenWithApps(
    val history: List<RecentOpenWithEntry> = listOf()
)

@Serializable
data class RecentOpenWithEntry(
    val extension: String,
    val packageName: String,
    val className: String,
    val timestamp: Long
)
