package com.techflyers.compose.file.explorer.screen.viewer.audio.model

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioPlayerColorSchemeTest {

    @Test
    fun darkModePastelPrimaryUsesDarkForeground() {
        val scheme = AudioPlayerColorScheme(primary = Color(0xFFD0BCFF))
        assertEquals(Color(0xFF1C1B1F), scheme.onPrimary)
    }

    @Test
    fun darkPrimaryUsesWhiteForeground() {
        val scheme = AudioPlayerColorScheme(primary = Color(0xFF6750A4))
        assertEquals(Color.White, scheme.onPrimary)
    }

    @Test
    fun explicitOnPrimaryOverrideIsRespected() {
        val custom = Color(0xFF381E72)
        val scheme = AudioPlayerColorScheme(primary = Color(0xFFD0BCFF), onPrimaryOverride = custom)
        assertEquals(custom, scheme.onPrimary)
    }
}
