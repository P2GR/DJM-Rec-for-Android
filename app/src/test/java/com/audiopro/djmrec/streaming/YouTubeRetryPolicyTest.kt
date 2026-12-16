package com.audiopro.djmrec.streaming
import org.junit.Assert.*
import org.junit.Test

class YouTubeRetryPolicyTest {
    @Test fun preparationFailureRetainsDraftButUserStopAndStartedBroadcastFinish() {
        assertTrue(retainPlannedYouTubeBroadcast(LiveStreamStatus.ERROR, false))
        assertFalse(retainPlannedYouTubeBroadcast(LiveStreamStatus.ERROR, true))
        assertFalse(retainPlannedYouTubeBroadcast(LiveStreamStatus.IDLE, false))
    }

    @Test fun failureAfterGoingLiveKeepsTheBroadcastForResume() {
        assertEquals(YouTubeStreamEndAction.KEEP_INTERRUPTED, youtubeStreamEndAction(LiveStreamStatus.ERROR, true))
        assertEquals(YouTubeStreamEndAction.KEEP_PLANNED, youtubeStreamEndAction(LiveStreamStatus.ERROR, false))
        assertEquals(YouTubeStreamEndAction.FINISH, youtubeStreamEndAction(LiveStreamStatus.IDLE, true))
        assertEquals(YouTubeStreamEndAction.FINISH, youtubeStreamEndAction(LiveStreamStatus.IDLE, false))
    }
}

class ReconnectBackoffTest {
    @Test fun backsOffThenHoldsAtThirtySecondsForAboutFiveMinutes() {
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L), (0..5).map(::reconnectDelayMs))
        val total = (0 until 14).sumOf(::reconnectDelayMs)
        assertTrue("total $total ms", total in 240_000L..360_000L)
    }
}
