package com.audiopro.djmrec.editor

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class BandPoolTest {
    @Test
    fun `each band keeps its loudest bin per hop and a bin goes to the hop it starts in`() {
        // 48 kHz: 294-frame bins, 4800-frame hops; bin 16 starts at frame 4704, bin 17 at 4998.
        val pool = BandPool(hopFrames = 4800, framesPerBin = 294)
        val bins = FloatArray(18 * 3)
        bins[2 * 3] = 0.5f       // low in hop 0
        bins[16 * 3 + 2] = 0.9f  // high, last bin of hop 0
        bins[17 * 3 + 1] = 0.7f  // mid, first bin of hop 1
        pool.add(bins.copyOfRange(0, 10 * 3), 10)
        pool.add(bins.copyOfRange(10 * 3, 18 * 3), 8)
        assertContentEquals(floatArrayOf(0.5f, 0f, 0.9f, 0f, 0.7f, 0f), pool.toArray())
    }

    @Test
    fun `a long set grows past the first buffer and nothing in is nothing out`() {
        assertEquals(0, BandPool(4800, 294).toArray().size)
        val pool = BandPool(hopFrames = 1, framesPerBin = 1)
        val bins = FloatArray(3 * 100) { 0.25f }
        repeat(50) { pool.add(bins, 100) }
        val hops = pool.toArray()
        assertEquals(5_000 * 3, hops.size)
        assertEquals(0.25f, hops.last())
    }
}
