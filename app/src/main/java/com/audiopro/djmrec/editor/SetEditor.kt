package com.audiopro.djmrec.editor

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import com.audiopro.djmrec.audio.RecordingFormat
import com.audiopro.djmrec.storage.LibraryRecording
import com.audiopro.djmrec.storage.LibraryTrack
import com.audiopro.djmrec.storage.MicMix
import com.audiopro.djmrec.storage.MicMixStore
import com.audiopro.djmrec.storage.PhoneMicTrack
import com.audiopro.djmrec.storage.RecordingLibrary
import com.audiopro.djmrec.storage.TrackMarkerStore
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
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlin.math.max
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
    data object Idle : EditorState
    data class Analyzing(val recording: LibraryRecording, val progress: Float) : EditorState
    data class Ready(val analysis: EditorAnalysis) : EditorState
    data class Exporting(val analysis: EditorAnalysis, val progress: Float) : EditorState
    data class Exported(val analysis: EditorAnalysis, val uri: Uri, val displayName: String) : EditorState
    data class Failed(val message: String, val analysis: EditorAnalysis?) : EditorState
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
        job?.cancel()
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
        recording = null
        _state.value = EditorState.Idle
    }

    private suspend fun analyze(context: Context, recording: LibraryRecording): EditorAnalysis {
        val analysis = AnalysisCache.read(context, recording)
            ?: readSet(context, recording).also { AnalysisCache.write(context, recording, it) }
        analysis.mic?.let { it.mix = lineUp(context, recording, it.autoOffsetMicros) }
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
        val gainDb = EditMath.normalizationGainDb(
            analysis.loudnessLufs(settings.trimStartMillis, keptEnd), settings.targetLufs
        )
        val name = editedName(recording.title, settings.format)
        val tracks = if (settings.includeTracks) recording.partTracks else emptyList()
        val files = 1f + tracks.size
        val bits = if (analysis.bitsPerSample >= 24) 24 else 16
        val rate = settings.sampleRate?.takeIf { it < analysis.sampleRate } ?: analysis.sampleRate
        // The mic sections go into the set before trim, level and limiter, so all of those apply to the mix.
        val mic = analysis.mic?.let { it.track to MicMixStore.read(context, recording.uri) }?.takeIf { it.second.sections.isNotEmpty() }
        val uri = renderFile(context, recording.uri, recording.extension, analysis, settings, gainDb, limit = true,
            name, settings.format, RecordingOutputManager.RELATIVE_PATH, rate, if (settings.bitDepth == 16) 16 else bits,
            stereo = true, mic) { it / files }
        // Markers follow the trim, so the edit keeps its tracklist.
        runCatching {
            TrackMarkerStore.replace(context, uri, TrackMarkerStore.read(context, recording.uri)
                .filter { it.positionMillis in settings.trimStartMillis until keptEnd }
                .map { it.copy(positionMillis = it.positionMillis - settings.trimStartMillis) })
        }
        // Android adds " (1)" to a second edit of the same set; its tracks belong in a folder of that name.
        val savedName = context.contentResolver.query(uri, arrayOf(MediaStore.Audio.Media.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: name
        // Tracks keep their level, rate and depth (they are stems): only the trim and fades follow the set.
        val folder = RecordingLibrary.tracksPath(RecordingLibrary.setNameOf(savedName.substringBeforeLast('.'))).removeSuffix("/")
        tracks.forEachIndexed { index, track ->
            val format = if (track.extension == "flac") RecordingFormat.FLAC else RecordingFormat.WAV
            runCatching {
                renderFile(context, track.uri, track.extension, analysis, settings, 0.0, limit = false,
                    "${RecordingLibrary.setNameOf(track.title)}.${format.extension}", format, folder,
                    analysis.sampleRate, bits, stereo = false) { (1 + index + it) / files }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                throw java.io.IOException("$savedName was saved, but track ${track.displayName} failed: ${error.message ?: "write error"}")
            }
        }
        return uri to savedName
    }

    /** Renders one edited file; [progress] maps this file's 0..1 to the whole export's. */
    private suspend fun renderFile(
        context: Context,
        source: Uri,
        extension: String,
        analysis: EditorAnalysis,
        settings: EditSettings,
        gainDb: Double,
        limit: Boolean,
        name: String,
        format: RecordingFormat,
        relativePath: String,
        outputRate: Int,
        bits: Int,
        stereo: Boolean,
        mic: Pair<LibraryTrack, MicMix>? = null,
        progress: (Float) -> Float
    ): Uri = PcmDecoders.open(context, source, extension).use { decoder ->
        val channels = if (stereo) 2 else decoder.channels.coerceIn(1, 2)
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
            val dither = if (format != RecordingFormat.MP3 && bits == 16 && (decoder.bitsPerSample > 16 || resampler != null)) {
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
            val raw = DoubleArray(BLOCK_FRAMES * max(1, decoder.channels))
            val pcm = DoubleArray(BLOCK_FRAMES * channels)
            var position = 0L
            var lastProgress = 0f
            val endFrame = processor.outputFrames + EditMath.millisToFrames(settings.trimStartMillis, analysis.sampleRate)
            val envelope = mic?.let { MicEnvelope(it.second.sections, analysis.sampleRate) }
            val micBlock = DoubleArray(if (mic != null) BLOCK_FRAMES else 0)
            mic?.let { (track, mix) ->
                runCatching { MicFeed.open(context, track, 0, MicFeed.offsetFrames(mix.offsetMicros, analysis.sampleRate)) }
                    .getOrElse { throw java.io.IOException("could not read the phone mic file: ${it.message}") }
            }.use { micFeed ->
                while (position < endFrame) {
                    coroutineContext.ensureActive()
                    val frames = decoder.read(raw, BLOCK_FRAMES)
                    if (frames <= 0) break
                    if (channels == 2) toStereo(raw, decoder.channels, pcm, frames)
                    else for (frame in 0 until frames) pcm[frame] = raw[frame * decoder.channels]
                    if (micFeed != null && envelope != null && position < envelope.endFrame) {
                        micFeed.read(micBlock, frames)
                        envelope.mixInto(pcm, micBlock, frames, position)
                    }
                    processor.process(pcm, frames, emit)
                    if (writeFailed) throw java.io.IOException("storage write failed")
                    position += frames
                    val fileProgress = (position.toFloat() / max(1L, endFrame)).coerceAtMost(0.99f)
                    if (fileProgress - lastProgress >= 0.01f) {
                        lastProgress = fileProgress
                        _state.value = EditorState.Exporting(analysis, progress(fileProgress))
                    }
                }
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
            output.uri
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
