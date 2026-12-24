package com.techflyers.compose.file.explorer.screen.viewer.latex

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LatexViewerLaunchTokenTest {

    @Test
    fun internalLaunchTokenIsUniqueAndSingleUse() {
        val tokenA = LatexViewerActivity.createInternalLaunchToken()
        val tokenB = LatexViewerActivity.createInternalLaunchToken()
        assertNotEquals(tokenA, tokenB)

        assertTrue(LatexViewerActivity.consumeInternalLaunchToken(tokenA))
        assertFalse(LatexViewerActivity.consumeInternalLaunchToken(tokenA))
        assertTrue(LatexViewerActivity.consumeInternalLaunchToken(tokenB))
        assertFalse(LatexViewerActivity.consumeInternalLaunchToken(tokenB))
    }

    @Test
    fun consumeRejectsNullBlankAndForgedTokens() {
        assertFalse(LatexViewerActivity.consumeInternalLaunchToken(null))
        assertFalse(LatexViewerActivity.consumeInternalLaunchToken(""))
        assertFalse(LatexViewerActivity.consumeInternalLaunchToken("   "))
        assertFalse(LatexViewerActivity.consumeInternalLaunchToken("forged-external-token"))
    }
}
