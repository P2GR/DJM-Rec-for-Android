package com.audiopro.djmrec.editor

import com.audiopro.djmrec.storage.LibraryTrack
import com.audiopro.djmrec.storage.MicMix
import java.io.Closeable
import kotlin.math.abs
import kotlin.math.max

/** Peak level (0-1) of every 100 ms hop of what is fed in, for waveforms. */
internal class HopPeaks(sampleRate: Int) {
    private val hopFrames = max(1, sampleRate / 10)
    private var peaks = FloatArray(4096)
    private var count = 0
    private var peak = 0.0
    private var framesInHop = 0

    fun add(samples: DoubleArray, channels: Int, frames: Int) {
        for (frame in 0 until frames) {
            for (channel in 0 until channels) peak = max(peak, abs(samples[frame * channels + channel]))
            if (++framesInHop == hopFrames) {
                if (count == peaks.size) peaks = peaks.copyOf(count * 2)
                peaks[count++] = peak.toFloat().coerceAtMost(1f)
                peak = 0.0
                framesInHop = 0
            }
        }
    }

    fun toArray(): FloatArray = peaks.copyOf(count)
}

/** What the editor knows about a set's phone-mic track after its analysis pass. */
class MicAnalysis internal constructor(
    val track: LibraryTrack,
    /** Peak level (0-1) of every 100 ms hop of the mic file, like [EditorAnalysis.hopPeaks]. */
    val hopPeaks: FloatArray,
    internal val windows: List<AlignWindow>,
    mix: MicMix
) {
    /** The editor's latest mix (lined up if it was not yet), so a recreated screen picks up where it was. */
    @Volatile var mix: MicMix = mix
        internal set
}

/** Reads the phone-mic file in step with the set during the editor's analysis pass. */
internal class MicAnalyzer(private val track: LibraryTrack, decoder: PcmDecoder, sampleRate: Int, spanFrames: Long) : Closeable {
    private val feed = MicFeed(decoder)
    private val peaks = HopPeaks(sampleRate)
    private val capture = AlignCapture(AlignParams(sampleRate), spanFrames)
    private var mono = DoubleArray(0)

    /** Reads as many mic frames as the set block [stereo] holds. */
    fun feed(stereo: DoubleArray, frames: Int) {
        if (mono.size < frames) mono = DoubleArray(frames)
        feed.read(mono, frames)
        peaks.add(mono, 1, frames)
        capture.feed(stereo, mono, frames)
    }

    fun windows(): List<AlignWindow> = capture.windows()

    fun result(mix: MicMix): MicAnalysis = MicAnalysis(track, peaks.toArray(), capture.windows(), mix)

    override fun close() = feed.close()
}
