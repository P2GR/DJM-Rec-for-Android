package com.audiopro.djmrec.editor

import java.io.Closeable

/** The recorder's 3-band analyzer (WaveformAnalyzer), run over a decoded file. */
internal object NativeWaveform {
    init {
        System.loadLibrary("djmrec_audio")
    }

    /** @return a handle, or 0 on failure. */
    external fun open(sampleRate: Int): Long

    external fun framesPerBin(handle: Long): Int

    /** Writes the bins this block completes to [bins] (low, mid, high each); returns how many, or -1. */
    external fun push(handle: Long, samples: DoubleArray, channels: Int, frames: Int, bins: FloatArray): Int

    /** Frees the handle; it must not be used afterwards. */
    external fun close(handle: Long)
}

/**
 * The recorder's 3-band levels (low, mid, high: rekordbox PWV7 byte / 128) of every
 * [HOP_MILLIS] hop of what is fed in, as 0-255, regenerated from the file in the editor's one
 * decoding pass.
 */
internal class HopBands(sampleRate: Int) : Closeable {
    private var handle = NativeWaveform.open(sampleRate).also { check(it != 0L) { "could not start the waveform analyzer" } }
    private val pool = BandPool(sampleRate, NativeWaveform.framesPerBin(handle))
    private val bins = FloatArray(MAX_BINS * 3)

    /** [frames] of [channels] interleaved samples; a block of up to about 3 s (511 bins). */
    fun add(samples: DoubleArray, channels: Int, frames: Int) {
        val count = NativeWaveform.push(handle, samples, channels, frames, bins)
        check(count >= 0) { "waveform analyzer refused a block of $frames frames" }
        pool.add(bins, count)
    }

    fun toArray(): ByteArray = pool.toArray()

    override fun close() {
        if (handle != 0L) NativeWaveform.close(handle)
        handle = 0L
    }

    companion object {
        /** Short enough that a kick keeps its own peak when zoomed in, as on the recorder; a 2-hour set is 0.9 MB a track. */
        const val HOP_MILLIS = 25
        private const val MAX_BINS = 512
    }
}

/**
 * Pools analyzer bins of [framesPerBin] frames at [sampleRate] into [HopBands.HOP_MILLIS] hops,
 * each band at its loudest bin, as 0-255.
 */
internal class BandPool(private val sampleRate: Int, private val framesPerBin: Int) {
    private var values = ByteArray(4096 * 3)
    private var bins = 0L
    private var hops = 0

    /** [count] bins from [newBins], low, mid, high each. */
    fun add(newBins: FloatArray, count: Int) {
        for (i in 0 until count) {
            // A bin goes to the hop it starts in, counted in frames so a 44.1 kHz hop (1102.5 frames) does not drift.
            val hop = (bins++ * framesPerBin * 1000 / (sampleRate.toLong() * HopBands.HOP_MILLIS)).toInt()
            if ((hop + 1) * 3 > values.size) values = values.copyOf(values.size * 2)
            for (band in 0 until 3) {
                // NaN lands on 0.
                val level = (newBins[i * 3 + band].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                if (level > (values[hop * 3 + band].toInt() and 0xFF)) values[hop * 3 + band] = level.toByte()
            }
            hops = hop + 1
        }
    }

    /** Low, mid, high of every hop, oldest first. */
    fun toArray(): ByteArray = values.copyOf(hops * 3)
}
