package com.techflyers.prism.plugin.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginContractsTest {

    @Test
    fun sanitizeRelativeFilenameRejectsTraversalAndControlChars() {
        assertEquals("images/fig1.png", PluginServiceKeys.sanitizeRelativeFilename("images/fig1.png"))
        assertEquals("refs.bib", PluginServiceKeys.sanitizeRelativeFilename("refs.bib"))
        assertNull(PluginServiceKeys.sanitizeRelativeFilename("../secret.tex"))
        assertNull(PluginServiceKeys.sanitizeRelativeFilename("a/../b.tex"))
        assertNull(PluginServiceKeys.sanitizeRelativeFilename("/etc/passwd"))
        assertNull(PluginServiceKeys.sanitizeRelativeFilename("C:\\Windows\\win.ini"))
        assertNull(PluginServiceKeys.sanitizeRelativeFilename("bad\u0000.png"))
        assertNull(PluginServiceKeys.sanitizeRelativeFilename("a//b.png"))
    }

    @Test
    fun sanitizeExtensionAndJobName() {
        assertEquals("psd", PluginServiceKeys.sanitizeExtension(".PSD"))
        assertEquals("docx", PluginServiceKeys.sanitizeExtension("../../a.docx"))
        assertEquals("evil", PluginServiceKeys.sanitizeJobName("../../evil.tex"))
        assertEquals("document", PluginServiceKeys.sanitizeJobName(".."))
        assertEquals("paper.final", PluginServiceKeys.sanitizeJobName("paper.final.tex"))
    }

    @Test
    fun allowedTectonicBundleUrlRestrictsSchemeAndLoopbackPath() {
        assertTrue(PluginServiceKeys.isAllowedTectonicBundleUrl("https://relay.fullyjustified.net/default_bundle_v33.tar"))
        assertTrue(PluginServiceKeys.isAllowedTectonicBundleUrl("http://127.0.0.1:47317/default_bundle_v33.tar"))
        assertTrue(PluginServiceKeys.isAllowedTectonicBundleUrl("http://127.0.0.1:1/default_bundle_v33.tar"))
        assertTrue(PluginServiceKeys.isAllowedTectonicBundleUrl("http://127.0.0.1:80/default_bundle_v33.tar"))
        assertTrue(PluginServiceKeys.isAllowedTectonicBundleUrl("http://127.0.0.1:65535/default_bundle_v33.tar"))
        assertFalse(PluginServiceKeys.isAllowedTectonicBundleUrl("http://127.0.0.1:0/default_bundle_v33.tar"))
        assertFalse(PluginServiceKeys.isAllowedTectonicBundleUrl("http://127.0.0.1:0080/default_bundle_v33.tar"))
        assertFalse(PluginServiceKeys.isAllowedTectonicBundleUrl("http://127.0.0.1:65536/default_bundle_v33.tar"))
        assertFalse(PluginServiceKeys.isAllowedTectonicBundleUrl("http://127.0.0.1:99999/default_bundle_v33.tar"))
        assertFalse(PluginServiceKeys.isAllowedTectonicBundleUrl("http://127.0.0.1:47317/other"))
        assertFalse(PluginServiceKeys.isAllowedTectonicBundleUrl("http://example.com/bundle.tar"))
        assertFalse(PluginServiceKeys.isAllowedTectonicBundleUrl("file:///etc/passwd"))
        assertFalse(PluginServiceKeys.isAllowedTectonicBundleUrl(null))
    }

    @Test
    fun vlcContractStateConstantsAreDistinctAndKeysNonBlank() {
        val states = listOf(
            PluginVlcContract.STATE_IDLE,
            PluginVlcContract.STATE_OPENING,
            PluginVlcContract.STATE_PLAYING,
            PluginVlcContract.STATE_PAUSED,
            PluginVlcContract.STATE_BUFFERING,
            PluginVlcContract.STATE_STOPPED,
            PluginVlcContract.STATE_ENDED,
            PluginVlcContract.STATE_ERROR
        )
        assertEquals(states.size, states.toSet().size)
        assertEquals("com.techflyers.prism.plugin.action.VLC_PLAYBACK", PluginVlcContract.ACTION_VLC_PLAYBACK)
        assertEquals("com.techflyers.prism.action.PLAY_MEDIA", PluginVlcContract.ACTION_PLAY_MEDIA)
        assertTrue(PluginVlcContract.KEY_META_TITLE.isNotBlank())
        assertTrue(PluginVlcContract.KEY_META_ARTIST.isNotBlank())
        assertTrue(PluginVlcContract.KEY_META_ALBUM.isNotBlank())
        assertTrue(PluginVlcContract.KEY_META_DURATION_MS.isNotBlank())
        assertTrue(PluginVlcContract.KEY_AUDIO_TRACKS.isNotBlank())
        assertTrue(PluginVlcContract.KEY_SPU_TRACKS.isNotBlank())
    }

    @Test
    fun xmlEscapeAttrNeutralizesSpecialChars() {
        assertEquals("&amp;&quot;&apos;&lt;&gt;/x", PluginServiceKeys.xmlEscapeAttr("&\"'<>/x"))
    }
}
