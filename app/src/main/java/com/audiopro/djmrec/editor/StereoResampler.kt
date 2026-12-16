package com.audiopro.djmrec.editor

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Streaming stereo sample rate converter for exports: Kaiser-windowed sinc, polyphase over the reduced
 * ratio (96k -> 44.1k is exactly 147/320). Flat to 90 % of the lower Nyquist and at least
 * [STOPBAND_DB] down from that Nyquist up, so nothing aliases into the audio. Output frame n sits
 * at input time n * inputRate / outputRate, so the output holds ceil(inputFrames * ratio) frames.
 * Emits at most 4096 frames per call, like [EditProcessor].
 */
internal class StereoResampler(inputRate: Int, outputRate: Int) {
    private val up: Int
    private val down: Int
    /** Taps on each side of an output instant, in input frames. */
    private val half: Int
    /** [phase][tap]: weights of input frames position - half + 1 .. position + half. */
    private val phases: Array<DoubleArray>
    private var buffer: DoubleArray
    /** Input frame index of buffer[0]; history before the first frame is silence. */
    private var bufferStart: Long
    private var buffered: Int
    /** Next output's input time is position + phase / up. */
    private var position = 0L
    private var phase = 0
    private val out = DoubleArray(BLOCK_FRAMES * 2)

    init {
        require(inputRate > 0 && outputRate > 0)
        val divisor = gcd(inputRate, outputRate)
        up = outputRate / divisor
        down = inputRate / divisor
        // An odd rate pair would need a huge table; real mixer rates reduce to at most 147/640.
        require(up <= 1024) { "cannot convert $inputRate Hz to $outputRate Hz" }
        val nyquist = minOf(inputRate, outputRate) / 2.0
        val transition = nyquist * (1 - PASSBAND)
        val cutoff = (nyquist - transition / 2) / inputRate // cycles per input frame
        // Kaiser's estimates for filter length and window shape at the wanted attenuation.
        half = ceil((STOPBAND_DB - 7.95) * inputRate / (2 * 2.285 * 2 * PI * transition)).toInt()
        val beta = 0.1102 * (STOPBAND_DB - 8.7)
        val windowScale = 1.0 / besselI0(beta)
        phases = Array(up) { p ->
            val weights = DoubleArray(2 * half) { k ->
                val x = p.toDouble() / up + half - 1 - k // distance from the output instant
                val ratio = x / half
                val window = besselI0(beta * sqrt(maxOf(0.0, 1 - ratio * ratio))) * windowScale
                val arg = 2 * cutoff * x
                2 * cutoff * (if (arg == 0.0) 1.0 else sin(PI * arg) / (PI * arg)) * window
            }
            // Unity gain at DC in every phase, so a constant stays exactly constant.
            val sum = weights.sum()
            for (k in weights.indices) weights[k] /= sum
            weights
        }
        buffered = half - 1
        bufferStart = -buffered.toLong()
        buffer = DoubleArray((buffered + BLOCK_FRAMES) * 2)
    }

    /** Feeds [frameCount] interleaved stereo frames; calls [emit] with converted frames, in order. */
    fun process(input: DoubleArray, frameCount: Int, emit: (DoubleArray, Int) -> Unit) {
        append(input, frameCount)
        drain(emit)
    }

    /** Converts the last input frames once everything was fed. */
    fun finish(emit: (DoubleArray, Int) -> Unit) {
        append(DoubleArray(half * 2), half)
        drain(emit)
    }

    private fun append(input: DoubleArray, frameCount: Int) {
        val needed = (buffered + frameCount) * 2
        if (buffer.size < needed) buffer = buffer.copyOf(maxOf(needed, buffer.size * 2))
        System.arraycopy(input, 0, buffer, buffered * 2, frameCount * 2)
        buffered += frameCount
    }

    private fun drain(emit: (DoubleArray, Int) -> Unit) {
        // An output needs input up to position + half; after finish() that limit is the last real frame.
        val limit = bufferStart + buffered - half
        var count = 0
        while (position < limit) {
            val weights = phases[phase]
            var index = ((position - half + 1 - bufferStart) * 2).toInt()
            // Both channels in one pass: two independent sums run about twice as fast as one.
            var left = 0.0
            var right = 0.0
            for (weight in weights) {
                left += weight * buffer[index]
                right += weight * buffer[index + 1]
                index += 2
            }
            out[count * 2] = left
            out[count * 2 + 1] = right
            if (++count == BLOCK_FRAMES) {
                emit(out, count)
                count = 0
            }
            phase += down
            position += phase / up
            phase %= up
        }
        if (count > 0) emit(out, count)
        val drop = (position - half + 1 - bufferStart).toInt()
        if (drop > 0) {
            buffered -= drop
            System.arraycopy(buffer, drop * 2, buffer, 0, buffered * 2)
            bufferStart += drop
        }
    }

    private companion object {
        const val BLOCK_FRAMES = 4096
        const val PASSBAND = 0.9
        const val STOPBAND_DB = 100.0

        tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

        /** Modified Bessel function of the first kind, order 0 (power series). */
        fun besselI0(x: Double): Double {
            var sum = 1.0
            var term = 1.0
            var k = 1
            while (term > sum * 1e-16) {
                val factor = x / (2 * k++)
                term *= factor * factor
                sum += term
            }
            return sum
        }
    }
}
