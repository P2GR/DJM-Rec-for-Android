package com.audiopro.djmrec.editor

import android.content.Context
import com.audiopro.djmrec.storage.LibraryRecording
import com.audiopro.djmrec.storage.LibraryTrack
import com.audiopro.djmrec.storage.MicSection
import java.io.Closeable
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * How loud the phone mic is at each frame of the set: the section's gain with raised-cosine
 * fades of its fadeMillis at both ends, and silence outside sections. Where two sections touch,
 * such as after a split, the gain glides from one to the other instead of dropping out. The export
 * and the player both mix through this, so what plays is what gets exported.
 */
internal class MicEnvelope(sections: List<MicSection>, sampleRate: Int) {
    private val sorted = sections.sortedBy { it.startMillis }
    private val starts = LongArray(sorted.size) { EditMath.millisToFrames(sorted[it].startMillis, sampleRate) }
    private val ends = LongArray(sorted.size) { EditMath.millisToFrames(sorted[it].endMillis, sampleRate) }
    private val gains = DoubleArray(sorted.size) { EditMath.dbToLinear(sorted[it].gainDb.toDouble()) }
    private val fades = LongArray(sorted.size) {
        min(EditMath.millisToFrames(sorted[it].fadeMillis, sampleRate), (ends[it] - starts[it]) / 2)
    }

    /** First frame after the last section: the mic adds nothing from here on. */
    val endFrame: Long = ends.maxOrNull() ?: 0L

    /** Linear mic gain at set [frame]. */
    fun gainAt(frame: Long): Double {
        for (i in starts.indices) if (frame >= starts[i] && frame < ends[i]) return gain(i, frame)
        return 0.0
    }

    private fun gain(i: Int, frame: Long): Double {
        val from = if (i > 0 && ends[i - 1] == starts[i]) gains[i - 1] else 0.0
        val rise = from + (gains[i] - from) * EditMath.fadeCurve(frame - starts[i], fades[i])
        val joined = i < starts.lastIndex && ends[i] == starts[i + 1]
        return if (joined) rise else rise * EditMath.fadeCurve(ends[i] - 1 - frame, fades[i])
    }

    /**
     * Adds [mic] (mono, already lined up with the set) at the envelope's gain to both channels of
     * the interleaved stereo block [stereo], whose first frame is set frame [startFrame].
     */
    fun mixInto(stereo: DoubleArray, mic: DoubleArray, frames: Int, startFrame: Long) {
        val blockEnd = startFrame + frames
        // Overlapping sections (never made by the editor) count once, through the first.
        var covered = startFrame
        for (i in starts.indices) {
            val from = max(starts[i], covered)
            val to = min(ends[i], blockEnd)
            if (to <= from) continue
            for (frame in from until to) {
                val index = (frame - startFrame).toInt()
                val value = mic[index] * gain(i, frame)
                stereo[index * 2] += value
                stereo[index * 2 + 1] += value
            }
            covered = to
        }
    }
}

/**
 * The phone-mic track lined up with the set: frame n of what it reads is set frame
 * startFrame + n, shifted by the mic's offset. Silence where the mic file has no audio.
 */
internal class MicFeed(private val decoder: PcmDecoder, private var leadingSilence: Long = 0) : Closeable {
    private var raw = DoubleArray(0)

    /** Fills [mono] with the next [frames] frames (the first channel of the mic file). */
    fun read(mono: DoubleArray, frames: Int) {
        var filled = 0
        while (filled < frames && leadingSilence > 0) {
            mono[filled++] = 0.0
            leadingSilence--
        }
        if (raw.size < frames * 2) raw = DoubleArray(frames * 2)
        while (filled < frames) {
            val read = decoder.read(raw, min(frames - filled, raw.size / max(1, decoder.channels)))
            if (read <= 0) break
            val channels = max(1, decoder.channels)
            for (i in 0 until read) mono[filled + i] = raw[i * channels]
            filled += read
        }
        java.util.Arrays.fill(mono, filled, frames, 0.0)
    }

    override fun close() = decoder.close()

    companion object {
        fun offsetFrames(offsetMicros: Long?, sampleRate: Int): Long =
            ((offsetMicros ?: 0L) * sampleRate / 1_000_000.0).roundToLong()

        /**
         * The mic of [track] from set frame [setFrame] on; the mic hears the set [offsetFrames] late. With [clean]
         * without the music, which is silent where it is not made yet unless [waiting] says to wait for it.
         */
        fun open(context: Context, track: LibraryTrack, setFrame: Long, offsetFrames: Long, clean: CleanMic?,
                 waiting: () -> Boolean = { false }): MicFeed {
            val micFrame = setFrame + offsetFrames
            val start = max(0L, micFrame)
            return MicFeed(clean?.open(start, waiting) ?: PcmDecoders.open(context, track.uri, track.extension, start), max(0L, -micFrame))
        }
    }
}

