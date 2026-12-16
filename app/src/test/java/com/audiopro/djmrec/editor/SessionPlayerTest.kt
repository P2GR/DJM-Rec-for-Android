package com.audiopro.djmrec.editor

import kotlin.test.Test
import kotlin.test.assertContentEquals

class SessionPlayerTest {
    /** Hands out [samples] (interleaved) at most [chunk] frames per read, like a codec. */
    private class ChunkedDecoder(private val samples: DoubleArray, override val channels: Int, private val chunk: Int) : PcmDecoder {
        override val sampleRate = 48_000
        override val bitsPerSample = 16
        private var position = 0

        override fun read(destination: DoubleArray, maxFrames: Int): Int {
            val frames = minOf(maxFrames, chunk, (samples.size - position) / channels)
            System.arraycopy(samples, position, destination, 0, frames * channels)
            position += frames * channels
            return frames
        }

        override fun close() = Unit
    }

    @Test
    fun `a mono track in small chunks fills the block and stays in step`() {
        val decoder = ChunkedDecoder(doubleArrayOf(0.1, 0.2, 0.3, 0.4, 0.5), channels = 1, chunk = 2)
        val stereo = DoubleArray(8) { 9.0 }
        readStereo(decoder, DoubleArray(16), stereo, 4)
        assertContentEquals(doubleArrayOf(0.1, 0.1, 0.2, 0.2, 0.3, 0.3, 0.4, 0.4), stereo)
        readStereo(decoder, DoubleArray(16), stereo, 4)
        // Past its end a track is silent, not stale.
        assertContentEquals(doubleArrayOf(0.5, 0.5, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0), stereo)
    }

    @Test
    fun `a track with more channels keeps its first two`() {
        val decoder = ChunkedDecoder(doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0), channels = 3, chunk = 1)
        val stereo = DoubleArray(4)
        readStereo(decoder, DoubleArray(3), stereo, 2)
        assertContentEquals(doubleArrayOf(1.0, 2.0, 4.0, 5.0), stereo)
    }
}
