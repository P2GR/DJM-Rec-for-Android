package com.audiopro.djmrec.editor

import android.content.Context
import android.net.Uri
import android.util.Log
import com.audiopro.djmrec.audio.RecordingFormat
import com.audiopro.djmrec.storage.LibraryRecording
import com.audiopro.djmrec.storage.LibraryTrack
import com.audiopro.djmrec.storage.MicMix
import com.audiopro.djmrec.storage.MicMixStore
import com.audiopro.djmrec.storage.PhoneMicTrack
import com.audiopro.djmrec.storage.RecordingLibrary
import com.audiopro.djmrec.storage.RecordingOutputManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.random.Random

/** Result of one decoding pass over a recording, reused for every edit of it. */
class EditorAnalysis internal constructor(
    val recording: LibraryRecording,
    val sampleRate: Int,
    /** Channels in the source; the editor always writes stereo. */
    val sourceChannels: Int,
    val bitsPerSample: Int,
    val totalFrames: Long,
    /** The recorder's 3-band waveform: low, mid and high (0-255) of every [HopBands.HOP_MILLIS] hop. */
    val hopBands: ByteArray,
    internal val meter: LoudnessMeter,
    /** The phone-mic track, when the set has one the editor could read. */
    val mic: MicAnalysis? = null,
    /** The set has a phone-mic file, but it could not be read or does not match the set. */
    val micUnreadable: Boolean = false,
    /** Every other recorded track of the set (mixer channels), in file order. */
    val tracks: List<TrackAnalysis> = emptyList()
) {
    val durationMillis: Long get() = totalFrames * 1000 / sampleRate

    val samplePeak: Double get() = meter.samplePeak

    /** Integrated loudness of the kept range, or null if it is silent. */
    fun loudnessLufs(startMillis: Long, endMillis: Long): Double? =
        meter.integratedLufs(
            (startMillis / LoudnessMeter.HOP_MILLIS).toInt(),
            (endMillis / LoudnessMeter.HOP_MILLIS).toInt()
        )
}

/** A recorded track next to the set, with its 3-band waveform; null when it cannot be read or runs at another rate. */
class TrackAnalysis internal constructor(val track: LibraryTrack, val hopBands: ByteArray?)

sealed interface EditorState {
    /** The read set, in every state that has one. */
    val analysis: EditorAnalysis? get() = null

    data object Idle : EditorState
    data class Analyzing(val recording: LibraryRecording, val progress: Float) : EditorState
    data class Ready(override val analysis: EditorAnalysis) : EditorState
    data class Exporting(override val analysis: EditorAnalysis, val progress: Float) : EditorState
    data class Exported(override val analysis: EditorAnalysis, val uri: Uri, val displayName: String) : EditorState
    data class Failed(val message: String, override val analysis: EditorAnalysis?) : EditorState
}

/**
 * Post-set editor session: one analysis pass (waveform overview, loudness, exact length), then
 * an export that trims, fades, normalizes loudness and writes a new MP3/WAV/FLAC next to the
 * original, which is never modified. Work runs on a process scope, so leaving the screen does
 * not cancel an export.
 */
object SetEditor {
    private const val TAG = "SetEditor"
    private const val BLOCK_FRAMES = 4096

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow<EditorState>(EditorState.Idle)
    val state: StateFlow<EditorState> = _state.asStateFlow()
    private var job: Job? = null

    /** The set open in the editor until [close]; it outlives a recreated screen, such as after a rotation. */
    var recording: LibraryRecording? = null
        private set

    fun open(context: Context, recording: LibraryRecording) {
        val appContext = context.applicationContext
        close()
        this.recording = recording
        _state.value = EditorState.Analyzing(recording, 0f)
        job = scope.launch {
            runCatching { analyze(appContext, recording) }
                .onSuccess { _state.value = EditorState.Ready(it) }
                .onFailure { error ->
                    if (error is CancellationException) return@onFailure
                    Log.e(TAG, "Analysis failed", error)
                    _state.value = EditorState.Failed("Could not read this set: ${error.message ?: "unsupported file"}", null)
                }
        }
    }

