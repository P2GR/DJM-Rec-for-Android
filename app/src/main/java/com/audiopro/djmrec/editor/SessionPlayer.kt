package com.audiopro.djmrec.editor

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.audiopro.djmrec.storage.LibraryRecording
import com.audiopro.djmrec.storage.LibraryTrack
import com.audiopro.djmrec.storage.MicMix
import java.io.Closeable
import kotlin.concurrent.thread
import kotlin.math.max

/**
 * Plays the editor session from any position: the set, the recorded [tracks] that are heard,
 * and the phone mic through its sections (the export's own [MicFeed] and [MicEnvelope]), each
 * at its listening gain, through the export's limiter. No trim, fades or loudness change. Control
 * it from the main thread; decoding and output run on one worker thread.
 */
internal class SessionPlayer(
    private val context: Context,
    private val recording: LibraryRecording,
    private val tracks: List<LibraryTrack>,
    private val micTrack: LibraryTrack?,
    private val sampleRate: Int
) {
    @Volatile private var envelope = MicEnvelope(emptyList(), sampleRate)
    /** Linear listening gain per source: the set, then [tracks], then the mic. */
    @Volatile private var gains = DoubleArray(tracks.size + 2) { 1.0 }
    private var offsetFrames = 0L
    private var worker: Thread? = null
    @Volatile private var stopRequested = false
    private val lock = Any()
    private var output: AudioTrack? = null
    private var startFrame = 0L
    private var stoppedAtFrame = 0L
    @Volatile private var generation = 0

    /** True while audio plays; false again once the set has played to its end. */
    @Volatile var playing = false
        private set

    /** Section edits apply to the next block; an offset change restarts playback where it is. */
    fun update(mix: MicMix) {
        envelope = MicEnvelope(mix.sections, sampleRate)
        val offset = MicFeed.offsetFrames(mix.offsetMicros, sampleRate)
        if (offset == offsetFrames) return
        offsetFrames = offset
        if (playing) play(positionMillis())
    }

    /**
     * New listening gains, in [gains]' order. Level changes apply to the next block; a track that
     * starts or stops being heard restarts playback where it is, so only heard tracks are decoded.
     */
    fun setGains(next: DoubleArray) {
        require(next.size == gains.size) { "one gain per source" }
        val reopen = tracks.indices.any { (gains[it + 1] > 0.0) != (next[it + 1] > 0.0) }
        gains = next
        if (reopen && playing) play(positionMillis())
    }

    fun play(fromMillis: Long) {
        stop()
        val from = EditMath.millisToFrames(fromMillis.coerceAtLeast(0), sampleRate)
        synchronized(lock) {
            startFrame = from
            stoppedAtFrame = from
        }
        stopRequested = false
        playing = true
        val offset = offsetFrames
        val run = ++generation
        worker = thread(name = "SessionPlayer") {
            runCatching { render(from, offset, run) }.onFailure { Log.w(TAG, "Session playback failed", it) }
            if (generation == run) playing = false
        }
    }

    fun pause() {
        synchronized(lock) { stoppedAtFrame = frameLocked() }
        stop()
    }

    fun positionMillis(): Long = synchronized(lock) { frameLocked() } * 1000 / sampleRate

    fun release() = stop()

    private fun frameLocked(): Long =
        output?.let { startFrame + (it.playbackHeadPosition.toLong() and 0xFFFFFFFFL) } ?: stoppedAtFrame

    private fun stop() {
        stopRequested = true
        // Pausing from this thread makes the worker's blocking write return.
        synchronized(lock) { output?.let { runCatching { it.pause() } } }
        worker?.join(1_000)
        worker = null
        playing = false
    }

    private fun render(from: Long, offset: Long, run: Int) {
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(sampleRate).setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(max(AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_FLOAT), BLOCK_FRAMES * 2 * 4 * 2))
            .build()
        var position = from
        fun live() = !stopRequested && generation == run
        val opened = mutableListOf<Closeable>()
        try {
            val heard = gains
            val set = PcmDecoders.open(context, recording.uri, recording.extension, from).also(opened::add)
            val stems = tracks.indices.filter { heard[it + 1] > 0.0 }.map { index ->
                index to PcmDecoders.open(context, tracks[index].uri, tracks[index].extension, from).also(opened::add)
            }
            val mic = micTrack?.let { MicFeed.open(context, it, from, offset).also(opened::add) }
            synchronized(lock) {
                if (!live()) return
                output = track
            }
            track.play()
            val raw = DoubleArray(BLOCK_FRAMES * max(2, set.channels))
            val mix = DoubleArray(BLOCK_FRAMES * 2)
            val stem = DoubleArray(BLOCK_FRAMES * 2)
            val micBlock = DoubleArray(BLOCK_FRAMES)
            val floats = FloatArray(BLOCK_FRAMES * 2)
            val limiter = OfflineLimiter(sampleRate, 2)
            while (live()) {
                val frames = set.read(raw, BLOCK_FRAMES)
                if (frames <= 0) break
                val gain = gains
                SetEditor.toStereo(raw, set.channels, mix, frames)
                for (i in 0 until frames * 2) mix[i] *= gain[0]
                for ((index, decoder) in stems) {
                    readStereo(decoder, raw, stem, frames)
                    val stemGain = gain[index + 1]
                    for (i in 0 until frames * 2) mix[i] += stem[i] * stemGain
                }
                if (mic != null) {
                    // Always read the mic, so it stays lined up if a section is added further on.
                    mic.read(micBlock, frames)
                    val micGain = gain[gain.size - 1]
                    for (i in 0 until frames) micBlock[i] *= micGain
                    envelope.mixInto(mix, micBlock, frames, position)
                }
                limiter.process(mix, frames)
                for (i in 0 until frames * 2) floats[i] = mix[i].toFloat()
                var written = 0
                while (written < frames * 2 && live()) {
                    val count = track.write(floats, written, frames * 2 - written, AudioTrack.WRITE_BLOCKING)
                    if (count < 0) return
                    written += count
                }
                position += frames
            }
            // Let the queued tail play out, then report the end.
            val deadline = System.nanoTime() + 2_000_000_000L
            while (live() && (track.playbackHeadPosition.toLong() and 0xFFFFFFFFL) < position - from &&
                System.nanoTime() < deadline) Thread.sleep(10)
        } finally {
            synchronized(lock) {
                // A worker that outlived its stop() must not touch the next one's state.
                if (generation == run) {
                    if (!stopRequested) stoppedAtFrame = position
                    output = null
                }
            }
            opened.forEach { runCatching { it.close() } }
            track.release()
        }
    }

    private companion object {
        const val TAG = "SessionPlayer"
        const val BLOCK_FRAMES = 4096
    }
}

/** Exactly [frames] frames of [decoder] as interleaved stereo, so a track stays in step with the set; silence after its end. */
internal fun readStereo(decoder: PcmDecoder, scratch: DoubleArray, stereo: DoubleArray, frames: Int) {
    val channels = max(1, decoder.channels)
    var filled = 0
    while (filled < frames) {
        val read = decoder.read(scratch, minOf(frames - filled, scratch.size / channels))
        if (read <= 0) break
        for (i in 0 until read) {
            val left = scratch[i * channels]
            stereo[(filled + i) * 2] = left
            stereo[(filled + i) * 2 + 1] = if (channels > 1) scratch[i * channels + 1] else left
        }
        filled += read
    }
    java.util.Arrays.fill(stereo, filled * 2, frames * 2, 0.0)
}
