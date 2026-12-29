package com.audiopro.djmrec.editor

import kotlinx.coroutines.runBlocking
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MicAlignerTest {
    private val rate = 16_000
    private val frames = rate * 60
    private val random = Random(7)

    /** A 60 s "set" of filtered noise, silent for its first 20 s. */
    private fun noise(): DoubleArray {
        var low = 0.0
        return DoubleArray(frames) { i ->
            if (i < rate * 20) 0.0 else {
                low += (random.nextDouble() * 2 - 1 - low) * 0.3
                low * 0.5
            }
        }
    }

    /**
     * The offset found for [set] and a mic that hears it [delayFrames] late, and [slideFrames] more at the start,
     * quieter and with room noise, each fed through the capture in its own odd blocks.
     */
    private fun offset(
        delayFrames: Int, silentMic: Boolean = false, set: DoubleArray = noise(), micGain: Double = 0.4, slideFrames: Int = 0
    ): Long? {
        val mic = DoubleArray(frames) { i ->
            val delay = delayFrames + (slideFrames * exp(-i / (10.0 * rate))).roundToInt()
            if (silentMic) 0.0 else micGain * set.getOrElse(i - delay) { 0.0 } + 0.02 * (random.nextDouble() * 2 - 1)
        }
        val capture = AlignCapture(AlignParams(rate, windowMillis = 4_000), frames.toLong())
        for (position in 0 until frames step 3_001) {
            val count = minOf(3_001, frames - position)
            capture.feedSet(DoubleArray(count * 2) { set[position + it / 2] }, count)
        }
        for (position in 0 until frames step 1_777) {
            val count = minOf(1_777, frames - position)
            capture.feedMic(mic.copyOfRange(position, position + count), count)
        }
        return runBlocking { MicAligner.offsetMicros(capture.windows()) }
    }

    @Test
    fun `finds a late mic within a millisecond`() {
        val delay = 611 // 38.1875 ms
        val found = assertNotNull(offset(delay))
        assertTrue(abs(found - delay * 1_000_000L / rate) <= 1_000, "found $found µs")
    }

    @Test
    fun `finds an early mic too`() {
        val delay = -77 // -4.8 ms
        val found = assertNotNull(offset(delay))
        assertTrue(abs(found - delay * 1_000_000L / rate) <= 1_000, "found $found µs")
    }

    @Test
    fun `finds it in a loop of chords, heard upside down while the mic slides`() {
        // The chord fits at many lags, the soft hits only at one. The mic's clock takes half a minute to settle.
        val loop = DoubleArray(frames) { i ->
            val chord = listOf(220.0, 277.2, 329.6).sumOf { sin(2 * PI * it * i / rate) }
            0.2 * chord + if (i % 3_840 < 400) 0.2 * (random.nextDouble() * 2 - 1) else 0.0
        }
        val delay = 611
        val found = assertNotNull(offset(delay, set = loop, micGain = -0.4, slideFrames = 48))
        assertTrue(abs(found - delay * 1_000_000L / rate) <= 1_000, "found $found µs")
    }

    @Test
    fun `a silent mic is not lined up`() {
        assertNull(offset(100, silentMic = true))
    }

    @Test
    fun `a mic that does not hear the set is not lined up`() {
        assertNull(offset(100, micGain = 0.0))
    }
}