    fun export(context: Context, analysis: EditorAnalysis, settings: EditSettings) {
        val appContext = context.applicationContext
        job?.cancel()
        _state.value = EditorState.Exporting(analysis, 0f)
        job = scope.launch {
            runCatching { render(appContext, analysis, settings) }
                .onSuccess { (uri, name) -> _state.value = EditorState.Exported(analysis, uri, name) }
                .onFailure { error ->
                    if (error is CancellationException) {
                        _state.value = EditorState.Ready(analysis)
                        return@onFailure
                    }
                    Log.e(TAG, "Export failed", error)
                    _state.value = EditorState.Failed("Export failed: ${error.message ?: "write error"}", analysis)
                }
        }
    }

    /** Back to editing after an export finished or failed. */
    fun backToEditing() {
        when (val current = _state.value) {
            is EditorState.Exported -> _state.value = EditorState.Ready(current.analysis)
            is EditorState.Failed -> _state.value = current.analysis?.let { EditorState.Ready(it) } ?: EditorState.Idle
            else -> Unit
        }
    }

    fun cancel() {
        job?.cancel()
    }

    fun close() {
        job?.cancel()
        job = null
        _state.value.analysis?.mic?.clean?.hear(emptyList())
        recording = null
        _state.value = EditorState.Idle
    }

    private suspend fun analyze(context: Context, recording: LibraryRecording): EditorAnalysis {
        val analysis = AnalysisCache.read(context, recording)
            ?: readSet(context, recording).also { AnalysisCache.write(context, recording, it) }
        analysis.mic?.let { mic ->
            mic.mix = lineUp(context, recording, mic.autoOffsetMicros)
            mic.clean = mic.autoOffsetMicros?.let { CleanMic.of(context, recording, mic.track, analysis.sampleRate, it) }
        }
        return analysis
    }

    private suspend fun readSet(context: Context, recording: LibraryRecording): EditorAnalysis = coroutineScope {
        PcmDecoders.open(context, recording.uri, recording.extension).use { decoder ->
            val rate = decoder.sampleRate
            val meter = LoudnessMeter(rate, 2)
            val bands = HopBands(rate)
            val expectedFrames = max(1L, recording.duration * rate / 1000)
            val micTrack = PhoneMicTrack.find(recording)
            // Every track, the mic too, is read on its own thread while the set is read here.
            val tracks = recording.partTracks.filter { it != micTrack }
                .map { track -> async { TrackAnalysis(track, trackBands(context, track, rate)) } }
            val mic = micTrack?.let { MicAnalyzer(it, rate, expectedFrames) }
            val micRead = mic?.let { async { readMic(context, it, rate) } }
            try {
                val source = DoubleArray(BLOCK_FRAMES * max(1, decoder.channels))
                val stereo = DoubleArray(BLOCK_FRAMES * 2)
                var total = 0L
                var lastProgress = 0f
                while (true) {
                    coroutineContext.ensureActive()
                    val frames = decoder.read(source, BLOCK_FRAMES)
                    if (frames <= 0) break
                    toStereo(source, decoder.channels, stereo, frames)
                    meter.process(stereo, frames)
                    bands.add(stereo, 2, frames)
                    mic?.feedSet(stereo, frames)
                    total += frames
                    val progress = (total.toFloat() / expectedFrames).coerceAtMost(0.99f)
                    if (progress - lastProgress >= 0.01f) {
                        lastProgress = progress
                        _state.value = EditorState.Analyzing(recording, progress)
                    }
                }
                if (total == 0L) throw java.io.IOException("the file holds no audio")
                val micAnalysis = mic?.takeIf { micRead?.await() == true }?.result(total)
                EditorAnalysis(
                    recording, rate, decoder.channels, decoder.bitsPerSample, total,
                    bands.toArray(), meter, micAnalysis, micUnreadable = micTrack != null && micAnalysis == null,
                    tracks = tracks.awaitAll()
                )
            } finally {
                bands.close()
            }
        }
    }

