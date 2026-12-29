package com.audiopro.djmrec.editor

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/** Sizes of the mic alignment search at one sample rate. */
internal class AlignParams(val sampleRate: Int, windowMillis: Long = 10_000) {
    /** The coarse search runs at about 8 kHz. */
    val decimation = max(1, sampleRate / 8000)
    /** Lag searched either way: 250 ms, in decimated samples and in frames. */
    val coarseLag = ceil(MAX_LAG_SECONDS * sampleRate / decimation).toInt()
    val lagFrames = coarseLag.toLong() * decimation
    val windowFrames = windowMillis * sampleRate / 1000 / decimation * decimation
    val coarseLength = (windowFrames / decimation).toInt()
    /** The full-rate refinement uses a quarter second from the middle of each window. */
    val fineLength = max(1, sampleRate / 4)
    val fineLag = lagFrames.toInt() + sampleRate / 100
    /** Filters start this early, so their start-up has settled by the window. */
    val warmUpFrames = sampleRate / 20L

    private companion object {
        const val MAX_LAG_SECONDS = 0.25
    }
}

/** RBJ cookbook 2nd-order filter. A delay commutes with it, so filtering both signals keeps their lag. */
internal class Biquad private constructor(
    private val b0: Double, private val b1: Double, private val b2: Double,
    private val a1: Double, private val a2: Double
) {
    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0

    fun process(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x; y2 = y1; y1 = y
        return y
    }

    companion object {
        private const val Q = 0.7071067811865476

        fun highPass(sampleRate: Int, hz: Double): Biquad {
            val w = 2 * PI * hz / sampleRate
            val alpha = sin(w) / (2 * Q)
            val a0 = 1 + alpha
            val c = cos(w)
            return Biquad((1 + c) / 2 / a0, -(1 + c) / a0, (1 + c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
        }

        fun lowPass(sampleRate: Int, hz: Double): Biquad {
            val w = 2 * PI * hz / sampleRate
            val alpha = sin(w) / (2 * Q)
            val a0 = 1 + alpha
            val c = cos(w)
            return Biquad((1 - c) / 2 / a0, (1 - c) / a0, (1 - c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
        }
    }
}

/**
 * One alignment window, captured while the editor reads the set: the set (mono) and the mic,
 * high-passed, low-passed and decimated for the coarse search, plus a high-passed full-rate
 * slice from its middle for the fine one. The mic arrays reach the maximum lag further either way.
 */
internal class AlignWindow(val params: AlignParams, val start: Long) {
    val coarseSet = FloatArray(params.coarseLength)
    val coarseMic = FloatArray(params.coarseLength + 2 * params.coarseLag)
    private val fineStart = start + params.windowFrames / 2 - params.fineLength / 2
    val fineSet = FloatArray(params.fineLength)
    val fineMic = FloatArray(params.fineLength + 2 * params.fineLag)
    private val micStart = start - params.lagFrames
    /** Last frame this window needs, plus one. */
    val endFrame = start + params.windowFrames + params.lagFrames

    private val setHigh = Biquad.highPass(params.sampleRate, HIGH_PASS_HZ)
    private val setLow = Biquad.lowPass(params.sampleRate, LOW_PASS_HZ)
    private val micHigh = Biquad.highPass(params.sampleRate, HIGH_PASS_HZ)
    private val micLow = Biquad.lowPass(params.sampleRate, LOW_PASS_HZ)

    /** Takes what it needs from a block of [frames] stereo set frames starting at frame [blockStart]. */
    fun feedSet(stereo: DoubleArray, frames: Int, blockStart: Long) {
        val decimation = params.decimation
        val blockEnd = blockStart + frames
        for (frame in max(start - params.warmUpFrames, blockStart) until min(start + params.windowFrames, blockEnd)) {
            val i = (frame - blockStart).toInt()
            val high = setHigh.process((stereo[i * 2] + stereo[i * 2 + 1]) * 0.5)
            val fine = frame - fineStart
            if (fine >= 0 && fine < fineSet.size) fineSet[fine.toInt()] = high.toFloat()
            val low = setLow.process(high)
            val coarse = frame - start
            if (coarse >= 0 && coarse % decimation == 0L) coarseSet[(coarse / decimation).toInt()] = low.toFloat()
        }
    }

    /** Takes what it needs from a block of [frames] mono mic frames starting at frame [blockStart]. */
    fun feedMic(mic: DoubleArray, frames: Int, blockStart: Long) {
        val decimation = params.decimation
        val blockEnd = blockStart + frames
        for (frame in max(micStart - params.warmUpFrames, blockStart) until min(endFrame, blockEnd)) {
            val i = (frame - blockStart).toInt()
            val high = micHigh.process(mic[i])
            val fine = frame - (fineStart - params.fineLag)
            if (fine >= 0 && fine < fineMic.size) fineMic[fine.toInt()] = high.toFloat()
            val low = micLow.process(high)
            val coarse = frame - micStart
            if (coarse >= 0 && coarse % decimation == 0L && coarse / decimation < coarseMic.size) {
                coarseMic[(coarse / decimation).toInt()] = low.toFloat()
            }
        }
    }

    private companion object {
        // Bass and DC carry little timing and smear the peak; the low-pass stops aliasing.
        const val HIGH_PASS_HZ = 150.0
        const val LOW_PASS_HZ = 3_200.0
    }
}

/**
 * Captures up to [MAX_WINDOWS] alignment windows spread over [spanFrames] (the set's expected
 * length) from blocks fed in order: about 1 MB each, whatever the set's length. The set and the
 * mic are fed separately, each from its own thread; read [windows] once both are done.
 */
internal class AlignCapture(params: AlignParams, spanFrames: Long) {
    private val windows: List<AlignWindow>
    private var setPosition = 0L
    private var micPosition = 0L

    init {
        val slot = params.windowFrames + 2 * params.lagFrames
        val count = (spanFrames / max(1L, slot)).coerceIn(1L, MAX_WINDOWS.toLong()).toInt()
        windows = List(count) { k ->
            val center = spanFrames * (2 * k + 1) / (2 * count)
            AlignWindow(params, (center - params.windowFrames / 2).coerceAtLeast(params.lagFrames + params.warmUpFrames))
        }
    }

    fun feedSet(stereo: DoubleArray, frames: Int) {
        windows.forEach { it.feedSet(stereo, frames, setPosition) }
        setPosition += frames
    }

    fun feedMic(mic: DoubleArray, frames: Int) {
        windows.forEach { it.feedMic(mic, frames, micPosition) }
        micPosition += frames
    }

    /** The windows both files were long enough to fill. */
    fun windows(): List<AlignWindow> = windows.filter { min(setPosition, micPosition) >= it.endFrame }

    private companion object {
        const val MAX_WINDOWS = 12
    }
}

/** Finds how late the phone mic hears the set, from captured [AlignWindow]s. */
internal object MicAligner {
    /** RMS below this (about -60 dBFS after filtering) is too quiet to line up. */
    private const val SILENT_RMS = 1e-3
    /** How many times better than the median lag the best one must match. A mic that hears only a crowd stays below it. */
    private const val MIN_SCORE = 2.0
    private const val MAX_WINDOWS = 8
    private const val FFT_SIZE = 16_384

    /** How late the mic hears the set, in microseconds, or null when nothing lines up. Windows are searched in parallel. */
    suspend fun offsetMicros(windows: List<AlignWindow>): Long? {
        val params = windows.firstOrNull()?.params ?: return null
        val loudest = windows.map { it to min(rms(it.coarseSet), rms(it.coarseMic)) }
            .filter { it.second > SILENT_RMS }
            .sortedByDescending { it.second }
            .take(MAX_WINDOWS)
            .map { it.first }
        if (loudest.isEmpty()) return null
        val matches = coroutineScope {
            loudest.map { async { match(it.coarseSet, it.coarseMic, params.coarseLag) } }.awaitAll()
        }
        // Lags within half a millisecond count as one: the mic can slide that much while its clock settles.
        val reach = params.sampleRate / params.decimation / 2_000
        val scores = DoubleArray(2 * params.coarseLag + 1) { lag ->
            matches.sumOf { match -> (max(0, lag - reach)..min(match.lastIndex, lag + reach)).sumOf { match[it] } }
        }
        val near = scores.indices.maxBy { scores[it] }
        if (scores[near] <= MIN_SCORE * scores.sorted()[scores.size / 2]) return null
        // Refine at full rate within 1 ms (plus a decimation step) of the coarse lag.
        val radius = params.sampleRate / 1000 + params.decimation
        val center = (near - params.coarseLag) * params.decimation
        val from = (center - radius).coerceAtLeast(-params.fineLag)
        val to = (center + radius).coerceAtMost(params.fineLag)
        val sums = DoubleArray(to - from + 1) { i ->
            abs(loudest.sumOf { correlate(it.fineSet, it.fineMic, params.fineLag + from + i) })
        }
        val best = sums.indices.maxBy { sums[it] }
        return ((from + best + parabolic(sums, best)) * 1_000_000.0 / params.sampleRate).roundToLong()
    }

    /**
     * How well [mic] (which holds [maxLag] extra samples either side) matches [set] at each lag. Every frequency has
     * an equal say, or music that repeats itself fits at many lags. The matches of short blocks are added up, as an
     * echo can win one of them, and squared, as speakers and mics can turn the wave upside down. The blocks fade in
     * and out: under a steady tone their edges would match instead.
     */
    private fun match(set: FloatArray, mic: FloatArray, maxLag: Int): DoubleArray {
        val fft = Fft(FFT_SIZE)
        val block = FFT_SIZE - 2 * maxLag
        val setFade = fade(block)
        val micFade = fade(FFT_SIZE)
        val sums = DoubleArray(2 * maxLag + 1)
        for (from in 0..set.size - block step block / 2) {
            // Two real signals in one transform, taken apart by the symmetry of their spectra.
            val re = DoubleArray(FFT_SIZE) { if (it < block) set[from + it] * setFade[it] else 0.0 }
            val im = DoubleArray(FFT_SIZE) { mic[from + it] * micFade[it] }
            fft.transform(re, im)
            val crossRe = DoubleArray(FFT_SIZE)
            val crossIm = DoubleArray(FFT_SIZE)
            for (k in 0 until FFT_SIZE) {
                val m = (FFT_SIZE - k) % FFT_SIZE
                val setRe = re[k] + re[m]
                val setIm = im[k] - im[m]
                val micRe = im[k] + im[m]
                val micIm = re[m] - re[k]
                crossRe[k] = setRe * micRe + setIm * micIm
                crossIm[k] = setIm * micRe - setRe * micIm // conjugated, so the transform below runs backwards
            }
            val sizes = DoubleArray(FFT_SIZE) { hypot(crossRe[it], crossIm[it]) }
            val floor = 1e-3 * sizes.max() + 1e-30
            for (k in 0 until FFT_SIZE) {
                crossRe[k] /= sizes[k] + floor
                crossIm[k] /= sizes[k] + floor
            }
            fft.transform(crossRe, crossIm)
            for (lag in sums.indices) sums[lag] += crossRe[lag] * crossRe[lag]
        }
        return sums
    }

    private fun fade(size: Int) = DoubleArray(size) { sin(PI * (it + 0.5) / size).pow(2) }

    /** Sum of set[n] * mic[n + shift]. */
    private fun correlate(set: FloatArray, mic: FloatArray, shift: Int): Double {
        var sum = 0.0
        for (n in set.indices) sum += set[n] * mic[n + shift]
        return sum
    }

    private fun rms(values: FloatArray): Double =
        if (values.isEmpty()) 0.0 else sqrt(values.sumOf { it.toDouble() * it } / values.size)

    /** Sub-sample position of the peak at [index] from a parabola through it and its neighbours. */
    private fun parabolic(values: DoubleArray, index: Int): Double {
        if (index <= 0 || index >= values.size - 1) return 0.0
        val curve = values[index - 1] - 2 * values[index] + values[index + 1]
        if (curve >= 0.0) return 0.0
        return (0.5 * (values[index - 1] - values[index + 1]) / curve).coerceIn(-0.5, 0.5)
    }
}

/** An in-place radix-2 FFT for a power of two. */
private class Fft(private val size: Int) {
    private val cosines = DoubleArray(size / 2) { cos(2 * PI * it / size) }
    private val sines = DoubleArray(size / 2) { sin(2 * PI * it / size) }

    fun transform(re: DoubleArray, im: DoubleArray) {
        val unused = Integer.numberOfLeadingZeros(size) + 1
        for (i in 0 until size) {
            val j = Integer.reverse(i) ushr unused
            if (i < j) {
                re[i] = re[j].also { re[j] = re[i] }
                im[i] = im[j].also { im[j] = im[i] }
            }
        }
        var half = 1
        while (half < size) {
            val stride = size / 2 / half
            for (start in 0 until size step 2 * half) for (k in 0 until half) {
                val a = start + k
                val b = a + half
                val c = cosines[k * stride]
                val s = sines[k * stride]
                val x = re[b] * c + im[b] * s
                val y = im[b] * c - re[b] * s
                re[b] = re[a] - x
                im[b] = im[a] - y
                re[a] += x
                im[a] += y
            }
            half *= 2
        }
    }
}
