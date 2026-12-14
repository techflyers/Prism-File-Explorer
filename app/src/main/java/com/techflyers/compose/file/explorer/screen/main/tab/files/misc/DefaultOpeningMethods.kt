package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

import kotlinx.serialization.Serializable

@Serializable
data class DefaultOpeningMethods(
    val openingMethods: List<OpeningMethod> = listOf()
)

@Serializable
data class OpeningMethod(
    val extension: String,
    val packageName: String,
    val className: String
)