    /** 3-band waveform of [track], or null when it cannot be read or does not run at the set's [rate]. */
    private suspend fun trackBands(context: Context, track: LibraryTrack, rate: Int): ByteArray? = try {
        PcmDecoders.open(context, track.uri, track.extension).use { decoder ->
            if (decoder.sampleRate != rate) throw java.io.IOException("it runs at ${decoder.sampleRate} Hz, the set at $rate Hz")
            val channels = max(1, decoder.channels)
            HopBands(rate).use { bands ->
                val block = DoubleArray(BLOCK_FRAMES * channels)
                while (true) {
                    coroutineContext.ensureActive()
                    val frames = decoder.read(block, BLOCK_FRAMES)
                    if (frames <= 0) break
                    bands.add(block, channels, frames)
                }
                bands.toArray()
            }
        }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Log.w(TAG, "Track ${track.displayName} unreadable; showing it without a waveform", error)
        null
    }

    /** Reads the mic file into [mic]; false when it cannot be read or does not run at the set's [rate]. */
    private suspend fun readMic(context: Context, mic: MicAnalyzer, rate: Int): Boolean = try {
        PcmDecoders.open(context, mic.track.uri, mic.track.extension).use { decoder ->
            if (decoder.sampleRate != rate) throw java.io.IOException("the mic file runs at ${decoder.sampleRate} Hz, the set at $rate Hz")
            val channels = max(1, decoder.channels)
            val block = DoubleArray(BLOCK_FRAMES * channels)
            while (true) {
                coroutineContext.ensureActive()
                val frames = decoder.read(block, BLOCK_FRAMES)
                if (frames <= 0) break
                mic.feedMic(block, channels, frames)
            }
        }
        true
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Log.w(TAG, "Phone mic file unreadable; editing without it", error)
        false
    }

    /** The stored mic mix; lined up and saved first if it never was. */
    private fun lineUp(context: Context, recording: LibraryRecording, autoOffsetMicros: Long?): MicMix {
        val mix = MicMixStore.read(context, recording.uri)
        if (mix.offsetMicros != null || autoOffsetMicros == null) return mix
        return mix.copy(offsetMicros = autoOffsetMicros).also { lined ->
            runCatching { MicMixStore.write(context, recording.uri, lined) }.onFailure { Log.w(TAG, "Could not save the mic offset", it) }
        }
    }

