package com.techflyers.compose.file.explorer.screen.terminal

// Ubuntu 24.04 rootfs archives from Xed-Editor's release CDN (pinned sizes & SHA-256)
private const val ROOTFS_BASE =
    "https://github.com/Xed-Editor/Karbon-PackagesX/releases/download/ubuntu"

data class RootfsSpec(val url: String, val sizeBytes: Long, val sha256: String)

val ROOTFS_ARM = RootfsSpec(
    url = "$ROOTFS_BASE/ubuntu-base-24.04.3-base-armhf.tar.gz",
    sizeBytes = 27_085_424L,
    sha256 = "747909a2f81d816fc6252f076757fcf6bd75a55f848a1c049ee79c0e88c0b9a0"
)
val ROOTFS_ARM64 = RootfsSpec(
    url = "$ROOTFS_BASE/ubuntu-base-24.04.3-base-arm64.tar.gz",
    sizeBytes = 29_865_086L,
    sha256 = "7b2dced6dd56ad5e4a813fa25c8de307b655fdabc6ea9213175a92c48dabb048"
)
val ROOTFS_X64 = RootfsSpec(
    url = "$ROOTFS_BASE/ubuntu-base-24.04.3-base-amd64.tar.gz",
    sizeBytes = 29_983_772L,
    sha256 = "6bc2cde3930ad088b3bb46fa45279e96d25bc3810f209850ecbe4722711874f9"
)

const val TERMINAL_NOTIFICATION_CHANNEL_ID = "prism_terminal_channel"

const val DEFAULT_TERMINAL_EXTRA_KEYS =
    "[\n  [\n    \"ESC\",\n    {\n      \"key\": \"/\",\n      \"popup\": \"\\\\\"\n    },\n    {\n      \"key\": \"-\",\n      \"popup\": \"|\"\n    },\n    \"HOME\",\n    \"UP\",\n    \"END\",\n    \"PGUP\"\n  ],\n  [\n    \"TAB\",\n    \"CTRL\",\n    \"ALT\",\n    \"LEFT\",\n    \"DOWN\",\n    \"RIGHT\",\n    \"PGDN\"\n  ]\n]"