/**
 * The set, its recorded tracks and the phone mic, read in step and added up to stereo. The player
 * and the export both read through this, so what plays is what gets exported. The set's file sets
 * the length, also when only its tracks are heard.
 */
internal class SetMixer(
    private val set: PcmDecoder,
    /** The tracks that are heard, by their place in [gains]. */
    private val tracks: Map<Int, PcmDecoder>,
    private val mic: MicFeed?,
    /** Set frame the next read starts at. */
    private var position: Long,
    /** Linear gains, asked for every block: the set, the tracks, then the mic. */
    private val gains: () -> DoubleArray,
    private val envelope: () -> MicEnvelope,
    /** Sections can still change: read the mic past the last one too, so it stays lined up. */
    private val live: Boolean = false
) : PcmDecoder {
    override val sampleRate: Int get() = set.sampleRate
    override val channels: Int = 2
    override val bitsPerSample: Int get() = max(set.bitsPerSample, tracks.values.maxOfOrNull { it.bitsPerSample } ?: 0)
    private var raw = DoubleArray(0)
    private var track = DoubleArray(0)
    private var micBlock = DoubleArray(0)
    private var lastGains: DoubleArray? = null

    override fun read(destination: DoubleArray, maxFrames: Int): Int {
        if (track.size < maxFrames * 2) {
            raw = DoubleArray(maxFrames * max(2, set.channels))
            track = DoubleArray(maxFrames * 2)
            micBlock = DoubleArray(maxFrames)
        }
        val frames = set.read(raw, maxFrames)
        if (frames <= 0) return 0
        val to = gains()
        val from = lastGains ?: to
        lastGains = to
        SetEditor.toStereo(raw, set.channels, track, frames)
        java.util.Arrays.fill(destination, 0, frames * 2, 0.0)
        add(destination, frames, from[0], to[0])
        for ((index, decoder) in tracks) {
            readStereo(decoder, raw, track, frames)
            add(destination, frames, from[index], to[index])
        }
        val envelope = envelope()
        if (mic != null && (live || position < envelope.endFrame)) {
            mic.read(micBlock, frames)
            for (i in 0 until frames) micBlock[i] *= to.last()
            envelope.mixInto(destination, micBlock, frames, position)
        }
        position += frames
        return frames
    }

    /** Adds [track] to [mix], gliding from the last block's gain so a moved volume does not click. */
    private fun add(mix: DoubleArray, frames: Int, from: Double, to: Double) {
        val step = (to - from) / frames
        for (frame in 0 until frames) {
            val gain = from + step * frame
            mix[frame * 2] += track[frame * 2] * gain
            mix[frame * 2 + 1] += track[frame * 2 + 1] * gain
        }
    }

    override fun close() {
        (tracks.values + set + listOfNotNull(mic)).forEach { runCatching { it.close() } }
    }

    companion object {
        /** Everything from set frame [startFrame] on; a track whose gain is 0 now is not opened. */
        fun open(
            context: Context, recording: LibraryRecording, tracks: List<LibraryTrack>, startFrame: Long,
            gains: () -> DoubleArray, envelope: () -> MicEnvelope, live: Boolean = false, openMic: (() -> MicFeed)?
        ): SetMixer {
            val heard = gains()
            val opened = mutableListOf<Closeable>()
            try {
                val set = PcmDecoders.open(context, recording.uri, recording.extension, startFrame).also(opened::add)
                val stems = tracks.indices.filter { heard[it + 1] > 0.0 }.associate { index ->
                    val track = tracks[index]
                    index + 1 to runCatching { PcmDecoders.open(context, track.uri, track.extension, startFrame) }
                        .getOrElse { throw IOException("could not read track ${track.displayName}: ${it.message}") }.also(opened::add)
                }
                val feed = openMic?.let { open ->
                    runCatching(open).getOrElse { error -> throw IOException("could not read the phone mic file: ${error.message}") }
                }
                return SetMixer(set, stems, feed, startFrame, gains, envelope, live)
            } catch (error: Throwable) {
                opened.forEach { runCatching { it.close() } }
                throw error
            }
        }
    }
}
