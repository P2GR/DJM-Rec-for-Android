package com.audiopro.djmrec.editor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StereoResamplerTest {
    /** Stereo: [hz] sine on the left, silence on the right. */
    private fun tone(rate: Int, frames: Int, hz: Double, amplitude: Double = 0.5) =
        DoubleArray(frames * 2) { i -> if (i % 2 == 0) amplitude * sin(2 * PI * hz * (i / 2) / rate) else 0.0 }

    /** Runs [input] through a resampler in odd-sized blocks, as the export does. */
    private fun convert(input: DoubleArray, from: Int, to: Int): DoubleArray {
        val resampler = StereoResampler(from, to)
        val out = ArrayList<Double>()
        val collect: (DoubleArray, Int) -> Unit = { buffer, count -> for (i in 0 until count * 2) out += buffer[i] }
        var offset = 0
        val frames = input.size / 2
        while (offset < frames) {
            val count = minOf(1_237, frames - offset)
            resampler.process(input.copyOfRange(offset * 2, (offset + count) * 2), count, collect)
            offset += count
        }
        resampler.finish(collect)
        return out.toDoubleArray()
    }

    private fun rms(samples: DoubleArray, from: Int, to: Int): Double {
        var sum = 0.0
        for (frame in from until to) sum += samples[frame * 2] * samples[frame * 2]
        return sqrt(sum / (to - from))
    }

    @Test
    fun keepsLengthFrequencyAndLevelForEveryOfferedRatio() {
        for ((from, to) in listOf(96_000 to 44_100, 88_200 to 44_100, 48_000 to 44_100, 96_000 to 48_000, 192_000 to 44_100)) {
            val frames = from * 2
            val out = convert(tone(from, frames, 1_000.0), from, to)
            val outFrames = out.size / 2
            assertEquals((frames.toLong() * to + from - 1) / from, outFrames.toLong(), "$from -> $to length")
            // Away from the edges every sample matches the ideal 1 kHz sine at the new rate.
            val edge = to / 100
            var worst = 0.0
            var rightPeak = 0.0
            for (n in edge until outFrames - edge) {
                worst = max(worst, abs(out[n * 2] - 0.5 * sin(2 * PI * 1_000.0 * n / to)))
                rightPeak = max(rightPeak, abs(out[n * 2 + 1]))
            }
            assertTrue(worst < 1e-4, "$from -> $to deviates by $worst")
            assertEquals(0.0, rightPeak, "$from -> $to leaks into the other channel")
            val levelDb = 20 * log10(rms(out, edge, outFrames - edge) / (0.5 / sqrt(2.0)))
            assertTrue(abs(levelDb) < 0.1, "$from -> $to level off by $levelDb dB")
        }
    }

    @Test
    fun toneAboveTheNewNyquistIsRemoved() {
        val from = 96_000
        val to = 44_100
        val out = convert(tone(from, from * 2, 30_000.0), from, to)
        val edge = to / 100
        val levelDb = 20 * log10(rms(out, edge, out.size / 2 - edge) / (0.5 / sqrt(2.0)))
        assertTrue(levelDb < -60.0, "30 kHz only down $levelDb dB")
    }

    @Test
    fun ditherTo16BitIsUnbiasedAndWithinOneAndAHalfLsb() {
        val random = Random(42)
        val lsb = 1.0 / 32768
        for (input in listOf(0.0, 0.25 * lsb, 0.5 * lsb, -0.3 * lsb, 0.1234567, -0.75)) {
            var errorSum = 0.0
            var squareSum = 0.0
            val count = 200_000
            repeat(count) {
                val value = EditMath.dither16(input, random)
                assertEquals(0, value and 0xFFFF, "not on the 16-bit grid")
                val error = (value shr 16) - input / lsb
                assertTrue(abs(error) <= 1.5, "error $error LSB for $input")
                errorSum += error
                squareSum += error * error
            }
            // No DC offset, and TPDF's expected noise of 0.5 LSB rms (1/12 rounding + 2/12 dither).
            assertTrue(abs(errorSum / count) < 0.01, "mean error ${errorSum / count} LSB for $input")
            assertEquals(0.5, sqrt(squareSum / count), 0.02, "rms error for $input")
        }
        assertEquals(32767 shl 16, EditMath.dither16(1.5, random))
        assertEquals(-32768 shl 16, EditMath.dither16(-1.5, random))
    }
}
