package com.techflyers.compose.file.explorer.screen.main.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class GithubReleaseAsset(
    @SerialName("name")
    val name: String,
    @SerialName("browser_download_url")
    val browserDownloadUrl: String
)

@Serializable
data class GithubRelease(
    @SerialName("html_url")
    val htmlUrl: String,
    @SerialName("tag_name")
    val tagName: String,
    @SerialName("body")
    val body: String = "",
    // Kept as the raw ISO-8601 string; nothing reads it as a date.
    @SerialName("published_at")
    val publishedAt: String = "",
    @SerialName("assets")
    val assets: List<GithubReleaseAsset> = emptyList()
)
