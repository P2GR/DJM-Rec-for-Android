package com.audiopro.djmrec.editor

import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MicAlignerTest {
    private val rate = 16_000

    /**
     * A 60 s "set" of filtered noise, silent for its first 20 s, and a mic that hears it
     * [delayFrames] late, quieter and with room noise, each fed through the capture in its own odd blocks.
     */
    private fun offset(delayFrames: Int, silentMic: Boolean = false): Long? {
        val random = Random(7)
        val frames = rate * 60
        val set = DoubleArray(frames)
        var low = 0.0
        for (i in rate * 20 until frames) {
            low += (random.nextDouble() * 2 - 1 - low) * 0.3
            set[i] = low * 0.5
        }
        val mic = DoubleArray(frames) { i ->
            if (silentMic) 0.0 else 0.4 * set.getOrElse(i - delayFrames) { 0.0 } + 0.02 * (random.nextDouble() * 2 - 1)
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
    fun `a silent mic is not lined up`() {
        assertNull(offset(100, silentMic = true))
    }
}
