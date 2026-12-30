package com.techflyers.compose.file.explorer.screen.main.tab.files.holder

data class StorageDevice(
    val contentHolder: ContentHolder,
    val title: String,
    val totalSize: Long,
    val usedSize: Long,
    val type: Int,
    val subtitle: String? = null,
    val usbVolumeId: String? = null,
    val pendingUsbDeviceKey: String? = null,
    val isReadOnly: Boolean = false,
    val safRootId: String? = null
)