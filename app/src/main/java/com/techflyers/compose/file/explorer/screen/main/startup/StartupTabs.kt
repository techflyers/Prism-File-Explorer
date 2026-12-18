package com.techflyers.compose.file.explorer.screen.main.startup

import com.techflyers.compose.file.explorer.common.emptyString
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.util.UUID

enum class PlusButtonOverride {
    DEFAULT, // First startup tab in order
    HOME,
    APPS,
    FILES,
    RECENT,
    CUSTOM_FOLDER
}

@Serializable
data class StartupTabs(
    val tabs: List<StartupTab>,
    // Nullable for backward compatibility with legacy JSON that may contain null.
    val plusButtonOverride: PlusButtonOverride? = PlusButtonOverride.DEFAULT,
    val plusButtonCustomPath: String = emptyString,
    val selectedTabIndex: Int = 0
) {
    companion object {
        fun default() = StartupTabs(arrayListOf(StartupTab(StartupTabType.HOME)))
    }
}

@Serializable
data class StartupTab(
    val type: StartupTabType,
    val extra: String = emptyString,
    @Serializable(with = UUIDSerializer::class)
    var id: UUID = UUID.randomUUID(),
    val isPinned: Boolean = false
)

enum class StartupTabType {
    HOME,
    APPS,
    FILES,
    RECENT
}

// Same plain-string form Gson used for UUID.
object UUIDSerializer : KSerializer<UUID> {
    override val descriptor = PrimitiveSerialDescriptor("java.util.UUID", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: UUID) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): UUID = UUID.fromString(decoder.decodeString())
}
