package com.audiopro.djmrec.editor

import com.audiopro.djmrec.storage.MicSection
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals

class MicMixTest {
    /** Decodes a mono ramp: frame n holds n / 1e6, so every sample says where it came from. */
    private class RampDecoder(private val frames: Int, private val start: Long = 0) : PcmDecoder {
        override val sampleRate = 1_000
        override val channels = 1
        override val bitsPerSample = 24
        private var position = start
        override fun read(destination: DoubleArray, maxFrames: Int): Int {
            val count = minOf(maxFrames.toLong(), frames - position).toInt().coerceAtLeast(0)
            for (i in 0 until count) destination[i] = (position + i) / 1e6
            position += count
            return count
        }
        override fun close() = Unit
    }

    @Test
    fun `gain follows the section level with fades at both ends and silence outside`() {
        // 1 kHz, so frames are milliseconds.
        val envelope = MicEnvelope(listOf(MicSection(1_000, 3_000, gainDb = -6f, fadeMillis = 500)), 1_000)
        val level = 10.0.pow(-6.0 / 20)
        assertEquals(0.0, envelope.gainAt(999))
        assertEquals(0.0, envelope.gainAt(1_000))
        assertEquals(level * 0.5, envelope.gainAt(1_250), 1e-9)
        assertEquals(level, envelope.gainAt(2_000), 1e-9)
        assertEquals(level * 0.5, envelope.gainAt(2_749), 1e-9)
        assertEquals(0.0, envelope.gainAt(2_999))
        assertEquals(0.0, envelope.gainAt(3_000))
        assertEquals(3_000L, envelope.endFrame)
    }

    @Test
    fun `touching sections glide between their levels without a gap`() {
        val low = 10.0.pow(-12.0 / 20)
        val envelope = MicEnvelope(listOf(MicSection(0, 2_000, 0f, 500), MicSection(2_000, 4_000, -12f, 500)), 1_000)
        assertEquals(1.0, envelope.gainAt(1_999), 1e-9)
        assertEquals(1.0, envelope.gainAt(2_000), 1e-9)
        assertEquals((1.0 + low) / 2, envelope.gainAt(2_250), 1e-9)
        assertEquals(low, envelope.gainAt(3_000), 1e-9)
        assertEquals(0.0, envelope.gainAt(3_999))
    }

    @Test
    fun `fades never take more than half a short section`() {
        val envelope = MicEnvelope(listOf(MicSection(0, 1_000, gainDb = 0f, fadeMillis = 2_000)), 1_000)
        assertEquals(1.0, envelope.gainAt(500), 1e-4)
    }

    @Test
    fun `mic is added to both channels only inside sections`() {
        val envelope = MicEnvelope(listOf(MicSection(10, 20, gainDb = 0f, fadeMillis = 0)), 1_000)
        val stereo = DoubleArray(64) { 0.25 }
        val mic = DoubleArray(32) { 0.5 }
        envelope.mixInto(stereo, mic, 32, startFrame = 0)
        for (frame in 0 until 32) {
            val expected = if (frame in 10 until 20) 0.75 else 0.25
            assertEquals(expected, stereo[frame * 2], 1e-12, "left $frame")
            assertEquals(expected, stereo[frame * 2 + 1], 1e-12, "right $frame")
        }
    }

    @Test
    fun `a block starting mid section uses set positions`() {
        val envelope = MicEnvelope(listOf(MicSection(100, 200, gainDb = 0f, fadeMillis = 0)), 1_000)
        val stereo = DoubleArray(20)
        envelope.mixInto(stereo, DoubleArray(10) { 1.0 }, 10, startFrame = 195)
        assertEquals(listOf(1.0, 1.0, 1.0, 1.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0), List(10) { stereo[it * 2] })
    }

    @Test
    fun `overlapping sections are heard once`() {
        val envelope = MicEnvelope(listOf(MicSection(0, 10, 0f, 0), MicSection(5, 15, 0f, 0)), 1_000)
        val stereo = DoubleArray(40)
        envelope.mixInto(stereo, DoubleArray(20) { 1.0 }, 20, startFrame = 0)
        assertEquals(List(15) { 1.0 } + List(5) { 0.0 }, List(20) { stereo[it * 2] })
    }

    @Test
    fun `a late mic is read ahead by its offset`() {
        // The mic hears the set 5 frames late: set frame n is mic frame n + 5.
        val feed = MicFeed(RampDecoder(100, start = 5))
        val out = DoubleArray(4)
        feed.read(out, 4)
        assertEquals(listOf(5e-6, 6e-6, 7e-6, 8e-6), out.toList())
    }

    @Test
    fun `an early mic starts with silence and ends in silence`() {
        val feed = MicFeed(RampDecoder(3), leadingSilence = 2)
        val out = DoubleArray(7) { 9.0 }
        feed.read(out, 7)
        assertEquals(listOf(0.0, 0.0, 0.0, 1e-6, 2e-6, 0.0, 0.0), out.toList())
    }

    @Test
    fun `offset converts to frames`() {
        assertEquals(1_824L, MicFeed.offsetFrames(38_000, 48_000))
        assertEquals(-48L, MicFeed.offsetFrames(-1_000, 48_000))
        assertEquals(0L, MicFeed.offsetFrames(null, 48_000))
    }
}
