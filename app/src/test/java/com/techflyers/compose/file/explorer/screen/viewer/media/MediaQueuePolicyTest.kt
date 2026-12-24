package com.techflyers.compose.file.explorer.screen.viewer.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaQueuePolicyTest {

    @Test
    fun autoLaunch_disabledByDefaultAndRespectsSuppressOnce() {
        assertFalse(MediaQueueManager.shouldAutoLaunchFromQueue(autoplayEnabled = false, suppressOnce = false))
        assertFalse(MediaQueueManager.shouldAutoLaunchFromQueue(autoplayEnabled = false, suppressOnce = true))
        assertFalse(MediaQueueManager.shouldAutoLaunchFromQueue(autoplayEnabled = true, suppressOnce = true))
        assertTrue(MediaQueueManager.shouldAutoLaunchFromQueue(autoplayEnabled = true, suppressOnce = false))
    }

    @Test
    fun pauseAtEndOfQueueItem_pausesOnlyForMultiItemQueueWithoutAutoplay() {
        assertTrue(MediaQueueManager.shouldPauseAtEndOfQueueItem(isFromMediaQueue = true, queueSize = 3, autoplayEnabled = false))
        assertFalse(MediaQueueManager.shouldPauseAtEndOfQueueItem(isFromMediaQueue = true, queueSize = 3, autoplayEnabled = true))
        assertFalse(MediaQueueManager.shouldPauseAtEndOfQueueItem(isFromMediaQueue = true, queueSize = 1, autoplayEnabled = false))
        assertFalse(MediaQueueManager.shouldPauseAtEndOfQueueItem(isFromMediaQueue = false, queueSize = 5, autoplayEnabled = false))
    }

    @Test
    fun returnToQueueActivity_returnsOnlyWhenDirectMultiItemQueueLaunch() {
        assertTrue(MediaQueueManager.shouldReturnToQueueActivity(hasQueueSession = true, queueSize = 2, openedFromQueueViewer = false))
        assertFalse(MediaQueueManager.shouldReturnToQueueActivity(hasQueueSession = true, queueSize = 2, openedFromQueueViewer = true))
        assertFalse(MediaQueueManager.shouldReturnToQueueActivity(hasQueueSession = true, queueSize = 1, openedFromQueueViewer = false))
        assertFalse(MediaQueueManager.shouldReturnToQueueActivity(hasQueueSession = false, queueSize = 4, openedFromQueueViewer = false))
    }

    @Test
    fun finishToExistingQueueViewer_onlyWhenSteppingToImageOpenedFromQueue() {
        assertTrue(MediaQueueManager.shouldFinishToExistingQueueViewer(MediaKind.IMAGE, openedFromQueueViewer = true))
        assertFalse(MediaQueueManager.shouldFinishToExistingQueueViewer(MediaKind.IMAGE, openedFromQueueViewer = false))
        assertFalse(MediaQueueManager.shouldFinishToExistingQueueViewer(MediaKind.VIDEO, openedFromQueueViewer = true))
        assertFalse(MediaQueueManager.shouldFinishToExistingQueueViewer(MediaKind.AUDIO, openedFromQueueViewer = true))
    }
}
