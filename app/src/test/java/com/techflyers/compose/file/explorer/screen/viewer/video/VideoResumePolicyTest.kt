package com.techflyers.compose.file.explorer.screen.viewer.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoResumePolicyTest {

    @Test
    fun shouldSavePosition_supportsShortClipsAndBounds() {
        // Too short (< 10s)
        assertFalse(VideoResumePolicy.shouldSavePosition(durationMs = 9_999L, positionMs = 5_000L))
        // 30s clip: buffer is max(2s, 3s) = 3s
        assertFalse(VideoResumePolicy.shouldSavePosition(durationMs = 30_000L, positionMs = 2_999L))
        assertTrue(VideoResumePolicy.shouldSavePosition(durationMs = 30_000L, positionMs = 3_000L))
        assertTrue(VideoResumePolicy.shouldSavePosition(durationMs = 30_000L, positionMs = 27_000L))
        assertFalse(VideoResumePolicy.shouldSavePosition(durationMs = 30_000L, positionMs = 27_001L))
        // Long video (10m): end buffer capped at 10s
        assertTrue(VideoResumePolicy.shouldSavePosition(durationMs = 600_000L, positionMs = 590_000L))
        assertFalse(VideoResumePolicy.shouldSavePosition(durationMs = 600_000L, positionMs = 590_001L))
    }

    @Test
    fun canonicalKey_unifiesFileAndContentUrisForSamePath() {
        val fileKey = VideoResumePolicy.canonicalKey(
            rawUriString = "file:///storage/emulated/0/Movies/sample.mp4",
            resolvedFilePath = "/storage/emulated/0/Movies/sample.mp4"
        )
        val contentKey = VideoResumePolicy.canonicalKey(
            rawUriString = "content://com.techflyers.compose.file.explorer.provider/storage_root/storage/emulated/0/Movies/sample.mp4",
            resolvedFilePath = "/storage/emulated/0/Movies/sample.mp4"
        )
        assertEquals(fileKey, contentKey)
        assertEquals(
            "content://other.provider/video/1",
            VideoResumePolicy.canonicalKey("content://other.provider/video/1", null)
        )
    }

    @Test
    fun resolveSwitchPosition_keepsNullWhenNoActivePosition() {
        assertNull(VideoResumePolicy.resolveSwitchPosition(explicitPreserveMs = null, activePositionMs = 0L))
        assertNull(VideoResumePolicy.resolveSwitchPosition(explicitPreserveMs = null, activePositionMs = null))
        assertEquals(42_000L, VideoResumePolicy.resolveSwitchPosition(explicitPreserveMs = null, activePositionMs = 42_000L))
        assertEquals(0L, VideoResumePolicy.resolveSwitchPosition(explicitPreserveMs = 0L, activePositionMs = 42_000L))
    }
}
