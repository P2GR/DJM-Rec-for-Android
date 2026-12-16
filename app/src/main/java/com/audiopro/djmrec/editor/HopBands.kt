package com.audiopro.djmrec.editor

import java.io.Closeable
import kotlin.math.max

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
 * The recorder's 3-band levels (low, mid, high: rekordbox PWV7 byte / 128) of every 100 ms hop
 * of what is fed in, regenerated from the file in the editor's one decoding pass.
 */
internal class HopBands(sampleRate: Int) : Closeable {
    private var handle = NativeWaveform.open(sampleRate).also { check(it != 0L) { "could not start the waveform analyzer" } }
    private val pool = BandPool(max(1, sampleRate / 10), NativeWaveform.framesPerBin(handle))
    private val bins = FloatArray(MAX_BINS * 3)

    /** [frames] of [channels] interleaved samples; a block of up to about 3 s (511 bins). */
    fun add(samples: DoubleArray, channels: Int, frames: Int) {
        val count = NativeWaveform.push(handle, samples, channels, frames, bins)
        check(count >= 0) { "waveform analyzer refused a block of $frames frames" }
        pool.add(bins, count)
    }

    fun toArray(): FloatArray = pool.toArray()

    override fun close() {
        if (handle != 0L) NativeWaveform.close(handle)
        handle = 0L
    }

    private companion object {
        const val MAX_BINS = 512
    }
}

/** Pools analyzer bins of [framesPerBin] frames into hops of [hopFrames], each band at its loudest bin. */
internal class BandPool(private val hopFrames: Int, private val framesPerBin: Int) {
    private var values = FloatArray(4096 * 3)
    private var bins = 0L
    private var hops = 0

    /** [count] bins from [newBins], low, mid, high each. */
    fun add(newBins: FloatArray, count: Int) {
        for (i in 0 until count) {
            val hop = (bins++ * framesPerBin / hopFrames).toInt()
            if ((hop + 1) * 3 > values.size) values = values.copyOf(values.size * 2)
            for (band in 0 until 3) values[hop * 3 + band] = max(values[hop * 3 + band], newBins[i * 3 + band])
            hops = hop + 1
        }
    }

    /** Low, mid, high of every hop, oldest first. */
    fun toArray(): FloatArray = values.copyOf(hops * 3)
}
