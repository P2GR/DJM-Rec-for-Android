package com.audiopro.djmrec.editor

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class BandPoolTest {
    @Test
    fun `each band keeps its loudest bin per hop and a bin goes to the hop it starts in`() {
        // 48 kHz: 294-frame bins, 1200-frame hops; bin 4 starts at frame 1176, bin 5 at 1470.
        val pool = BandPool(sampleRate = 48_000, framesPerBin = 294)
        val bins = FloatArray(6 * 3)
        bins[2 * 3] = 0.5f       // low in hop 0
        bins[4 * 3 + 2] = 1f     // high, last bin of hop 0
        bins[5 * 3 + 1] = 0.25f  // mid, first bin of hop 1
        bins[5 * 3 + 2] = Float.NaN
        pool.add(bins.copyOfRange(0, 3 * 3), 3)
        pool.add(bins.copyOfRange(3 * 3, 6 * 3), 3)
        assertContentEquals(byteArrayOf(128.toByte(), 0, 255.toByte(), 0, 64, 0), pool.toArray())
    }

    @Test
    fun `a 44_1 kHz set does not drift over two hours and nothing in is nothing out`() {
        assertEquals(0, BandPool(48_000, 294).toArray().size)
        // 270-frame bins: 2 h is 1,176,000 bins and exactly 288,000 hops of 1102.5 frames.
        val pool = BandPool(sampleRate = 44_100, framesPerBin = 270)
        val bins = FloatArray(3 * 500) { 0.25f }
        repeat(1_176_000 / 500) { pool.add(bins, 500) }
        val hops = pool.toArray()
        assertEquals(288_000 * 3, hops.size)
        assertEquals(64, hops.last().toInt())
    }
}
