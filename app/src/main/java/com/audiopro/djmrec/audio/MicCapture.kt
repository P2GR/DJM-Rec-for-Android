package com.audiopro.djmrec.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.AudioRouting
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import com.audiopro.djmrec.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/** What the phone mic is doing for the set being recorded. */
sealed interface PhoneMicState {
    data object Off : PhoneMicState
    /** Levels in dBFS over the last ~100 ms. */
    data class Recording(val peakDb: Float, val rmsDb: Float) : PhoneMicState
    /** [silenced]: a call or another app took the mic; otherwise paused with the set. */
    data class Paused(val silenced: Boolean) : PhoneMicState
    data class Failed(val reason: PhoneMicFailure) : PhoneMicState
}

/** Why the phone mic is not recording; [text] completes "Recorded without the phone mic: …". */
enum class PhoneMicFailure(@get:StringRes val text: Int) {
    PERMISSION(R.string.phone_mic_reason_permission),
    BLOCKED(R.string.phone_mic_reason_blocked),
    NO_BUILT_IN_MIC(R.string.phone_mic_reason_no_mic),
    UNAVAILABLE(R.string.phone_mic_reason_unavailable),
    OTHER_INPUT(R.string.phone_mic_reason_other_input),
    STOPPED(R.string.phone_mic_reason_stopped),
    FILE(R.string.phone_mic_reason_file)
}

/**
 * The phone's built-in mic for crowd and room sound, recorded as its own track next to the set.
 * Opened only for a recording (never while monitoring): [start] on Record, [pause]/[resume] with
 * the set, [stop] on save. A reader thread hands mono PCM16 to the native engine, which resamples
 * it onto the mixer's clock (see PhoneMicInput.h). Any failure leaves the set recording.
 */
class MicCapture(private val context: Context) {
    private val _state = MutableStateFlow<PhoneMicState>(PhoneMicState.Off)
    val state: StateFlow<PhoneMicState> = _state.asStateFlow()
    /** Why this set is missing (part of) the mic, also when a later [resume] brought it back; null once stopped. */
    @Volatile var failure: PhoneMicFailure? = null
        private set

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var record: AudioRecord? = null
    private val effects = mutableListOf<AudioEffect>()
    private var reader: Thread? = null
    @Volatile private var reading = false
    @Volatile private var silenced = false
    private var callbackRegistered = false

