package com.audiopro.djmrec.storage

import com.audiopro.djmrec.audio.RecordingFormat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull

class RecordingStoragePolicyTest {
    @Test
    fun `initial mixtape filename has no part suffix`() {
        assertEquals(
            "mix_20260814_120000.wav",
            RecordingOutputManager.displayName("20260814_120000", RecordingFormat.WAV, 1)
        )
    }

    @Test
    fun `rolled WAV filename keeps part suffix`() {
        assertEquals(
            "mix_20260814_120000_part02.wav",
            RecordingOutputManager.displayName("20260814_120000", RecordingFormat.WAV, 2)
        )
    }

    @Test
    fun `track files live in a folder named after the set`() {
        assertEquals("Music/DJMRec/mix_20260814_120000 tracks", RecordingOutputManager.trackFolder("20260814_120000"))
    }

    @Test
    fun `track file names carry the track number and source`() {
        assertEquals("02 CH1 Post-fader.wav",
            RecordingOutputManager.trackDisplayName(2, "CH1 Post-fader", RecordingFormat.WAV, 1))
        assertEquals("03 USB 5-6_part02.wav",
            RecordingOutputManager.trackDisplayName(3, "USB 5-6", RecordingFormat.WAV, 2))
        assertEquals("04 USB 7-8.flac",
            RecordingOutputManager.trackDisplayName(4, "USB 7-8", RecordingFormat.FLAC, 2))
    }

    @Test
    fun `track file names drop characters storage rejects`() {
        assertEquals("05 Mic A B.wav",
            RecordingOutputManager.trackDisplayName(5, " Mic / A:B? ", RecordingFormat.WAV, 1))
        assertEquals("06 Track 06.wav", RecordingOutputManager.trackDisplayName(6, "...", RecordingFormat.WAV, 1))
    }

    @Test
    fun `24-bit stereo estimate matches PCM byte rate`() {
        assertEquals(288_000L, RecordingStoragePolicy.worstCaseBytesPerSecond(48_000, 2, 24))
    }

    @Test
    fun `time left counts the tracks and the MP3 copy, and an MP3 set at its own size`() {
        // Four stereo tracks next to the master at 48 kHz, 24-bit: about 5 GB an hour.
        assertEquals(1_440_000L, RecordingStoragePolicy.setBytesPerSecond(RecordingFormat.WAV, 288_000, 4 * 288_000, mp3Copy = false))
        assertEquals(328_000L, RecordingStoragePolicy.setBytesPerSecond(RecordingFormat.FLAC, 288_000, 0, mp3Copy = true))
        assertEquals(40_000L, RecordingStoragePolicy.setBytesPerSecond(RecordingFormat.MP3, 288_000, 0, mp3Copy = true))
    }

    @Test
    fun `start reserve never falls below 256 MiB`() {
        assertEquals(
            RecordingStoragePolicy.MINIMUM_START_BYTES,
            RecordingStoragePolicy.requiredStartBytes(288_000)
        )
    }

    @Test
    fun `WAV rolls before RIFF limit`() {
        assertFalse(RecordingStoragePolicy.shouldRollWav(RecordingStoragePolicy.WAV_ROLL_BYTES - 1))
        assertTrue(RecordingStoragePolicy.shouldRollWav(RecordingStoragePolicy.WAV_ROLL_BYTES))
    }

    @Test
    fun `recovery derives valid RIFF and data sizes`() {
        assertEquals(92 to 56, RecordingOutputManager.wavHeaderSizes(100))
        assertNull(RecordingOutputManager.wavHeaderSizes(43))
        assertNull(RecordingOutputManager.wavHeaderSizes(UInt.MAX_VALUE.toLong() + 9))
    }
}
