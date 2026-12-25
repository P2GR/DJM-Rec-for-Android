package com.audiopro.djmrec.editor

import android.content.Context
import android.net.Uri
import android.util.Log
import com.audiopro.djmrec.storage.LibraryRecording
import com.audiopro.djmrec.storage.LibraryTrack
import com.audiopro.djmrec.storage.MicSection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Subtracts the set from the phone mic, see MusicRemover.h. */
internal object NativeMusicRemover {
    init {
        System.loadLibrary("djmrec_audio")
    }

    /** Frames in a window, about 10 s. */
    external fun windowFrames(sampleRate: Int): Int

    /** Takes the music out of a window of [mic], in place, and fades it in and out; false when memory ran out. */
    external fun clean(sampleRate: Int, left: FloatArray, right: FloatArray, mic: FloatArray): Boolean
}

/**
 * The phone mic without the set's music, for the player and the export. It is made in the background,
 * only where the mic is heard and first from where it is being read, and kept in memory. It is made in
 * windows that overlap by half and add up: window k holds hops k - 1 and k of the mic file.
 */
internal class CleanMic(
    private val sampleRate: Int,
    /** Frames in a hop, half a window. */
    private val hop: Int,
    /** Windows to make ahead and keep. */
    private val keep: Int,
    private val workers: Int,
    /** A window as 16-bit sound that fades in and out. */
    private val make: (window: Long) -> ShortArray
) {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    /** The windows of the parts that are heard, in order. */
    private var needed = emptyList<Long>()
    /** The hop the mic is read at. */
    private var current = 0L
    /** What to make and keep of [needed], most urgent first. */
    private var wanted = emptyList<Long>()
    private val done = HashMap<Long, ShortArray>()
    private val busy = HashSet<Long>()
    private var running = 0
    private val _progress = MutableStateFlow(1f)

    /** How much of what is wanted is made (0-1). */
    val progress: StateFlow<Float> = _progress.asStateFlow()

    /**
     * The mic is heard in [sections] of the set, each [offsetFrames] later in the mic's file, and is wanted from
     * [fromMillis] first. Without sections the work stops and its memory is freed.
     */
    fun hear(sections: List<MicSection>, offsetFrames: Long = 0, fromMillis: Long = 0) = lock.withLock {
        fun hopAt(millis: Long) = Math.floorDiv(EditMath.millisToFrames(millis, sampleRate) + offsetFrames, hop.toLong())
        needed = sections.flatMap { hopAt(it.startMillis)..hopAt(it.endMillis) + 1 }.distinct()
        current = hopAt(fromMillis)
        done.values.removeAll { it === FAILED } // another try
        plan()
    }

    /** Decides what is wanted, drops the rest and puts workers on what is missing. Needs the [lock]. */
    private fun plan() {
        val (behind, ahead) = needed.partition { it < current }
        wanted = (ahead + behind).take(keep)
        done.keys.retainAll(wanted.toSet())
        val missing = wanted.count { it !in done }
        while (running < min(workers, missing)) {
            running++
            thread(name = "CleanMic") { work() }
        }
        // One is always on its way while a section longer than what is kept plays.
        _progress.value = if (missing < 2) 1f else 1f - missing.toFloat() / wanted.size
        changed.signalAll()
    }

    private fun work() {
        while (true) {
            val window = lock.withLock {
                val next = wanted.firstOrNull { it !in done && it !in busy }
                if (next == null) {
                    running--
                    return
                }
                busy += next
                next
            }
            val sound = runCatching { make(window) }.onFailure { Log.w(TAG, "Could not take the music out of the mic", it) }
            lock.withLock {
                busy -= window
                done[window] = sound.getOrDefault(FAILED)
                plan()
            }
        }
    }

    /** What is made of [window], for a reader at hop [at]: null when it is not needed or, unless [waiting], not made yet. */
    private fun sound(window: Long, at: Long, waiting: () -> Boolean): ShortArray? = lock.withLock {
        while (true) {
            // The reader moved on, or the player asked for another place while an export waits here.
            if (at != current) {
                current = at
                plan()
            }
            if (window !in wanted || window in done || !waiting()) break
            changed.await(100, TimeUnit.MILLISECONDS)
        }
        val sound = done[window]
        if (sound === FAILED && waiting()) throw IOException("could not take the music out of the phone mic")
        sound.takeIf { it !== FAILED }
    }

    /**
     * Reads the clean mic from frame [start] of the mic file on. It is silent where it is not heard, and where it
     * is not made yet, unless [waiting] says to wait for that.
     */
    fun open(start: Long, waiting: () -> Boolean): PcmDecoder = Reader(start, waiting)

    private inner class Reader(private var position: Long, private val waiting: () -> Boolean) : PcmDecoder {
        override val sampleRate: Int get() = this@CleanMic.sampleRate
        override val channels: Int get() = 1
        override val bitsPerSample: Int get() = 16
        // How far the two windows that sound here are faded in: one that is made late must not click.
        private var ending = 1.0
        private var beginning = 1.0

        override fun read(destination: DoubleArray, maxFrames: Int): Int {
            val at = (position % hop).toInt()
            val frames = min(maxFrames, hop - at)
            val here = position / hop
            if (at == 0) {
                ending = beginning
                beginning = 1.0
            }
            java.util.Arrays.fill(destination, 0, frames, 0.0)
            ending = add(sound(here, here, waiting), hop + at, ending, destination, frames)
            beginning = add(sound(here + 1, here, waiting), at, beginning, destination, frames)
            position += frames
            return frames
        }

        private fun add(sound: ShortArray?, at: Int, from: Double, destination: DoubleArray, frames: Int): Double {
            if (sound == null) return 0.0
            for (i in 0 until frames) destination[i] += sound[at + i] / 32767.0 * (from + (1.0 - from) * i / frames)
            return 1.0
        }

        override fun close() = Unit
    }

    companion object {
        private const val TAG = "CleanMic"
        private const val BLOCK_FRAMES = 4096
        /** About 4 minutes at 48 kHz, 48 MB. */
        private const val KEEP_FRAMES = 24_000_000
        private val FAILED = ShortArray(0)

        /** For the phone mic [mic] of [recording], which hears the set [offsetMicros] late. */
        fun of(context: Context, recording: LibraryRecording, mic: LibraryTrack, sampleRate: Int, offsetMicros: Long): CleanMic {
            val size = NativeMusicRemover.windowFrames(sampleRate)
            val hop = size / 2
            // MusicRemover wants the set 20 ms before the mic hears it.
            val early = sampleRate / 50 - MicFeed.offsetFrames(offsetMicros, sampleRate)
            val workers = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 3)
            return CleanMic(sampleRate, hop, KEEP_FRAMES / size, workers) { window ->
                val start = (window - 1) * hop
                val left = FloatArray(size)
                val right = FloatArray(size)
                val heard = FloatArray(size)
                readInto(context, recording.uri, recording.extension, start + early, left, right)
                readInto(context, mic.uri, mic.extension, start, heard, null)
                if (!NativeMusicRemover.clean(sampleRate, left, right, heard)) throw IOException("no memory for a window")
                ShortArray(size) { (heard[it] * 32767f).roundToInt().toShort() }
            }
        }

        /** Fills [left] and, when given, [right] from frame [start] of a file on; silent where the file has no sound. */
        private fun readInto(context: Context, uri: Uri, extension: String, start: Long, left: FloatArray, right: FloatArray?) {
            PcmDecoders.open(context, uri, extension, max(0L, start)).use { decoder ->
                val block = DoubleArray(BLOCK_FRAMES * max(2, decoder.channels))
                var filled = max(0L, -start).toInt()
                while (filled < left.size) {
                    val frames = decoder.read(block, min(BLOCK_FRAMES, left.size - filled))
                    if (frames <= 0) break
                    val channels = decoder.channels
                    for (i in 0 until frames) {
                        left[filled + i] = block[i * channels].toFloat()
                        if (right != null) right[filled + i] = block[i * channels + min(1, channels - 1)].toFloat()
                    }
                    filled += frames
                }
            }
        }
    }
}