    private val recordingCallback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
            val session = record?.audioSessionId ?: return
            configs.firstOrNull { it.clientAudioSessionId == session }?.let { setSilenced(it.isClientSilenced) }
        }
    }

    private val routingListener = AudioRouting.OnRoutingChangedListener { router ->
        val type = router.routedDevice?.type
        if (type != null && type != AudioDeviceInfo.TYPE_BUILTIN_MIC) halt(PhoneMicFailure.OTHER_INPUT)
    }

    /** Opens the built-in mic for a set at [sampleRate] and starts feeding the engine; null on success. */
    @Synchronized
    fun start(sampleRate: Int): PhoneMicFailure? {
        stop()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED) return unavailable(PhoneMicFailure.PERMISSION)
        val inputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val mic = inputs.getOrNull(builtInMicIndex(inputs.map { it.type }))
            ?: return unavailable(PhoneMicFailure.NO_BUILT_IN_MIC)
        val unprocessed = audioManager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        val opened = open(micSources(unprocessed), micRates(sampleRate)) ?: return unavailable(PhoneMicFailure.UNAVAILABLE)
        record = opened
        opened.setPreferredDevice(mic)
        disableEffects(opened.audioSessionId)
        audioManager.registerAudioRecordingCallback(recordingCallback, mainHandler)
        callbackRegistered = true
        capture(newRecording = true)?.let { return unavailable(it) }
        opened.addOnRoutingChangedListener(routingListener, mainHandler)
        Log.i(TAG, "Phone mic recording at ${opened.sampleRate} Hz, source ${opened.audioSource}")
        return null
    }

    /** The set paused: the mic stops too (and Android's mic dot goes off). */
    @Synchronized
    fun pause() {
        val current = record ?: return
        if (_state.value is PhoneMicState.Failed) return
        stopReader()
        AudioEngine.endPhoneMic()
        runCatching { current.stop() }
        _state.value = PhoneMicState.Paused(silenced = false)
    }

    /** A mic that failed mid-set gets another try here, such as after a headset was unplugged. */
    @Synchronized
    fun resume() {
        if (record == null || _state.value.let { it != PhoneMicState.Paused(silenced = false) && it !is PhoneMicState.Failed }) return
        capture(newRecording = false)?.let(::halt)
    }

    /** Closes the mic; the state returns to [PhoneMicState.Off]. */
    @Synchronized
    fun stop() {
        stopReader()
        AudioEngine.endPhoneMic()
        if (callbackRegistered) audioManager.unregisterAudioRecordingCallback(recordingCallback)
        callbackRegistered = false
        record?.let {
            it.removeOnRoutingChangedListener(routingListener)
            runCatching { it.stop() }
            it.release()
        }
        record = null
        effects.forEach { runCatching { it.release() } }
        effects.clear()
        silenced = false
        failure = null
        _state.value = PhoneMicState.Off
    }

    /** Closes the mic and shows why the set records without it. */
    @Synchronized
    fun unavailable(reason: PhoneMicFailure): PhoneMicFailure {
        stop()
        failure = reason
        _state.value = PhoneMicState.Failed(reason)
        return reason
    }

    /** The mic failed mid-set: its channel records silence until a [resume] gets it back. */
    @Synchronized
    private fun halt(reason: PhoneMicFailure) {
        if (record == null || _state.value is PhoneMicState.Failed) return
        Log.w(TAG, "Phone mic stopped: $reason")
        stopReader()
        AudioEngine.endPhoneMic()
        runCatching { record?.stop() }
        failure = reason
        _state.value = PhoneMicState.Failed(reason)
    }

    /** Starts (or restarts) the AudioRecord and the reader; a failure reason, or null. */
    private fun capture(newRecording: Boolean): PhoneMicFailure? {
        val current = record ?: return PhoneMicFailure.UNAVAILABLE
        AudioEngine.beginPhoneMic(current.sampleRate, newRecording)
        val started = runCatching { current.startRecording() }.isSuccess &&
            current.recordingState == AudioRecord.RECORDSTATE_RECORDING
        if (!started) {
            AudioEngine.endPhoneMic()
            return PhoneMicFailure.UNAVAILABLE
        }
        val routed = current.routedDevice?.type
        if (routed != null && routed != AudioDeviceInfo.TYPE_BUILTIN_MIC) {
            AudioEngine.endPhoneMic()
            runCatching { current.stop() }
            return PhoneMicFailure.OTHER_INPUT
        }
        silenced = current.activeRecordingConfiguration?.isClientSilenced == true
        _state.value = if (silenced) PhoneMicState.Paused(silenced = true) else PhoneMicState.Recording(FLOOR_DB, FLOOR_DB)
        startReader(current)
        return null
    }

    private fun setSilenced(value: Boolean) {
        silenced = value
        val current = _state.value
        if (value && current is PhoneMicState.Recording) _state.value = PhoneMicState.Paused(silenced = true)
        if (!value && current == PhoneMicState.Paused(silenced = true)) _state.value = PhoneMicState.Recording(FLOOR_DB, FLOOR_DB)
    }

    private fun startReader(source: AudioRecord) {
        reading = true
        reader = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val buffer = ShortArray((source.sampleRate / 50).coerceAtLeast(64)) // 20 ms blocks
            val meter = MicMeter(source.sampleRate)
            while (reading) {
                val read = source.read(buffer, 0, buffer.size)
                if (!reading) break
                if (read <= 0) {
                    mainHandler.post { halt(PhoneMicFailure.STOPPED) }
                    break
                }
                AudioEngine.pushPhoneMic(buffer, read)
                meter.add(buffer, read)?.let { (peak, rms) ->
                    // Only refreshes the level: a pause, silencing or failure set meanwhile stays.
                    _state.update { if (it is PhoneMicState.Recording) PhoneMicState.Recording(peak, rms) else it }
                }
            }
        }, "PhoneMicReader").apply { start() }
    }

    private fun stopReader() {
        reading = false
        reader?.takeIf { it !== Thread.currentThread() }?.join(500)
        reader = null
    }

    @SuppressLint("MissingPermission") // checked in start()
    private fun open(sources: List<Int>, rates: List<Int>): AudioRecord? {
        for (source in sources) for (rate in rates) {
            val minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minimum <= 0) continue
            val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
            val candidate = runCatching {
                AudioRecord.Builder().setAudioSource(source).setAudioFormat(format)
                    .setBufferSizeInBytes(maxOf(minimum * 2, rate / 5 * 2)) // >= 200 ms
                    .build()
            }.getOrNull() ?: continue
            if (candidate.state == AudioRecord.STATE_INITIALIZED) return candidate
            candidate.release()
        }
        return null
    }

    /** Crowd sound wants the room as it is: no gain riding, noise gating or echo cancelling. */
    private fun disableEffects(session: Int) {
        if (AutomaticGainControl.isAvailable()) runCatching { AutomaticGainControl.create(session) }.getOrNull()?.let(::disable)
        if (NoiseSuppressor.isAvailable()) runCatching { NoiseSuppressor.create(session) }.getOrNull()?.let(::disable)
        if (AcousticEchoCanceler.isAvailable()) runCatching { AcousticEchoCanceler.create(session) }.getOrNull()?.let(::disable)
    }

    private fun disable(effect: AudioEffect) {
        runCatching { effect.enabled = false }
        effects += effect
    }

    private companion object {
        const val TAG = "MicCapture"
        const val FLOOR_DB = -60f
    }
}

