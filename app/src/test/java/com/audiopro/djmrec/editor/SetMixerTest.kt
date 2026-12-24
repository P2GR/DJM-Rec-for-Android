package com.audiopro.djmrec.editor

import com.audiopro.djmrec.storage.MicSection
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class SetMixerTest {
    /** [frames] stereo frames that all hold [value]. */
    private class Constant(private val value: Double, private var frames: Int, override val bitsPerSample: Int = 16) : PcmDecoder {
        override val sampleRate = 1_000
        override val channels = 2
        override fun read(destination: DoubleArray, maxFrames: Int): Int {
            val count = minOf(maxFrames, frames)
            destination.fill(value, 0, count * 2)
            frames -= count
            return count
        }
        override fun close() = Unit
    }

    private val silentMic = MicEnvelope(emptyList(), 1_000)

    /** Left channel of the next [frames] frames. */
    private fun SetMixer.left(frames: Int): List<Double> {
        val block = DoubleArray(frames * 2)
        return List(read(block, frames)) { block[it * 2] }
    }

    @Test
    fun `a remix adds the tracks at their own volume without the set`() {
        val gains = doubleArrayOf(0.0, 0.5, 2.0, 1.0)
        val mixer = SetMixer(Constant(0.9, 4), mapOf(1 to Constant(0.2, 4), 2 to Constant(0.1, 4)), null, 0, { gains }, { silentMic })
        mixer.left(4).forEach { assertEquals(0.3, it, 1e-12) }
    }

    @Test
    fun `the set sets the length, and a track that stopped early is silent after its end`() {
        val gains = doubleArrayOf(0.0, 1.0, 1.0)
        val mixer = SetMixer(Constant(0.9, 6), mapOf(1 to Constant(0.25, 3)), null, 0, { gains }, { silentMic })
        assertEquals(listOf(0.25, 0.25, 0.25, 0.0), mixer.left(4))
        assertEquals(listOf(0.0, 0.0), mixer.left(4))
        assertEquals(emptyList(), mixer.left(4))
    }

    @Test
    fun `the set on its own passes through exactly`() {
        val source = 0.1234567890123
        val block = DoubleArray(6)
        SetMixer(Constant(source, 3), emptyMap(), null, 0, { doubleArrayOf(1.0, 1.0) }, { silentMic }).read(block, 3)
        assertContentEquals(DoubleArray(6) { source }, block)
    }

    @Test
    fun `a moved volume glides over one block instead of jumping`() {
        var gains = doubleArrayOf(0.0, 0.0, 1.0)
        val mixer = SetMixer(Constant(0.0, 12), mapOf(1 to Constant(1.0, 12)), null, 0, { gains }, { silentMic })
        assertEquals(List(4) { 0.0 }, mixer.left(4))
        gains = doubleArrayOf(0.0, 1.0, 1.0)
        assertEquals(listOf(0.0, 0.25, 0.5, 0.75), mixer.left(4))
        assertEquals(List(4) { 1.0 }, mixer.left(4))
    }

    @Test
    fun `the phone mic is added to a remix where its sections are`() {
        val gains = doubleArrayOf(0.0, 1.0, 1.0)
        val envelope = MicEnvelope(listOf(MicSection(11, 13, gainDb = 0f, fadeMillis = 0)), 1_000)
        val mixer = SetMixer(Constant(0.9, 4), mapOf(1 to Constant(0.25, 4)), MicFeed(Constant(0.5, 4)), 10, { gains }, { envelope })
        assertEquals(listOf(0.25, 0.75, 0.75, 0.25), mixer.left(4))
    }

    @Test
    fun `24-bit tracks keep their depth in the remix of a 16-bit set`() {
        val mixer = SetMixer(Constant(0.0, 1), mapOf(1 to Constant(0.0, 1, bitsPerSample = 24)), null, 0, { doubleArrayOf(0.0, 1.0, 1.0) }, { silentMic })
        assertEquals(24, mixer.bitsPerSample)
    }
}