    private suspend fun render(context: Context, analysis: EditorAnalysis, settings: EditSettings): Pair<Uri, String> {
        val recording = analysis.recording
        val keptEnd = minOf(settings.trimEndMillis, analysis.durationMillis)
        val name = editedName(recording.title, settings.format)
        val tracks = if (settings.includeTracks) recording.partTracks else emptyList()
        // Nobody measured the remix yet: a loudness target needs one read of it first.
        val measure = settings.remix != null && settings.targetLufs != null
        val firstFile = if (measure) 1 else 0
        val steps = firstFile + 1f + tracks.size
        val bits = if (analysis.bitsPerSample >= 24) 24 else 16
        val rate = settings.sampleRate?.takeIf { it < analysis.sampleRate } ?: analysis.sampleRate
        // The mic sections go into the set before trim, level and limiter, so all of those apply to the mix.
        val mic = analysis.mic?.let { it.track to MicMixStore.read(context, recording.uri) }?.takeIf { it.second.sections.isNotEmpty() }
        val sections = mic?.second?.sections.orEmpty()
        val envelope = MicEnvelope(sections, analysis.sampleRate)
        val remix = settings.remix.orEmpty()
        val gains = doubleArrayOf(if (settings.remix == null) 1.0 else 0.0) + remix.map { EditMath.dbToLinear(it.second.toDouble()) } + 1.0
        val micOffset = MicFeed.offsetFrames(mic?.second?.offsetMicros, analysis.sampleRate)
        val clean = analysis.mic?.clean?.takeIf { mic?.second?.withoutMusic == true }
        // Taking the music out is slow: only for what the trim keeps.
        clean?.hear(sections.map {
            it.copy(startMillis = max(it.startMillis, settings.trimStartMillis), endMillis = min(it.endMillis, keptEnd))
        }.filter { it.endMillis > it.startMillis }, micOffset, settings.trimStartMillis)
        val job = coroutineContext.job
        fun openMix(startFrame: Long) = SetMixer.open(context, recording, remix.map { it.first }, startFrame, { gains }, { envelope },
            openMic = mic?.let { { MicFeed.open(context, it.first, startFrame, micOffset, clean, job::isActive) } })
        val lufs = if (!measure) analysis.loudnessLufs(settings.trimStartMillis, keptEnd) else {
            val from = EditMath.millisToFrames(settings.trimStartMillis, analysis.sampleRate)
            openMix(from).use { mix ->
                loudness(mix, EditMath.millisToFrames(keptEnd, analysis.sampleRate) - from) { showProgress(analysis, it / steps) }
            }
        }
        val gainDb = EditMath.normalizationGainDb(lufs, settings.targetLufs)
        val uri = openMix(0).use { mix ->
            renderFile(context, mix, analysis, settings, gainDb, limit = true, name, settings.format, RecordingOutputManager.RELATIVE_PATH,
                rate, if (settings.bitDepth == 16 || mix.bitsPerSample < 24) 16 else 24) { (firstFile + it) / steps }
        }
        // Android numbers a second edit of the same set; its tracks belong in a folder of that name.
        val savedName = RecordingLibrary.savedName(context, uri) ?: name
        // Tracks keep their level, rate and depth (they are stems): only the trim and fades follow the set.
        val folder = RecordingLibrary.tracksPath(RecordingLibrary.setNameOf(savedName.substringBeforeLast('.'))).removeSuffix("/")
        tracks.forEachIndexed { index, track ->
            val format = if (track.extension == "flac") RecordingFormat.FLAC else RecordingFormat.WAV
            runCatching {
                PcmDecoders.open(context, track.uri, track.extension).use { source ->
                    renderFile(context, source, analysis, settings, 0.0, limit = false,
                        "${RecordingLibrary.setNameOf(track.title)}.${format.extension}", format, folder,
                        analysis.sampleRate, bits) { (firstFile + 1 + index + it) / steps }
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                throw java.io.IOException("$savedName was saved, but track ${track.displayName} failed: ${error.message ?: "write error"}")
            }
        }
        return uri to savedName
    }

    /** Loudness of the next [frames] frames of [mix] in LUFS, or null when they are silent. */
    private suspend fun loudness(mix: SetMixer, frames: Long, onProgress: (Float) -> Unit): Double? {
        val meter = LoudnessMeter(mix.sampleRate, 2)
        val block = DoubleArray(BLOCK_FRAMES * 2)
        var done = 0L
        while (done < frames) {
            coroutineContext.ensureActive()
            val read = mix.read(block, minOf(BLOCK_FRAMES.toLong(), frames - done).toInt())
            if (read <= 0) break
            meter.process(block, read)
            done += read
            onProgress(done.toFloat() / frames)
        }
        return meter.integratedLufs()
    }

    /** Shows how far the export is, in steps of a percent. */
    private fun showProgress(analysis: EditorAnalysis, progress: Float) {
        val shown = (_state.value as? EditorState.Exporting)?.progress ?: 0f
        if (progress - shown >= 0.01f) _state.value = EditorState.Exporting(analysis, progress.coerceAtMost(0.99f))
    }

    /** Renders one edited file from [source]; [progress] maps this file's 0..1 to the whole export's. */
    private suspend fun renderFile(
        context: Context,
        source: PcmDecoder,
        analysis: EditorAnalysis,
        settings: EditSettings,
        gainDb: Double,
        limit: Boolean,
        name: String,
        format: RecordingFormat,
        relativePath: String,
        outputRate: Int,
        bits: Int,
        progress: (Float) -> Float
    ): Uri {
        val channels = source.channels.coerceIn(1, 2)
        val output = RecordingOutputManager.createNamed(context, name, format, relativePath = relativePath)
            ?: throw java.io.IOException("could not create $name in $relativePath")
        val handle = NativeAudioFileWriter.open(output.descriptor.fd, format.nativeValue, outputRate, channels, bits)
        runCatching { output.descriptor.close() } // the native writer holds its own duplicate
        if (handle == 0L) {
            RecordingOutputManager.abandon(context, output)
            throw java.io.IOException("could not open the ${format.name} encoder")
        }
        var handleOpen = true
        try {
            val processor = EditProcessor(analysis.sampleRate, channels, settings, gainDb, analysis.totalFrames, limit)
            val resampler = if (outputRate == analysis.sampleRate) null else {
                require(channels == 2) { "only the stereo set can change rate" }
                StereoResampler(analysis.sampleRate, outputRate)
            }
            // Anything requantized to 16 bits gets TPDF dither; a 16-bit source at its own rate stays bit-exact.
            val dither = if (format != RecordingFormat.MP3 && bits == 16 && (source.bitsPerSample > 16 || resampler != null)) {
                Random(System.nanoTime())
            } else null
            val ints = IntArray(BLOCK_FRAMES * channels)
            var writeFailed = false
            val write: (DoubleArray, Int) -> Unit = { buffer, count ->
                if (!writeFailed) {
                    for (i in 0 until count * channels) {
                        ints[i] = if (dither != null) EditMath.dither16(buffer[i], dither) else toInt32(buffer[i])
                    }
                    if (!NativeAudioFileWriter.write(handle, ints, count)) writeFailed = true
                }
            }
            val emit: (DoubleArray, Int) -> Unit =
                if (resampler == null) write else { buffer, count -> resampler.process(buffer, count, write) }
            val raw = DoubleArray(BLOCK_FRAMES * max(1, source.channels))
            val pcm = DoubleArray(BLOCK_FRAMES * channels)
            var position = 0L
            val endFrame = processor.outputFrames + EditMath.millisToFrames(settings.trimStartMillis, analysis.sampleRate)
            while (position < endFrame) {
                coroutineContext.ensureActive()
                val frames = source.read(raw, BLOCK_FRAMES)
                if (frames <= 0) break
                if (channels == 2) toStereo(raw, source.channels, pcm, frames)
                else for (frame in 0 until frames) pcm[frame] = raw[frame * source.channels]
                processor.process(pcm, frames, emit)
                if (writeFailed) throw java.io.IOException("storage write failed")
                position += frames
                showProgress(analysis, progress(position.toFloat() / endFrame))
            }
            processor.finish(emit)
            resampler?.finish(write)
            if (writeFailed) throw java.io.IOException("storage write failed")
            handleOpen = false
            if (!NativeAudioFileWriter.close(handle)) throw java.io.IOException("could not finalize the file")
            val durationMillis = processor.outputFrames * 1000 / analysis.sampleRate
            if (!RecordingOutputManager.finalize(context, output, durationMillis)) {
                throw java.io.IOException("could not publish $name")
            }
            return output.uri
        } catch (error: Throwable) {
            if (handleOpen) runCatching { NativeAudioFileWriter.close(handle) }
            RecordingOutputManager.abandon(context, output)
            throw error
        }
    }

    /** Stereo view of any decoder layout: mono is doubled, extra channels are dropped. */
    internal fun toStereo(source: DoubleArray, channels: Int, stereo: DoubleArray, frames: Int) {
        for (frame in 0 until frames) {
            val base = frame * channels
            val left = source[base]
            stereo[frame * 2] = left
            stereo[frame * 2 + 1] = if (channels > 1) source[base + 1] else left
        }
    }

    private fun toInt32(sample: Double): Int =
        (sample * 2147483648.0).roundToLong().coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()

    internal fun editedName(title: String, format: RecordingFormat): String {
        val base = title.replace(Regex(" \\(edit\\)( \\(\\d+\\))?$"), "").take(90)
        return "$base (edit).${format.extension}"
    }
}