/** UNPROCESSED where the phone promises it, else VOICE_RECOGNITION, else CAMCORDER. */
internal fun micSources(unprocessedSupported: Boolean): List<Int> = listOfNotNull(
    MediaRecorder.AudioSource.UNPROCESSED.takeIf { unprocessedSupported },
    MediaRecorder.AudioSource.VOICE_RECOGNITION,
    MediaRecorder.AudioSource.CAMCORDER
)

/** The set's rate, else 48 kHz; the native side resamples whatever the mic runs at. */
internal fun micRates(sessionRate: Int): List<Int> = listOf(sessionRate, 48_000).filter { it > 0 }.distinct()

/** Index of the first built-in mic among the input device types, or -1. */
internal fun builtInMicIndex(types: List<Int>): Int = types.indexOf(AudioDeviceInfo.TYPE_BUILTIN_MIC)

/** Peak and RMS dBFS of mono PCM16, one reading per ~100 ms window. */
internal class MicMeter(sampleRate: Int) {
    private val window = (sampleRate / 10).coerceAtLeast(1)
    private var peak = 0
    private var sumSquares = 0.0
    private var count = 0

    fun add(samples: ShortArray, size: Int): Pair<Float, Float>? {
        for (i in 0 until size) {
            val sample = abs(samples[i].toInt())
            if (sample > peak) peak = sample
            sumSquares += sample.toDouble() * sample
        }
        count += size
        if (count < window) return null
        val reading = dbfs(peak / 32768.0) to dbfs(sqrt(sumSquares / count) / 32768.0)
        peak = 0
        sumSquares = 0.0
        count = 0
        return reading
    }
}

internal fun dbfs(amplitude: Double): Float =
    if (amplitude <= 0.001) -60f else (20 * log10(amplitude)).toFloat().coerceIn(-60f, 0f)
