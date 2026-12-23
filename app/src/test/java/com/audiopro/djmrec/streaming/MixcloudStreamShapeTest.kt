package com.audiopro.djmrec.streaming

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** GitHub #11: Mixcloud plays 16:9 only, warns above 3500 kbps video and allows 320 kbps audio. */
class MixcloudStreamShapeTest {
    @Test
    fun mixcloudVideoBitrateStaysUnderItsBufferingWarning() {
        LiveStreamQuality.PRESETS.forEach { quality ->
            assertEquals(3_000_000, config(LivePlatform.MIXCLOUD, quality = quality).videoBitrate)
        }
        val low = LiveStreamQuality("custom", "Custom", 1280, 720, 2_000_000, preset = false)
        assertEquals(2_000_000, config(LivePlatform.MIXCLOUD, quality = low).videoBitrate)
        assertEquals(6_000_000, config(LivePlatform.TWITCH, quality = LiveStreamQuality.P1440).videoBitrate)
    }

    @Test
    fun otherPlatformsKeepTheChosenBitrate() {
        listOf(LivePlatform.YOUTUBE, LivePlatform.CUSTOM, LivePlatform.LOCAL).forEach { platform ->
            assertEquals(8_000_000, config(platform, quality = LiveStreamQuality.P1080).videoBitrate)
        }
    }

    @Test
    fun adaptiveRecoveryNeverClimbsPastTheMixcloudCap() {
        val adaptive = AdaptiveVideoBitrate(config(LivePlatform.MIXCLOUD, quality = LiveStreamQuality.P1440).videoBitrate)
        adaptive.onSample(congested = true)
        repeat(100) { adaptive.onSample(congested = false) }
        assertEquals(3_000_000, adaptive.current)
    }

    @Test
    fun mixcloudSendsMusicQualityAudio() {
        assertEquals(320_000, config(LivePlatform.MIXCLOUD).audioBitrate)
    }

    @Test
    fun mixcloudPortraitCameraIsPillarboxedInA16x9Frame() {
        val upright = config(LivePlatform.MIXCLOUD, portrait = true)
        assertTrue(upright.landscapeFrame)
        assertTrue(upright.portraitPicture)
        val profile = liveVideoProfiles(upright.videoMode, !upright.landscapeFrame, upright.quality).first()
        assertEquals(1280 to 720, profile.encodedWidth to profile.encodedHeight)
    }

    @Test
    fun mixcloudPortraitArtworkFillsA16x9Frame() {
        val artwork = config(LivePlatform.MIXCLOUD, portrait = true, videoMode = LiveVideoMode.ARTWORK)
        assertTrue(artwork.landscapeFrame)
        assertFalse(artwork.portraitPicture)
    }

    @Test
    fun youtubeAndCustomKeepVerticalVideo() {
        listOf(LivePlatform.YOUTUBE, LivePlatform.CUSTOM).forEach { platform ->
            val upright = config(platform, portrait = true)
            assertFalse(upright.landscapeFrame)
            assertTrue(upright.portraitPicture)
            val profile = liveVideoProfiles(upright.videoMode, !upright.landscapeFrame, upright.quality).first()
            assertEquals(720 to 1280, profile.encodedWidth to profile.encodedHeight)
        }
    }

    @Test
    fun landscapeIsLandscapeEverywhere() {
        LivePlatform.entries.forEach { platform ->
            val sideways = config(platform, portrait = false)
            assertTrue(sideways.landscapeFrame)
            assertFalse(sideways.portraitPicture)
        }
    }

    private fun config(
        platform: LivePlatform,
        portrait: Boolean = false,
        videoMode: LiveVideoMode = LiveVideoMode.BACK_CAMERA,
        quality: LiveStreamQuality = LiveStreamQuality.P720
    ) = LiveStreamConfig(platform, "rtmp://example.com/live", "key", videoMode, portrait, quality = quality)
}
