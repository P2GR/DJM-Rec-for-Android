package com.audiopro.djmrec.editor

import android.content.Context
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.audiopro.djmrec.playback.PlaybackFocus
import com.audiopro.djmrec.storage.LibraryRecording
import com.audiopro.djmrec.storage.LibraryTrack
import com.audiopro.djmrec.storage.MicMix
import kotlin.concurrent.thread
import kotlin.math.max

/**
 * Plays the editor session from any position: the set, the recorded [tracks] that are heard,
 * and the phone mic through its sections (the export's own [SetMixer]), each at its listening
 * gain, through the export's limiter. No trim, fades or loudness change. Control
 * it from the main thread; decoding and output run on one worker thread.
 */
internal class SessionPlayer(
    private val context: Context,
    private val recording: LibraryRecording,
    private val tracks: List<LibraryTrack>,
    private val mic: MicAnalysis?,
    private val sampleRate: Int
) {
    @Volatile private var envelope = MicEnvelope(emptyList(), sampleRate)
    /** Linear listening gain per source: the set, then [tracks], then the mic. */
    @Volatile private var gains = DoubleArray(tracks.size + 2) { 1.0 }
    private var mix = MicMix()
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

    /**
     * Section edits apply to the next block; another offset, or the music in or out of the mic, restarts
     * playback where it is. [atMillis] is where the user is looking, so the clean mic is made there first.
     */
    fun update(next: MicMix, atMillis: Long) {
        val reopen = next.copy(sections = mix.sections) != mix
        mix = next
        envelope = MicEnvelope(next.sections, sampleRate)
        if (reopen && playing) play(positionMillis()) else hearClean(atMillis)
    }

    /** Has the clean mic made for the mix, from [millis] first; null while the music stays in. */
    private fun hearClean(millis: Long): CleanMic? {
        val sections = if (mix.withoutMusic) mix.sections else emptyList()
        mic?.clean?.hear(sections, MicFeed.offsetFrames(mix.offsetMicros, sampleRate), millis)
        return mic?.clean?.takeIf { mix.withoutMusic }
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
        val offset = MicFeed.offsetFrames(mix.offsetMicros, sampleRate)
        val clean = hearClean(fromMillis)
        val run = ++generation
        worker = thread(name = "SessionPlayer") {
            runCatching { render(from, offset, clean, run) }.onFailure { Log.w(TAG, "Session playback failed", it) }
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

    private fun render(from: Long, offset: Long, clean: CleanMic?, run: Int) {
        val track = AudioTrack.Builder()
            .setAudioAttributes(PlaybackFocus.MUSIC)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(sampleRate).setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(max(AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_FLOAT), BLOCK_FRAMES * 2 * 4 * 2))
            .build()
        var position = from
        fun live() = !stopRequested && generation == run
        var opened: SetMixer? = null
        try {
            val mixer = SetMixer.open(context, recording, tracks, from, { gains }, { envelope }, live = true,
                openMic = mic?.let { { MicFeed.open(context, it.track, from, offset, clean) } })
            opened = mixer
            synchronized(lock) {
                if (!live()) return
                output = track
            }
            track.play()
            val mix = DoubleArray(BLOCK_FRAMES * 2)
            val floats = FloatArray(BLOCK_FRAMES * 2)
            val limiter = OfflineLimiter(sampleRate, 2)
            while (live()) {
                val frames = mixer.read(mix, BLOCK_FRAMES)
                if (frames <= 0) break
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
            opened?.close()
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
