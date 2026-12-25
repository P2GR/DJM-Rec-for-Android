package com.audiopro.djmrec.editor

import com.audiopro.djmrec.storage.LibraryTrack
import com.audiopro.djmrec.storage.MicMix
import com.audiopro.djmrec.storage.MicMixStore
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.roundToInt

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

    /** The peaks of the first [frames] frames, silent past what was fed, so the mic lane lasts exactly as long as the set. */
    fun toArray(frames: Long): FloatArray = peaks.copyOf(count).copyOf((frames / hopFrames).toInt())
}

/** What the editor knows about a set's phone-mic track after its analysis pass. */
class MicAnalysis internal constructor(
    val track: LibraryTrack,
    /** Peak level (0-1) of every 100 ms hop of the mic file. */
    val hopPeaks: FloatArray,
    /** How late the mic hears the set, as lined up from the two files; null when they would not line up. */
    val autoOffsetMicros: Long?
) {
    /** The editor's latest mix (lined up if it was not yet), so a recreated screen picks up where it was. */
    @Volatile var mix: MicMix = MicMix()
        internal set

    /** The mic without the set's music; null when the two would not line up. */
    internal var clean: CleanMic? = null

    /** Level a new section starts at. */
    val sectionGainDb: Float by lazy { sectionGainDb(hopPeaks) }
}

/**
 * The gain, in whole dB, that puts the mic's loud moments at -6 dBFS peaks: a quiet room is heard
 * over the set and a hot mic does not drown it. The loudest 0.5% is left out, so a knock on the
 * phone does not set the level.
 */
internal fun sectionGainDb(hopPeaks: FloatArray): Float {
    val loud = hopPeaks.sortedArray().getOrElse(((hopPeaks.size - 1) * 0.995).toInt()) { 0f }
    if (loud <= 0f) return MicMixStore.DEFAULT_GAIN_DB
    return (-6 - 20 * log10(loud)).roundToInt().toFloat().coerceIn(-12f, 18f)
}

/** The phone mic's waveform and line-up, from the set's and the mic's analysis passes, each on its own thread. */
internal class MicAnalyzer(val track: LibraryTrack, sampleRate: Int, spanFrames: Long) {
    private val peaks = HopPeaks(sampleRate)
    private val capture = AlignCapture(AlignParams(sampleRate), spanFrames)
    private var mono = DoubleArray(0)

    /** The set's side of the line-up. */
    fun feedSet(stereo: DoubleArray, frames: Int) = capture.feedSet(stereo, frames)

    /** The next [frames] frames of the mic file, of which only the first channel is used. */
    fun feedMic(block: DoubleArray, channels: Int, frames: Int) {
        if (mono.size < frames) mono = DoubleArray(frames)
        for (frame in 0 until frames) mono[frame] = block[frame * channels]
        peaks.add(mono, 1, frames)
        capture.feedMic(mono, frames)
    }

    /** Lining up takes a few seconds, so it runs once here and the result is kept, cached with the rest. */
    suspend fun result(setFrames: Long): MicAnalysis = MicAnalysis(track, peaks.toArray(setFrames), MicAligner.offsetMicros(capture.windows()))
}
