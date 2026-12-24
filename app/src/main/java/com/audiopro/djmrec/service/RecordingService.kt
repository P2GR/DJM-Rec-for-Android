package com.audiopro.djmrec.service

import android.Manifest

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceView
import androidx.annotation.PluralsRes
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.audiopro.djmrec.DjmRecApplication
import com.audiopro.djmrec.MainActivity
import com.audiopro.djmrec.MessageTranslator
import com.audiopro.djmrec.R
import com.audiopro.djmrec.audio.AudioEngine
import com.audiopro.djmrec.audio.ChannelLevel
import com.audiopro.djmrec.audio.MicCapture
import com.audiopro.djmrec.audio.PhoneMicFailure
import com.audiopro.djmrec.audio.PhoneMicState
import com.audiopro.djmrec.audio.RecentPeak
import com.audiopro.djmrec.audio.RecordingFormat
import com.audiopro.djmrec.audio.RecordingHealth
import com.audiopro.djmrec.audio.RecordingHealthEvaluator
import com.audiopro.djmrec.audio.RecordingHealthInput
import com.audiopro.djmrec.audio.RecordingHealthLevel
import com.audiopro.djmrec.audio.RecordingState
import com.audiopro.djmrec.audio.StereoLevels
import com.audiopro.djmrec.audio.MultitrackLayout
import com.audiopro.djmrec.audio.TrackRecordingPlan
import com.audiopro.djmrec.storage.PendingRecordingOutput
import com.audiopro.djmrec.storage.PhoneMicTrack
import com.audiopro.djmrec.storage.RecordingOutputManager
import com.audiopro.djmrec.storage.TrackMarkerStore
import com.audiopro.djmrec.storage.RecordingSessionStore
import com.audiopro.djmrec.storage.RecordingStoragePolicy
import com.audiopro.djmrec.streaming.LivePlatform
import com.audiopro.djmrec.streaming.LiveStreamConfig
import com.audiopro.djmrec.streaming.LiveStreamController
import com.audiopro.djmrec.streaming.LiveStreamState
import com.audiopro.djmrec.streaming.LiveStreamStatus
import com.audiopro.djmrec.streaming.LiveVideoMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Foreground service hosting the entire recording session so the OS cannot kill the process
 * mid-capture. Exposes a [LocalBinder] for the UI's ViewModel to observe state directly, and
 * also reacts to notification action buttons (Pause/Resume/Mark/Stop) via `onStartCommand`.
 *
 * Session opening runs on [monitorHandler] rather than the main thread: the native open/probe
 * can block for seconds on a half-connected mixer, and blocking `onStartCommand` would make the
 * notification's Stop button (and every other command) unresponsive exactly in that state.
 */
class RecordingService : LifecycleService() {

    companion object {
        const val ACTION_START = "com.audiopro.djmrec.action.START"
        const val ACTION_MONITOR = "com.audiopro.djmrec.action.MONITOR"
        const val ACTION_PAUSE = "com.audiopro.djmrec.action.PAUSE"
        const val ACTION_RESUME = "com.audiopro.djmrec.action.RESUME"
        const val ACTION_STOP_ALL = "com.audiopro.djmrec.action.STOP_ALL"
        const val ACTION_STOP = "com.audiopro.djmrec.action.STOP"
        const val ACTION_DEVICE_DETACHED = "com.audiopro.djmrec.action.DEVICE_DETACHED"
        const val ACTION_START_LIVE = "com.audiopro.djmrec.action.START_LIVE"
        const val ACTION_STOP_LIVE = "com.audiopro.djmrec.action.STOP_LIVE"

        const val EXTRA_DEVICE_ID = "extra_device_id"
        const val EXTRA_SAMPLE_RATE = "extra_sample_rate"
        const val EXTRA_BIT_DEPTH = "extra_bit_depth"
        const val EXTRA_CHANNEL_COUNT = "extra_channel_count"
        const val EXTRA_FORMAT = "extra_format"
        const val EXTRA_RECORDING_GAIN_DB = "extra_recording_gain_db"
        const val EXTRA_LIVE_PLATFORM = "extra_live_platform"
        const val EXTRA_LIVE_SERVER_URL = "extra_live_server_url"
        const val EXTRA_LIVE_STREAM_KEY = "extra_live_stream_key"
        const val EXTRA_LIVE_VIDEO_MODE = "extra_live_video_mode"
        const val EXTRA_LIVE_PORTRAIT = "extra_live_portrait"
        const val EXTRA_LIVE_ARTWORK_URI = "extra_live_artwork_uri"
        const val EXTRA_LIVE_AUDIO_BITRATE = "extra_live_audio_bitrate"
        const val EXTRA_LIVE_VIDEO_WIDTH = "extra_live_video_width"
        const val EXTRA_LIVE_VIDEO_HEIGHT = "extra_live_video_height"
        const val EXTRA_LIVE_VIDEO_BITRATE = "extra_live_video_bitrate"
        /** Also save camera video + mixer audio as MP4 segments in Movies/DJMRec. */
        const val EXTRA_LIVE_RECORD_VIDEO = "extra_live_record_video"
        const val EXTRA_LIVE_EXTRA_DESTINATIONS = "extra_live_extra_destinations"

        /** Advanced mode: open raw USB capture with every channel on the native track bus. */
        const val EXTRA_MULTITRACK = "extra_multitrack"
        /** ACTION_START: native track indices to record as their own files next to the master. */
        const val EXTRA_TRACKS_ARMED = "extra_tracks_armed"
        /** ACTION_START: file label per entry of [EXTRA_TRACKS_ARMED], e.g. "CH1 Post-fader". */
        const val EXTRA_TRACK_LABELS = "extra_track_labels"

        /** [EXTRA_CAPTURE_MODE] value: standard AAudio/AudioRecord path via [EXTRA_DEVICE_ID]. */
        const val CAPTURE_MODE_AAUDIO = 0
        /** [EXTRA_CAPTURE_MODE] value: raw libusb isochronous path via the EXTRA_USB_* extras. */
        const val CAPTURE_MODE_USB_ISO = 1
        const val EXTRA_CAPTURE_MODE = "extra_capture_mode"

        /** Settings key: drop the silence before the first audio of each recording (default on). */
        const val PREF_TRIM_LEADING_SILENCE = "trim_leading_silence"
        /** Look-ahead limiter at -1 dBFS instead of hard clipping (default on). */
        const val PREF_SAFETY_LIMITER = "safety_limiter"
        /** Keep the last 15 s while monitoring and add them to the next recording (default on). */
        const val PREF_PRE_RECORD = "pre_record"
        /** Also write a 320 kbps MP3 copy next to a WAV or FLAC set (default off). */
        const val PREF_MP3_COPY = "mp3_copy"
        /** Also record the phone's built-in mic as its own track next to the set (default off). */
        const val PREF_PHONE_MIC = "phone_mic"
        /** Stop a recording after this many minutes of silence; 0 disables (default 10). */
        const val PREF_SILENCE_AUTO_STOP_MINUTES = "silence_auto_stop_minutes"
        const val DEFAULT_SILENCE_AUTO_STOP_MINUTES = 10

        // --- Raw USB iso capture params (only used when EXTRA_CAPTURE_MODE == CAPTURE_MODE_USB_ISO) ---
        /** `UsbDeviceConnection.getFileDescriptor()`; see [UsbAudioManager.openIsoCaptureHandle]. */
        const val EXTRA_USB_FD = "extra_usb_fd"
        const val EXTRA_USB_INTERFACE = "extra_usb_interface"
        const val EXTRA_USB_ALT_SETTING = "extra_usb_alt_setting"
        const val EXTRA_USB_ENDPOINT = "extra_usb_endpoint"
        const val EXTRA_USB_MAX_PACKET_SIZE = "extra_usb_max_packet_size"
        const val EXTRA_USB_TOTAL_CHANNELS = "extra_usb_total_channels"
        const val EXTRA_USB_SUBFRAME_SIZE = "extra_usb_subframe_size"
        const val EXTRA_USB_CHANNEL_OFFSET = "extra_usb_channel_offset"
        const val EXTRA_USB_CLOCK_CONTROL_INTERFACE = "extra_usb_clock_control_interface"
        const val EXTRA_USB_CLOCK_SOURCE_ID = "extra_usb_clock_source_id"
        const val EXTRA_USB_CLOCK_FREQUENCY_SETTABLE = "extra_usb_clock_frequency_settable"
        const val EXTRA_USB_FEEDBACK_ENDPOINT = "extra_usb_feedback_endpoint"
        const val EXTRA_USB_FEEDBACK_MAX_PACKET_SIZE = "extra_usb_feedback_max_packet_size"
        const val EXTRA_USB_VENDOR_ID = "extra_usb_vendor_id"
        const val EXTRA_USB_PRODUCT_ID = "extra_usb_product_id"
        const val EXTRA_USB_RAW_DESCRIPTORS = "extra_usb_raw_descriptors"

        private const val TAG = "RecordingService"
        private const val CHANNEL_ID = "recording_channel"
        private const val NOTIFICATION_ID = 1001
        private const val METER_UPDATE_INTERVAL_MS = 66L // ~15 fps, plenty for a VU meter
        private const val WAVEFORM_UPDATE_INTERVAL_MS = 33L // ~30 snapshots/s; UI scrolls at up to 60 fps
        private const val NOTIFICATION_UPDATE_INTERVAL_MS = 1_000L
        private const val USB_SIGNAL_CHECK_INTERVAL_MS = 100L
        private const val USB_SIGNAL_CHECK_TIMEOUT_MS = 1500L
        private const val HEALTH_UPDATE_INTERVAL_MS = 2_000L
        private const val CHECKPOINT_INTERVAL_MS = 5_000L
        private const val MAX_STALLED_USB_CHECKS = 3
    }

    inner class LocalBinder : android.os.Binder() {
        fun getService(): RecordingService = this@RecordingService
    }

    private val binder = LocalBinder()

    private val _state = MutableStateFlow<RecordingState>(RecordingState.Idle)
    val state: StateFlow<RecordingState> = _state.asStateFlow()

    private val floorLevel = ChannelLevel(peakDb = -60f, rmsDb = -60f, isClipping = false)
    private val _levels = MutableStateFlow(StereoLevels(floorLevel, floorLevel))
    val levels: StateFlow<StereoLevels> = _levels.asStateFlow()
    private var recentPeak = RecentPeak()

    private val _elapsedMillis = MutableStateFlow(0L)
    val elapsedMillis: StateFlow<Long> = _elapsedMillis.asStateFlow()

    /** True while recording but still trimming leading silence (nothing written yet). */
    private val _awaitingAudio = MutableStateFlow(false)
    val awaitingAudio: StateFlow<Boolean> = _awaitingAudio.asStateFlow()

    /** Largest safety-limiter gain reduction over the last meter interval, in dB. */
    private val _limiterReductionDb = MutableStateFlow(0f)
    val limiterReductionDb: StateFlow<Float> = _limiterReductionDb.asStateFlow()

    /** android.os.PowerManager THERMAL_STATUS_* sampled with the health check. */
    private val _thermalStatus = MutableStateFlow(0)
    val thermalStatus: StateFlow<Int> = _thermalStatus.asStateFlow()

    private val emptyWaveform = FloatArray(0)
    private val _waveformBins = MutableStateFlow(emptyWaveform)
    val waveformBins: StateFlow<FloatArray> = _waveformBins.asStateFlow()

    private val _health = MutableStateFlow(RecordingHealth.Ready)
    val health: StateFlow<RecordingHealth> = _health.asStateFlow()

    // --- Multitrack (advanced mode) ---
    /** Wire channels on the native track bus; 0 when the open session is not multitrack. */
    private val _trackChannels = MutableStateFlow(0)
    val trackChannels: StateFlow<Int> = _trackChannels.asStateFlow()
    /** Raw AudioEngine.getTrackLevels() reading: three floats per wire channel. */
    private val _trackLevels = MutableStateFlow(FloatArray(0))
    val trackLevels: StateFlow<FloatArray> = _trackLevels.asStateFlow()
    /** One waveform snapshot per track (AudioEngine.getTrackWaveformBins layout). */
    private val _trackWaveforms = MutableStateFlow<List<FloatArray>>(emptyList())
    val trackWaveforms: StateFlow<List<FloatArray>> = _trackWaveforms.asStateFlow()
    /** Tracks with sound: in their file while recording, else since the input opened. */
    private val _heardTracks = MutableStateFlow(emptySet<Int>())
    val heardTracks: StateFlow<Set<Int>> = _heardTracks.asStateFlow()
    /** Armed tracks this recording goes on without: their file never opened or failed on the way. */
    private val _failedTracks = MutableStateFlow(emptySet<Int>())
    val failedTracks: StateFlow<Set<Int>> = _failedTracks.asStateFlow()
    /** First channel of the pair recorded as the master; -1 until known. */
    private val _masterChannelOffset = MutableStateFlow(-1)
    val masterChannelOffset: StateFlow<Int> = _masterChannelOffset.asStateFlow()

    // --- Phone mic: opened only while a set records with it ---
    private val micCapture by lazy { MicCapture(applicationContext) }
    val phoneMic: StateFlow<PhoneMicState> get() = micCapture.state
    /** The foreground service also carries the microphone type for the phone mic. */
    @Volatile private var micForeground = false

    private val _liveState = MutableStateFlow(LiveStreamState())
    val liveState: StateFlow<LiveStreamState> = _liveState.asStateFlow()
    private lateinit var liveStreamController: LiveStreamController
    private var cameraForegroundActive = false
    /** Leaving the foreground / stopping, put off until the saved video is joined (see [dismissNotification]). */
    @Volatile private var dismissAfterVideo = false
    @Volatile private var stopAfterVideo = false

    private var wakeLock: PowerManager.WakeLock? = null

    // Dedicated urgent-audio-priority thread for pulling meter/elapsed data off the native
    // engine and refreshing the notification — kept separate from the main/UI thread so meter
    // polling never gets starved by UI work, matching the spec's thread-priority requirement.
    private lateinit var monitorThread: HandlerThread
    private lateinit var monitorHandler: Handler
    private val mainHandler = Handler(Looper.getMainLooper())

    private var currentFormat: RecordingFormat = RecordingFormat.WAV
    private var currentBitDepth: Int = 24
    private var pendingRecordingFormat: RecordingFormat? = null
    private var currentOutput: PendingRecordingOutput? = null
    /** MP3 copy written alongside a WAV/FLAC set, when enabled. */
    private var currentCompanion: PendingRecordingOutput? = null
    /** Multitrack files of the current recording, by native track index. */
    private val currentTrackOutputs = sortedMapOf<Int, PendingRecordingOutput>()
    private val currentTrackLabels = mutableMapOf<Int, String>()
    /** Every file of the current recording's tracks, finished WAV parts included. */
    private val currentTrackFiles = mutableMapOf<Int, List<Uri>>()
    /** Armed tracks whose file could not be opened. */
    @Volatile private var missingTracks = emptySet<Int>()
    private var currentTrackFormat = RecordingFormat.WAV
    private var trackBytesPerSecond = 0L
    private var pendingTrackPlan = TrackRecordingPlan.NONE
    private var multitrackSession = false
    @Volatile private var multitrackVisible = false
    private var currentSessionId: String? = null
    private var currentPartIndex = 0
    private var currentPartStartedElapsed = 0L
    private var currentSampleRate = 48_000
    private var currentOutputChannels = 2
    private var bytesPerSecond = RecordingStoragePolicy.worstCaseBytesPerSecond(48_000, 2, 24)
    private var deviceLabel: String = "USB Mixer"
    /** True when the in-progress session opened via [startUsbIsoSession] rather than [startSession]. */
    private var isUsbIsoSession = false
    /** True when the audio stream is open for monitoring but no file is being written. */
    private var isMonitoringOnly = false
    @Volatile
    private var waveformEnabled = true
    @Volatile private var uiVisible = false
    @Volatile private var waveformVisible = false
    private var lastCheckpointRealtime = 0L
    private var lastUsbStats = LongArray(7)
    private var usbHealthInitialized = false
    private var stalledUsbChecks = 0
    private var lastXRunCount = 0
    @Volatile
    private var safetyStopPending = false

    private val meterRunnable = object : Runnable {
        override fun run() {
            if (_state.value is RecordingState.Recording || _state.value is RecordingState.Paused ||
                _state.value is RecordingState.Monitoring) {
                val raw = AudioEngine.getLevels()
                val clipping = AudioEngine.isClipping()
                _levels.value = StereoLevels(
                    left = ChannelLevel(peakDb = raw[0], rmsDb = raw[1], isClipping = clipping),
                    right = ChannelLevel(peakDb = raw[2], rmsDb = raw[3], isClipping = clipping),
                    recentPeakDb = recentPeak.add(raw[4], SystemClock.elapsedRealtime())
                )
                // The engine keeps the length of the last set until the next one starts.
                _elapsedMillis.value = if (_state.value is RecordingState.Monitoring) 0L else AudioEngine.getElapsedMillis()
                _awaitingAudio.value = AudioEngine.isAwaitingAudio()
                _limiterReductionDb.value = AudioEngine.takeLimiterReductionDb()
                if (multitrackSession) {
                    AudioEngine.getTrackLevels()?.let { _trackLevels.value = it }
                    _heardTracks.value = if (_state.value is RecordingState.Monitoring) {
                        _heardTracks.value + MultitrackLayout.audibleTracks(_trackLevels.value)
                    } else MultitrackLayout.tracksIn(AudioEngine.getTrackSoundMask())
                    AudioEngine.getMasterChannelOffset().takeIf { it >= 0 }?.let { _masterChannelOffset.value = it }
                }
                updateFailedTracks()
                monitorHandler.postDelayed(this, if (uiVisible) METER_UPDATE_INTERVAL_MS else 1_000L)
            } else {
                // However capture ended, its last level and time must not stay on screen.
                _elapsedMillis.value = 0L
                _levels.value = StereoLevels(floorLevel, floorLevel)
                recentPeak = RecentPeak()
                _waveformBins.value = emptyWaveform
            }
        }
    }

    private val waveformRunnable = object : Runnable {
        override fun run() {
            if (_state.value is RecordingState.Recording || _state.value is RecordingState.Paused ||
                _state.value is RecordingState.Monitoring) {
                if (waveformEnabled && uiVisible && (waveformVisible || multitrackVisible)) {
                    _waveformBins.value = AudioEngine.getWaveformBins()
                    if (multitrackVisible && multitrackSession) {
                        val tracks = MultitrackLayout.tracks(_trackChannels.value).size
                        _trackWaveforms.value = List(tracks) { AudioEngine.getTrackWaveformBins(it) }
                    }
                    monitorHandler.postDelayed(this, WAVEFORM_UPDATE_INTERVAL_MS)
                }
            }
        }
    }

    private val notificationRunnable = object : Runnable {
        override fun run() {
            if (_state.value is RecordingState.Recording || _state.value is RecordingState.Paused ||
                _state.value is RecordingState.Monitoring) {
                updateNotification()
                monitorHandler.postDelayed(this, NOTIFICATION_UPDATE_INTERVAL_MS)
            }
        }
    }

    private val healthRunnable = object : Runnable {
        override fun run() {
            val active = _state.value is RecordingState.Recording ||
                _state.value is RecordingState.Paused || _state.value is RecordingState.Monitoring
            if (!active) return
            acquireWakeLock()

            val recording = _state.value is RecordingState.Recording || _state.value is RecordingState.Paused
            val freeBytes = RecordingOutputManager.freeBytes()
            val remaining = if (freeBytes == Long.MAX_VALUE) Long.MAX_VALUE
            else RecordingStoragePolicy.remainingSeconds(
                freeBytes,
                RecordingStoragePolicy.setBytesPerSecond(currentFormat, bytesPerSecond, trackBytesPerSecond, currentCompanion != null)
            )
            val stats = AudioEngine.getUsbIsoTransferStats()
            val packetDelta = if (usbHealthInitialized) stats.getOrElse(0) { 0 } - lastUsbStats.getOrElse(0) { 0 } else 1
            val byteDelta = if (usbHealthInitialized) stats.getOrElse(4) { 0 } - lastUsbStats.getOrElse(4) { 0 } else 1
            val nonZeroDelta = if (usbHealthInitialized) stats.getOrElse(5) { 0 } - lastUsbStats.getOrElse(5) { 0 } else 1
            val missedDelta = if (usbHealthInitialized) stats.getOrElse(1) { 0 } - lastUsbStats.getOrElse(1) { 0 } else 0
            val resubmitDelta = if (usbHealthInitialized) stats.getOrElse(6) { 0 } - lastUsbStats.getOrElse(6) { 0 } else 0
            val xRunCount = AudioEngine.getXRunCount()
            val xRunDelta = (xRunCount - lastXRunCount).coerceAtLeast(0)
            val battery = batteryStatus()
            val thermal = runCatching {
                (getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus
            }.getOrDefault(0)
            if (thermal != _thermalStatus.value) {
                _thermalStatus.value = thermal
                liveStreamController.setOverheating(
                    com.audiopro.djmrec.audio.DevicePowerPolicy.overheating(thermal)
                )
            }
            lastUsbStats = stats
            lastXRunCount = xRunCount
            usbHealthInitialized = true

            val health = RecordingHealthEvaluator.evaluate(
                RecordingHealthInput(
                    recording = recording,
                    usbIso = isUsbIsoSession,
                    streamOpen = AudioEngine.isStreamOpen(),
                    freeBytes = freeBytes,
                    remainingSeconds = remaining,
                    packetDelta = packetDelta,
                    byteDelta = byteDelta,
                    nonZeroByteDelta = nonZeroDelta,
                    missedPacketDelta = missedDelta,
                    resubmitFailures = resubmitDelta,
                    xRuns = xRunDelta,
                    writerErrorCode = AudioEngine.getRecordingErrorCode(),
                    selectedPeakDb = _levels.value.recentPeakDb,
                    batteryPercent = battery.first,
                    charging = battery.second,
                    thermalStatus = thermal
                )
            )
            _health.value = health
            com.audiopro.djmrec.diagnostics.RemoteDiagnostics.health("${health.level}: ${health.message}")

            stalledUsbChecks = if (isUsbIsoSession && packetDelta <= 0) stalledUsbChecks + 1 else 0
            if (recording) {
                checkpointIfDue()
                stopIfSilentTooLong()
                when {
                    health.level == RecordingHealthLevel.ERROR ->
                        requestSafetyStop(health.message, captureLost = !AudioEngine.isStreamOpen())
                    health.level == RecordingHealthLevel.LOW_STORAGE ->
                        requestSafetyStop(health.message, captureLost = false)
                    stalledUsbChecks >= MAX_STALLED_USB_CHECKS ->
                        requestSafetyStop("USB audio stopped. Recording finalized safely.", captureLost = true)
                }
            }
            monitorHandler.postDelayed(this, HEALTH_UPDATE_INTERVAL_MS)
        }
    }

    /**
     * (percent, charging); percent is null when unknown. Plugged in but not charging (weak USB
     * power, or a hot battery) counts as not charging, since the set still drains the battery.
     */
    private fun batteryStatus(): Pair<Int?, Boolean> = runCatching {
        val battery = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
        val status = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS)
        percent to (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
    }.getOrDefault(null to true)

    /** Ends a set left running after the music stopped (e.g. forgotten at the end of the night). */
    private fun stopIfSilentTooLong() {
        if (_state.value !is RecordingState.Recording || _saving.value) return
        val minutes = getSharedPreferences("settings", Context.MODE_PRIVATE)
            .getInt(PREF_SILENCE_AUTO_STOP_MINUTES, DEFAULT_SILENCE_AUTO_STOP_MINUTES)
        if (minutes <= 0) return
        if (AudioEngine.getTrailingSilenceMillis() < minutes * 60_000L) return
        mainHandler.post {
            if (_state.value is RecordingState.Recording && !_saving.value) {
                Log.i(TAG, "Stopping recording after $minutes minutes of silence")
                stopSession(notice = resources.getQuantityString(R.plurals.recording_notice_silence_stop, minutes, minutes))
            }
        }
    }

    private val events get() = (application as DjmRecApplication).sessionEvents
    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()
    private var closeAfterSave = false

    /**
     * Incremented by every teardown path (stop/close/detach) to invalidate a session open that
     * is still probing the device on [monitorHandler] -- without this, a slow open finishing
     * after "Stop & close" would resurrect monitoring and its notification.
     */
    @Volatile
    private var sessionOpenToken = 0

    /** True while a session open is posted/running; teardown then defers AudioEngine.close() to it. */
    @Volatile
    private var sessionOpening = false

    override fun onCreate() {
        super.onCreate()
        lifecycleScope.launch {
            _state.collect { state ->
                com.audiopro.djmrec.diagnostics.RemoteDiagnostics.event("RecordingState", state.toString())
                if (state is RecordingState.Error)
                    com.audiopro.djmrec.diagnostics.RemoteDiagnostics.issue("Recording failure", state.toString())
            }
        }
        setRecordingGainDb(getSharedPreferences("settings", Context.MODE_PRIVATE).getInt("recording_gain_db", 12))
        applyCapturePreferences()
        createNotificationChannel()
        lifecycleScope.launch {
            var previous: String? = null
            (application as DjmRecApplication).usbAudioManager.deviceState.collect { device ->
                if (previous != null && device == null && _state.value !is RecordingState.Idle) handleDeviceDetached()
                previous = device?.deviceName
            }
        }
        monitorThread = HandlerThread("AudioMonitorThread", Process.THREAD_PRIORITY_DEFAULT).apply { start() }
        monitorHandler = Handler(monitorThread.looper)
        liveStreamController = LiveStreamController(this)
        lifecycleScope.launch {
            var lastDiagnosticStatus: com.audiopro.djmrec.streaming.LiveStreamStatus? = null
            var lastJoinMessage: String? = null
            liveStreamController.state.collect {
                val statusChanged = it.status != lastDiagnosticStatus
                if (statusChanged) {
                    lastDiagnosticStatus = it.status
                    com.audiopro.djmrec.diagnostics.RemoteDiagnostics.event("Streaming", "${it.status}: ${it.message}")
                    if (it.status == com.audiopro.djmrec.streaming.LiveStreamStatus.ERROR)
                        com.audiopro.djmrec.diagnostics.RemoteDiagnostics.issue("Streaming failure", it.message)
                }
                _liveState.value = it
                (application as DjmRecApplication).youtubeCoordinator.updateLiveState(it)
                if (statusChanged && it.status == com.audiopro.djmrec.streaming.LiveStreamStatus.PREPARING &&
                    it.platform == LivePlatform.YOUTUBE) (application as DjmRecApplication).youtubeCoordinator.startYouTubeLifecycle()
                if (!it.isActive && cameraForegroundActive) {
                    cameraForegroundActive = false
                    if (_state.value is RecordingState.Monitoring ||
                        _state.value is RecordingState.Recording ||
                        _state.value is RecordingState.Paused) {
                        startForegroundNotification()
                    }
                }
                if (!it.savingVideo && (dismissAfterVideo || stopAfterVideo)) finishAfterVideo()
                val joinChanged = it.videoJoinMessage != lastJoinMessage
                lastJoinMessage = it.videoJoinMessage
                if ((statusChanged || joinChanged) && ::monitorHandler.isInitialized) updateNotification()
            }
        }
    }

    /** Leaves the foreground and stops as put off while the video was joined, unless a new session started. */
    private fun finishAfterVideo() {
        val idle = _state.value is RecordingState.Idle || _state.value is RecordingState.Error
        if (dismissAfterVideo && idle && !_saving.value) dismissNotification()
        if (stopAfterVideo && _state.value is RecordingState.Idle) stopSelf()
        dismissAfterVideo = false
        stopAfterVideo = false
    }

    /** [stopSelf], or once the saved video is joined: Android may kill a stopped service's process mid-join. */
    private fun stopSelfAfterVideo() {
        if (_liveState.value.savingVideo) stopAfterVideo = true else stopSelf()
    }

    override fun onBind(intent: Intent): IBinder {
        super.onBind(intent)
        return binder
    }

    fun setWaveformEnabled(enabled: Boolean) {
        waveformEnabled = enabled
        updateVisualWork()
        if (!enabled) _waveformBins.value = emptyWaveform
    }

    fun setVisualsVisible(ui: Boolean, waveform: Boolean) {
        uiVisible = ui
        waveformVisible = waveform
        updateVisualWork()
    }

    /** The multitrack timeline is on screen: poll every track's waveform too. */
    fun setMultitrackVisible(visible: Boolean) {
        multitrackVisible = visible
        updateVisualWork()
    }

    private fun updateVisualWork() {
        if (!::monitorHandler.isInitialized) return
        monitorHandler.post {
            val anyWaveform = waveformEnabled && uiVisible && (waveformVisible || multitrackVisible)
            AudioEngine.setWaveformEnabled(anyWaveform)
            AudioEngine.setTrackWaveformsEnabled(waveformEnabled && uiVisible && multitrackVisible)
            monitorHandler.removeCallbacks(waveformRunnable)
            if (anyWaveform) monitorHandler.post(waveformRunnable)
        }
    }

    /** -24..+12 dB per track; applies immediately, also while recording. */
    fun setTrackGainDb(track: Int, gainDb: Float) = AudioEngine.setTrackGainDb(track, gainDb)

    /**
     * Routes Pioneer USB output [output] to [source] for multitrack. Blocking USB control
     * transfers: call off the main thread. Returns 0 or a negative native error code.
     */
    fun setTrackSource(output: Int, source: Int, restoreSource: Int = -1): Int =
        if (multitrackSession) AudioEngine.setPioneerTrackSource(output, source, restoreSource) else -1

    /** Current vendor source of Pioneer USB output [output], or -1. Blocking. */
    fun readTrackSource(output: Int): Int =
        if (multitrackSession) AudioEngine.getPioneerTrackSource(output) else -1

    private fun resetMultitrackState() {
        multitrackSession = false
        _trackChannels.value = 0
        _trackLevels.value = FloatArray(0)
        _trackWaveforms.value = emptyList()
        _heardTracks.value = emptySet()
        _failedTracks.value = emptySet()
        _masterChannelOffset.value = -1
    }

    private fun trackPlanFrom(intent: Intent): TrackRecordingPlan {
        val tracks = intent.getIntArrayExtra(EXTRA_TRACKS_ARMED)?.toList().orEmpty()
        val labels = intent.getStringArrayExtra(EXTRA_TRACK_LABELS)?.toList().orEmpty()
        return if (tracks.isNotEmpty() && tracks.size == labels.size) TrackRecordingPlan(tracks, labels)
        else TrackRecordingPlan.NONE
    }

    fun setRecordingGainDb(gainDb: Int) {
        AudioEngine.setRecordingGainDb(gainDb)
    }

    /** Pushes the limiter and pre-record settings to the native engine; safe at any time. */
    fun applyCapturePreferences() {
        val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        AudioEngine.setLimiterEnabled(prefs.getBoolean(PREF_SAFETY_LIMITER, true))
        AudioEngine.setPreRecordEnabled(prefs.getBoolean(PREF_PRE_RECORD, true))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.hasExtra(EXTRA_RECORDING_GAIN_DB) == true) {
            setRecordingGainDb(intent.getIntExtra(EXTRA_RECORDING_GAIN_DB, 12))
        }
        if (_saving.value && intent?.action != ACTION_STOP_ALL && intent?.action != ACTION_DEVICE_DETACHED &&
            intent?.action != ACTION_STOP_LIVE) return START_NOT_STICKY
        if (intent?.action == ACTION_START || intent?.action == ACTION_MONITOR) {
            if (events.closeRequested.value) return START_NOT_STICKY
            if (_state.value is RecordingState.Idle || _state.value is RecordingState.Error) {
                isUsbIsoSession = intent.getIntExtra(EXTRA_CAPTURE_MODE, CAPTURE_MODE_AAUDIO) == CAPTURE_MODE_USB_ISO
            }
        }
        when (intent?.action) {
            ACTION_STOP_ALL -> stopAndClose()
            ACTION_MONITOR -> {
                if (_state.value is RecordingState.Monitoring ||
                    _state.value is RecordingState.Recording ||
                    _state.value is RecordingState.Paused ||
                    _state.value is RecordingState.Preparing) {
                    return START_NOT_STICKY
                }
                pendingRecordingFormat = null
                _state.value = RecordingState.Preparing
                // Promote before native USB open/rate probing can block.
                if (!startForegroundNotification()) {
                    _state.value = RecordingState.Error("Android blocked the recording service -- open the app and try again")
                    stopSelf()
                    return START_NOT_STICKY
                }
                val sampleRate = intent.getIntExtra(EXTRA_SAMPLE_RATE, 48000)
                val bitDepth = intent.getIntExtra(EXTRA_BIT_DEPTH, 24)
                val captureMode = intent.getIntExtra(EXTRA_CAPTURE_MODE, CAPTURE_MODE_AAUDIO)
                if (captureMode == CAPTURE_MODE_USB_ISO) {
                    startUsbIsoSession(
                        fd = intent.getIntExtra(EXTRA_USB_FD, -1),
                        interfaceNumber = intent.getIntExtra(EXTRA_USB_INTERFACE, -1),
                        alternateSetting = intent.getIntExtra(EXTRA_USB_ALT_SETTING, -1),
                        endpointAddress = intent.getIntExtra(EXTRA_USB_ENDPOINT, -1),
                        maxPacketSize = intent.getIntExtra(EXTRA_USB_MAX_PACKET_SIZE, -1),
                        totalChannels = intent.getIntExtra(EXTRA_USB_TOTAL_CHANNELS, 2),
                        subframeSize = intent.getIntExtra(EXTRA_USB_SUBFRAME_SIZE, 4),
                        clockControlInterfaceNumber = intent.getIntExtra(EXTRA_USB_CLOCK_CONTROL_INTERFACE, -1),
                        clockSourceId = intent.getIntExtra(EXTRA_USB_CLOCK_SOURCE_ID, -1),
                        clockSupportsFrequencySet = intent.getBooleanExtra(EXTRA_USB_CLOCK_FREQUENCY_SETTABLE, false),
                        feedbackEndpointAddress = intent.getIntExtra(EXTRA_USB_FEEDBACK_ENDPOINT, -1),
                        feedbackMaxPacketSize = intent.getIntExtra(EXTRA_USB_FEEDBACK_MAX_PACKET_SIZE, -1),
                        vendorId = intent.getIntExtra(EXTRA_USB_VENDOR_ID, -1),
                        productId = intent.getIntExtra(EXTRA_USB_PRODUCT_ID, -1),
                        rawDescriptors = intent.getByteArrayExtra(EXTRA_USB_RAW_DESCRIPTORS) ?: byteArrayOf(),
                        bitDepth = bitDepth,
                        channelOffset = intent.getIntExtra(EXTRA_USB_CHANNEL_OFFSET, 0),
                        sampleRateHint = sampleRate,
                        monitorOnly = true,
                        multitrack = intent.getBooleanExtra(EXTRA_MULTITRACK, false)
                    )
                } else {
                    val deviceId = intent.getIntExtra(EXTRA_DEVICE_ID, -1)
                    val channelCount = intent.getIntExtra(EXTRA_CHANNEL_COUNT, 2)
                    startSession(deviceId, sampleRate, channelCount, bitDepth, monitorOnly = true)
                }
            }

            ACTION_START -> {
                pendingTrackPlan = trackPlanFrom(intent)
                // If already monitoring, just begin encoding.
                if (_state.value is RecordingState.Monitoring) {
                    currentFormat = recordingFormatFrom(intent)
                    beginRecordingNow()
                    return START_NOT_STICKY
                }
                // A record press while automatic monitoring is opening is queued. Opening a
                // second UsbDeviceConnection here would invalidate the first raw USB stream.
                if (_state.value is RecordingState.Preparing) {
                    pendingRecordingFormat = recordingFormatFrom(intent)
                    return START_NOT_STICKY
                }
                if (_state.value is RecordingState.Recording ||
                    _state.value is RecordingState.Paused) {
                    return START_NOT_STICKY
                }
                _state.value = RecordingState.Preparing
                if (!startForegroundNotification()) {
                    _state.value = RecordingState.Error("Android blocked the recording service -- open the app and try again")
                    stopSelf()
                    return START_NOT_STICKY
                }
                // Otherwise, open stream + encode immediately (full recording from idle).
                val sampleRate = intent.getIntExtra(EXTRA_SAMPLE_RATE, 48000)
                val bitDepth = intent.getIntExtra(EXTRA_BIT_DEPTH, 24)
                val format = recordingFormatFrom(intent)
                val captureMode = intent.getIntExtra(EXTRA_CAPTURE_MODE, CAPTURE_MODE_AAUDIO)

                if (captureMode == CAPTURE_MODE_USB_ISO) {
                    startUsbIsoSession(
                        fd = intent.getIntExtra(EXTRA_USB_FD, -1),
                        interfaceNumber = intent.getIntExtra(EXTRA_USB_INTERFACE, -1),
                        alternateSetting = intent.getIntExtra(EXTRA_USB_ALT_SETTING, -1),
                        endpointAddress = intent.getIntExtra(EXTRA_USB_ENDPOINT, -1),
                        maxPacketSize = intent.getIntExtra(EXTRA_USB_MAX_PACKET_SIZE, -1),
                        totalChannels = intent.getIntExtra(EXTRA_USB_TOTAL_CHANNELS, 2),
                        subframeSize = intent.getIntExtra(EXTRA_USB_SUBFRAME_SIZE, 4),
                        clockControlInterfaceNumber = intent.getIntExtra(EXTRA_USB_CLOCK_CONTROL_INTERFACE, -1),
                        clockSourceId = intent.getIntExtra(EXTRA_USB_CLOCK_SOURCE_ID, -1),
                        clockSupportsFrequencySet = intent.getBooleanExtra(EXTRA_USB_CLOCK_FREQUENCY_SETTABLE, false),
                        feedbackEndpointAddress = intent.getIntExtra(EXTRA_USB_FEEDBACK_ENDPOINT, -1),
                        feedbackMaxPacketSize = intent.getIntExtra(EXTRA_USB_FEEDBACK_MAX_PACKET_SIZE, -1),
                        vendorId = intent.getIntExtra(EXTRA_USB_VENDOR_ID, -1),
                        productId = intent.getIntExtra(EXTRA_USB_PRODUCT_ID, -1),
                        rawDescriptors = intent.getByteArrayExtra(EXTRA_USB_RAW_DESCRIPTORS) ?: byteArrayOf(),
                        bitDepth = bitDepth,
                        channelOffset = intent.getIntExtra(EXTRA_USB_CHANNEL_OFFSET, 0),
                        sampleRateHint = sampleRate,
                        format = format,
                        monitorOnly = false,
                        multitrack = intent.getBooleanExtra(EXTRA_MULTITRACK, false)
                    )
                } else {
                    val deviceId = intent.getIntExtra(EXTRA_DEVICE_ID, -1)
                    val channelCount = intent.getIntExtra(EXTRA_CHANNEL_COUNT, 2)
                    startSession(deviceId, sampleRate, channelCount, bitDepth, format, monitorOnly = false)
                }
            }

            ACTION_PAUSE -> pauseSession()
            ACTION_RESUME -> resumeSession()
            ACTION_STOP -> stopSession()
            ACTION_DEVICE_DETACHED -> handleDeviceDetached()
            ACTION_START_LIVE -> startLiveStream(intent)
            ACTION_STOP_LIVE -> stopLiveStream()
        }
        // Deliberately not sticky: if the process is killed mid-recording we do not want to
        // silently resume capturing without the user re-confirming — safer default for a
        // professional recording tool than risking a corrupt/incomplete file being extended.
        return START_NOT_STICKY
    }

    private fun recordingFormatFrom(intent: Intent): RecordingFormat {
        val value = intent.getIntExtra(EXTRA_FORMAT, currentFormat.nativeValue)
        return RecordingFormat.entries.firstOrNull { it.nativeValue == value } ?: RecordingFormat.WAV
    }

    private fun startLiveStream(intent: Intent) {
        val platform = intent.getStringExtra(EXTRA_LIVE_PLATFORM)
            ?.let { runCatching { LivePlatform.valueOf(it) }.getOrNull() }
            ?: LivePlatform.CUSTOM
        val videoMode = intent.getStringExtra(EXTRA_LIVE_VIDEO_MODE)
            ?.let { runCatching { LiveVideoMode.valueOf(it) }.getOrNull() }
            ?: LiveVideoMode.ARTWORK
        val captureReady = _state.value is RecordingState.Monitoring ||
            _state.value is RecordingState.Recording || _state.value is RecordingState.Paused
        if (!captureReady || !AudioEngine.isStreamOpen()) {
            liveStreamController.reject("Connect a mixer and wait for signal before going live", platform, videoMode)
            return
        }
        val usesCamera = videoMode != LiveVideoMode.ARTWORK
        if (usesCamera && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED) {
            liveStreamController.reject("Camera permission is required for camera streaming", platform, videoMode)
            return
        }
        val config = LiveStreamConfig(
            platform = platform,
            serverUrl = intent.getStringExtra(EXTRA_LIVE_SERVER_URL).orEmpty(),
            streamKey = intent.getStringExtra(EXTRA_LIVE_STREAM_KEY).orEmpty(),
            videoMode = videoMode,
            portrait = intent.getBooleanExtra(EXTRA_LIVE_PORTRAIT, false),
            artworkUri = intent.getStringExtra(EXTRA_LIVE_ARTWORK_URI),
            audioBitrate = intent.getIntExtra(
                EXTRA_LIVE_AUDIO_BITRATE,
                when (platform) {
                    LivePlatform.YOUTUBE -> 128_000
                    LivePlatform.MIXCLOUD -> 320_000
                    else -> 256_000
                }
            ).coerceIn(96_000, 320_000),
            quality = com.audiopro.djmrec.streaming.LiveStreamQuality(
                id = "custom",
                label = "Custom",
                width = intent.getIntExtra(EXTRA_LIVE_VIDEO_WIDTH, 1280).coerceIn(320, 3840),
                height = intent.getIntExtra(EXTRA_LIVE_VIDEO_HEIGHT, 720).coerceIn(240, 2160),
                videoBitrate = intent.getIntExtra(EXTRA_LIVE_VIDEO_BITRATE, 5_000_000)
                    .coerceIn(1_000_000, 30_000_000),
                preset = false
            ),
            recordVideo = intent.getBooleanExtra(EXTRA_LIVE_RECORD_VIDEO, platform == LivePlatform.LOCAL),
            extraDestinations = intent.getStringArrayListExtra(EXTRA_LIVE_EXTRA_DESTINATIONS).orEmpty()
        )
        cameraForegroundActive = usesCamera
        if (!startForegroundNotification()) {
            cameraForegroundActive = false
            liveStreamController.reject("Android blocked camera streaming. Keep the app open and try again.", platform, videoMode)
            return
        }
        liveStreamController.start(config, currentSampleRate)
    }

    fun stopLiveStream(errorMessage: String? = null) {
        if (errorMessage == null) liveStreamController.stop()
        else liveStreamController.stopWithError(errorMessage)
    }

    fun clearLiveError() = liveStreamController.clearError()

    fun attachLivePreview(surfaceView: SurfaceView) = liveStreamController.attachPreview(surfaceView)

    fun detachLivePreview() = liveStreamController.detachPreview()

    fun switchLiveCamera() = liveStreamController.switchCamera()

    /** Stops saving MP4 video; a phone-only session ends, a livestream keeps running. */
    fun stopLiveVideoRecording() = liveStreamController.stopVideoRecording()

    fun setCameraLocks(locks: com.audiopro.djmrec.streaming.CameraLocks) = liveStreamController.setCameraLocks(locks)

    fun startSession(
        audioManagerDeviceId: Int,
        sampleRateHint: Int,
        channelCount: Int,
        bitDepth: Int,
        format: RecordingFormat = RecordingFormat.WAV,
        monitorOnly: Boolean = false
    ) {
        if (_state.value is RecordingState.Recording || _state.value is RecordingState.Monitoring) return
        _state.value = RecordingState.Preparing
        isUsbIsoSession = false
        resetMultitrackState()
        isMonitoringOnly = monitorOnly
        currentBitDepth = bitDepth
        currentOutputChannels = 2

        // The native open can block for seconds while probing the device. Run it on the monitor
        // thread so onStartCommand keeps accepting commands -- Stop from the notification must
        // stay responsive even while this is still opening.
        val token = ++sessionOpenToken
        sessionOpening = true
        monitorHandler.post {
            try {
                val negotiatedRate = AudioEngine.open(audioManagerDeviceId, sampleRateHint, channelCount, bitDepth)
                if (abandonStaleOpen(token)) return@post
                if (negotiatedRate <= 0) {
                    failPreparation("Failed to open exclusive audio stream")
                    return@post
                }
                updateRecordingFormat(negotiatedRate, bitDepth)

                if (monitorOnly) {
                    beginMonitoring(token)
                } else {
                    beginEncodingOrFail(bitDepth, format, token)
                }
            } finally {
                sessionOpening = false
            }
        }
    }

    fun startUsbIsoSession(
        fd: Int,
        interfaceNumber: Int,
        alternateSetting: Int,
        endpointAddress: Int,
        maxPacketSize: Int,
        totalChannels: Int,
        subframeSize: Int,
        clockControlInterfaceNumber: Int,
        clockSourceId: Int,
        clockSupportsFrequencySet: Boolean,
        feedbackEndpointAddress: Int,
        feedbackMaxPacketSize: Int,
        vendorId: Int,
        productId: Int,
        rawDescriptors: ByteArray,
        bitDepth: Int,
        channelOffset: Int,
        sampleRateHint: Int,
        format: RecordingFormat = RecordingFormat.WAV,
        monitorOnly: Boolean = false,
        multitrack: Boolean = false
    ) {
        if (_state.value is RecordingState.Recording || _state.value is RecordingState.Monitoring) return
        _state.value = RecordingState.Preparing
        isUsbIsoSession = true
        resetMultitrackState()
        isMonitoringOnly = monitorOnly
        currentBitDepth = bitDepth
        currentOutputChannels = 2

        if (fd < 0 || interfaceNumber < 0 || endpointAddress < 0 || maxPacketSize <= 0) {
            failPreparation("Invalid USB capture parameters")
            releaseIsoConnectionIfNeeded()
            return
        }
        // Off-main open: USB control probing can block on a half-connected mixer (see startSession).
        val token = ++sessionOpenToken
        sessionOpening = true
        monitorHandler.post {
            try {
                val negotiatedRate = AudioEngine.openUsbIso(
                    fd, interfaceNumber, alternateSetting, endpointAddress, maxPacketSize,
                    totalChannels, subframeSize, bitDepth, channelOffset,
                    clockControlInterfaceNumber, clockSourceId, clockSupportsFrequencySet,
                    feedbackEndpointAddress, feedbackMaxPacketSize, vendorId, productId,
                    rawDescriptors, sampleRateHint, multitrack
                )
                if (abandonStaleOpen(token)) return@post
                if (negotiatedRate <= 0) {
                    com.audiopro.djmrec.diagnostics.RemoteDiagnostics.health(
                        "ERROR: Failed to open USB isochronous capture", AudioEngine.getDiagnosticSummary()
                    )
                    failPreparation("Failed to open USB isochronous capture")
                    releaseIsoConnectionIfNeeded()
                    return@post
                }
                updateRecordingFormat(negotiatedRate, bitDepth)
                _trackChannels.value = AudioEngine.getTrackChannelCount()
                multitrackSession = _trackChannels.value > 0
                _masterChannelOffset.value = AudioEngine.getMasterChannelOffset()

                if (monitorOnly) {
                    beginMonitoring(token)
                } else {
                    // Recording a quiet intro is valid. Monitoring/health report silence separately.
                    beginEncodingOrFail(bitDepth, format, token)
                }
            } finally {
                sessionOpening = false
            }
        }
    }

    /** Transitions from Monitoring to Recording: starts the encoder writing to a file. */
    fun beginRecordingNow() {
        if (_state.value !is RecordingState.Monitoring) return
        isMonitoringOnly = false
        beginEncodingOrFail(currentBitDepth, currentFormat)
    }

    /** Shared setup after stream open for monitoring: starts metering without file output. */
    private fun beginMonitoring(openToken: Int = sessionOpenToken) {
        val queuedFormat = pendingRecordingFormat
        if (queuedFormat != null) {
            pendingRecordingFormat = null
            isMonitoringOnly = false
            beginEncodingOrFail(currentBitDepth, queuedFormat, openToken)
            return
        }
        if (abandonStaleOpen(openToken)) return
        acquireWakeLock()
        if (!startForegroundNotification()) {
            AudioEngine.close()
            releaseIsoConnectionIfNeeded()
            failPreparation("Android blocked the recording service -- open the app and try again")
            stopSelf()
            return
        }
        _state.value = RecordingState.Monitoring
        _health.value = RecordingHealth(
            RecordingHealthLevel.GOOD,
            "USB signal ready",
            RecordingOutputManager.freeBytes(),
            Long.MAX_VALUE,
            R.string.health_signal_ready
        )
        startPolling()
    }

    /**
     * Creates and journals the MP3 copy and hands it to the native engine. A failure here only
     * skips the copy; the master recording still starts.
     */
    private fun prepareMp3Companion(sessionId: String): PendingRecordingOutput? {
        val companion = RecordingOutputManager.create(this, sessionId, RecordingFormat.MP3, 1) ?: run {
            Log.w(TAG, "Could not create the MP3 copy; recording the master only")
            return null
        }
        val journaled = runCatching { RecordingSessionStore.addPart(this, companion.toRecord()) }.isSuccess
        val prepared = journaled &&
            AudioEngine.prepareCompanionFd(companion.descriptor.fd, RecordingFormat.MP3.nativeValue)
        runCatching { companion.descriptor.close() }
        if (!prepared) {
            Log.w(TAG, "MP3 copy could not be opened; recording the master only")
            RecordingOutputManager.abandon(this, companion)
            if (journaled) runCatching { RecordingSessionStore.markFinalized(this, companion.uri) }
            return null
        }
        return companion
    }

    /** Shared tail of both [startSession] and [startUsbIsoSession] once the native capture
     *  source is open: creates the output file, starts the encoder, and flips to Recording. */
    private fun beginEncodingOrFail(bitDepth: Int, format: RecordingFormat, openToken: Int = sessionOpenToken) {
        if (abandonStaleOpen(openToken)) return
        val freeBytes = RecordingOutputManager.freeBytes()
        val plannedTracks = if (multitrackSession) {
            val layout = MultitrackLayout.tracks(_trackChannels.value)
            pendingTrackPlan.tracks.mapNotNull { layout.getOrNull(it) }
        } else emptyList()
        val phoneMicOn = getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean(PREF_PHONE_MIC, false)
        trackBytesPerSecond = MultitrackLayout.bytesPerSecond(currentSampleRate, bitDepth, 0, plannedTracks) +
            if (phoneMicOn) RecordingStoragePolicy.worstCaseBytesPerSecond(currentSampleRate, 1, bitDepth) else 0L
        val requiredBytes = RecordingStoragePolicy.requiredStartBytes(bytesPerSecond + trackBytesPerSecond)
        if (freeBytes != Long.MAX_VALUE && freeBytes < requiredBytes) {
            failEncoding(
                if (trackBytesPerSecond > 0) "Not enough free storage for the master and its tracks. Arm fewer tracks or free up space."
                else "Not enough free storage. At least 256 MB is required."
            )
            return
        }

        val sessionId = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        events.lastSaved.value = null
        liveStreamController.clearError()
        val output = RecordingOutputManager.create(this, sessionId, format, 1)
        if (output == null) {
            failEncoding("Failed to create recording in Music/DJMRec")
            return
        }

        val journalStarted = runCatching {
            RecordingSessionStore.begin(
                this,
                sessionId,
                format,
                currentSampleRate,
                bitDepth,
                deviceLabel,
                output.toRecord()
            )
        }.isSuccess
        if (!journalStarted) {
            RecordingOutputManager.abandon(this, output)
            failEncoding("Failed to create crash-recovery journal")
            return
        }
        currentFormat = format
        val settings = getSharedPreferences("settings", Context.MODE_PRIVATE)
        AudioEngine.setTrimLeadingSilence(settings.getBoolean(PREF_TRIM_LEADING_SILENCE, true))
        val companion = if (format != RecordingFormat.MP3 && settings.getBoolean(PREF_MP3_COPY, false)) {
            prepareMp3Companion(sessionId)
        } else {
            null
        }
        val trackPlan = pendingTrackPlan
        pendingTrackPlan = TrackRecordingPlan.NONE
        val tracks = if (multitrackSession) prepareTrackOutputs(sessionId, format, trackPlan) else emptyMap()
        missingTracks = trackPlan.tracks.toSet() - tracks.keys
        val micOutput = if (phoneMicOn) preparePhoneMic(sessionId, format) else null
        val started = AudioEngine.startRecordingFd(output.descriptor.fd, format.nativeValue)
        runCatching { output.descriptor.close() }
        if (!started) {
            RecordingOutputManager.abandon(this, output)
            companion?.let { RecordingOutputManager.abandon(this, it) }
            tracks.values.forEach { RecordingOutputManager.abandon(this, it) }
            micOutput?.let { RecordingOutputManager.abandon(this, it) }
            micCapture.stop()
            micForeground = false
            AudioEngine.clearPendingCompanion()
            AudioEngine.clearPendingTracks()
            RecordingSessionStore.complete(this)
            failEncoding("Failed to start ${format.name} encoder")
            return
        }
        currentCompanion = companion
        currentTrackOutputs.clear()
        currentTrackOutputs.putAll(tracks)
        currentTrackFiles.clear()
        tracks.forEach { (track, file) -> currentTrackFiles[track] = listOf(file.uri) }
        micOutput?.let {
            currentTrackOutputs[AudioEngine.PHONE_MIC_SLOT] = it
            currentTrackLabels[AudioEngine.PHONE_MIC_SLOT] = PhoneMicTrack.LABEL
        }

        currentOutput = output
        events.markerCount.value = 0
        currentSessionId = sessionId
        currentPartIndex = 1
        currentPartStartedElapsed = 0L
        lastCheckpointRealtime = 0L
        safetyStopPending = false

        acquireWakeLock()
        if (!startForegroundNotification()) {
            AudioEngine.close()
            micCapture.stop()
            micForeground = false
            releaseIsoConnectionIfNeeded()
            failPreparation("Android blocked the recording service -- open the app and try again")
            stopSelf()
            return
        }
        _state.value = RecordingState.Recording
        _health.value = RecordingHealth(
            RecordingHealthLevel.GOOD,
            "Recording healthy",
            freeBytes,
            RecordingStoragePolicy.remainingSeconds(freeBytes,
                RecordingStoragePolicy.setBytesPerSecond(format, bytesPerSecond, trackBytesPerSecond, companion != null)),
            R.string.health_recording
        )
        startPolling()
    }

    /**
     * Creates and journals one file per planned track and hands each to the native engine.
     * Track files are lossless; an MP3 set records its tracks as FLAC. A failure skips only
     * that track: the master always records.
     */
    private fun prepareTrackOutputs(
        sessionId: String,
        format: RecordingFormat,
        plan: TrackRecordingPlan
    ): Map<Int, PendingRecordingOutput> {
        if (plan.isEmpty) return emptyMap()
        val trackFormat = if (format == RecordingFormat.MP3) RecordingFormat.FLAC else format
        currentTrackFormat = trackFormat
        currentTrackLabels.clear()
        val prepared = sortedMapOf<Int, PendingRecordingOutput>()
        plan.tracks.zip(plan.labels).forEach { (track, label) ->
            val output = RecordingOutputManager.createTrack(this, sessionId, track + 1, label, trackFormat, 1)
            if (output == null) {
                Log.w(TAG, "Could not create track ${track + 1}; recording without it")
                return@forEach
            }
            val journaled = runCatching { RecordingSessionStore.addPart(this, output.toRecord()) }.isSuccess
            val opened = journaled && AudioEngine.prepareTrackFd(track, output.descriptor.fd, trackFormat.nativeValue)
            runCatching { output.descriptor.close() }
            if (!opened) {
                Log.w(TAG, "Track ${track + 1} could not be opened; recording without it")
                RecordingOutputManager.abandon(this, output)
                if (journaled) runCatching { RecordingSessionStore.markFinalized(this, output.uri) }
                return@forEach
            }
            prepared[track] = output
            currentTrackLabels[track] = label
        }
        return prepared
    }

    /** Meter thread: shows a track or phone-mic file that is not (or no longer) being written. */
    private fun updateFailedTracks() {
        if (_state.value is RecordingState.Monitoring) {
            _failedTracks.value = emptySet()
            return
        }
        val stopped = MultitrackLayout.tracksIn(AudioEngine.getTrackErrorMask())
        _failedTracks.value = missingTracks + stopped - AudioEngine.PHONE_MIC_SLOT
        if (AudioEngine.PHONE_MIC_SLOT in stopped && !_saving.value && micCapture.state.value !is PhoneMicState.Failed) {
            micCapture.unavailable(PhoneMicFailure.FILE)
        }
    }

    /**
     * Opens the built-in mic and its track file for the set about to start: track 99 next to
     * the mixer tracks, in their format (FLAC for an MP3 set). Any failure leaves the mic out
     * and shows why on the recorder screen and in the saved notice; the set always records.
     */
    private fun preparePhoneMic(sessionId: String, format: RecordingFormat): PendingRecordingOutput? {
        val failure = when {
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED -> PhoneMicFailure.PERMISSION
            !promoteForMic() -> PhoneMicFailure.BLOCKED
            else -> micCapture.start(currentSampleRate)
        }
        if (failure != null) return withoutPhoneMic(failure)
        val trackFormat = if (format == RecordingFormat.MP3) RecordingFormat.FLAC else format
        val output = RecordingOutputManager.createTrack(
            this, sessionId, PhoneMicTrack.TRACK_NUMBER, PhoneMicTrack.LABEL, trackFormat, 1
        ) ?: return withoutPhoneMic(PhoneMicFailure.FILE)
        val journaled = runCatching { RecordingSessionStore.addPart(this, output.toRecord()) }.isSuccess
        val opened = journaled &&
            AudioEngine.prepareTrackFd(AudioEngine.PHONE_MIC_SLOT, output.descriptor.fd, trackFormat.nativeValue)
        runCatching { output.descriptor.close() }
        if (!opened) {
            RecordingOutputManager.abandon(this, output)
            if (journaled) runCatching { RecordingSessionStore.markFinalized(this, output.uri) }
            return withoutPhoneMic(PhoneMicFailure.FILE)
        }
        currentTrackFormat = trackFormat
        return output
    }

    private fun withoutPhoneMic(failure: PhoneMicFailure): PendingRecordingOutput? {
        Log.w(TAG, "Recording without the phone mic: $failure")
        micCapture.unavailable(failure)
        micForeground = false
        return null
    }

    /** Re-promotes the foreground service with the microphone type; false when Android refuses. */
    private fun promoteForMic(): Boolean {
        micForeground = true
        if (startForegroundNotification()) return true
        micForeground = false
        return false
    }

    /**
     * Closes the phone mic once the set stopped. Returns the saved-set notice when the mic was
     * on but is missing from (part of) the recording.
     */
    private fun finishPhoneMic(): String? {
        val failure = micCapture.failure
        val recorded = currentTrackOutputs.containsKey(AudioEngine.PHONE_MIC_SLOT)
        val fileFailed = recorded && AudioEngine.getTrackErrorMask() and (1 shl AudioEngine.PHONE_MIC_SLOT) != 0
        micCapture.stop()
        micForeground = false
        return when {
            !recorded && failure != null -> getString(R.string.phone_mic_notice_without, getString(failure.text))
            recorded && (failure != null || fileFailed) ->
                getString(R.string.phone_mic_notice_stopped, getString((failure ?: PhoneMicFailure.FILE).text))
            else -> null
        }
    }

    private fun failEncoding(message: String) {
        if (_liveState.value.isActive) {
            currentOutput = null
            currentSessionId = null
            _state.value = RecordingState.Monitoring
            _health.value = RecordingHealth(RecordingHealthLevel.ERROR, message)
            return
        }
        AudioEngine.close()
        releaseIsoConnectionIfNeeded()
        currentOutput = null
        currentSessionId = null
        failPreparation(message)
    }

    private fun updateRecordingFormat(sampleRate: Int, bitDepth: Int) {
        currentSampleRate = sampleRate
        (application as DjmRecApplication).usbAudioManager.updateNegotiatedSampleRate(sampleRate)
        currentBitDepth = bitDepth
        bytesPerSecond = RecordingStoragePolicy.worstCaseBytesPerSecond(
            sampleRate,
            currentOutputChannels,
            bitDepth
        )
    }

    private fun startPolling() {
        resetHealthTracking()
        monitorHandler.removeCallbacks(meterRunnable)
        monitorHandler.removeCallbacks(waveformRunnable)
        monitorHandler.removeCallbacks(notificationRunnable)
        monitorHandler.removeCallbacks(healthRunnable)
        monitorHandler.post(meterRunnable)
        monitorHandler.post(waveformRunnable)
        monitorHandler.post(notificationRunnable)
        monitorHandler.post(healthRunnable)
    }

    private fun resetHealthTracking() {
        lastUsbStats = LongArray(7)
        usbHealthInitialized = false
        stalledUsbChecks = 0
        lastXRunCount = 0
        safetyStopPending = false
    }

    @Synchronized
    private fun checkpointIfDue() {
        if (_saving.value) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastCheckpointRealtime < CHECKPOINT_INTERVAL_MS) return
        lastCheckpointRealtime = now
        val partBytes = AudioEngine.checkpointRecording()
        if (partBytes < 0) {
            requestSafetyStop("Could not checkpoint recording. File finalized at last safe point.", captureLost = false)
            return
        }
        val journalSaved = runCatching {
            RecordingSessionStore.checkpoint(this, AudioEngine.getElapsedMillis())
        }.isSuccess
        if (!journalSaved) {
            requestSafetyStop("Could not save recovery checkpoint. Recording finalized safely.", captureLost = false)
            return
        }
        if (currentFormat == RecordingFormat.WAV && RecordingStoragePolicy.shouldRollWav(partBytes)) {
            rollWavPart()
        }
    }

    private fun rollWavPart() {
        val sessionId = currentSessionId ?: return
        val previous = currentOutput ?: return
        val nextIndex = currentPartIndex + 1
        val next = RecordingOutputManager.create(this, sessionId, RecordingFormat.WAV, nextIndex)
        if (next == null) {
            requestSafetyStop("Could not create next WAV part. Recording finalized safely.", captureLost = false)
            return
        }
        // Track parts are swapped in by the same native roll, on the master's frame. A track
        // whose next part cannot be prepared keeps writing its current part.
        val nextTracks = sortedMapOf<Int, PendingRecordingOutput>()
        if (currentTrackFormat == RecordingFormat.WAV) currentTrackOutputs.keys.forEach { track ->
            val label = currentTrackLabels[track].orEmpty()
            val number = if (track == AudioEngine.PHONE_MIC_SLOT) PhoneMicTrack.TRACK_NUMBER else track + 1
            val part = RecordingOutputManager.createTrack(this, sessionId, number, label, RecordingFormat.WAV, nextIndex)
                ?: return@forEach
            if (AudioEngine.prepareTrackRollFd(track, part.descriptor.fd, RecordingFormat.WAV.nativeValue)) {
                nextTracks[track] = part
            } else {
                RecordingOutputManager.abandon(this, part)
            }
            runCatching { part.descriptor.close() }
        }
        val rolled = AudioEngine.rollRecordingFd(next.descriptor.fd, RecordingFormat.WAV.nativeValue)
        runCatching { next.descriptor.close() }
        if (!rolled) {
            RecordingOutputManager.abandon(this, next)
            nextTracks.values.forEach { RecordingOutputManager.abandon(this, it) }
            AudioEngine.clearPendingTracks()
            requestSafetyStop("Could not continue WAV recording. Current part finalized safely.", captureLost = false)
            return
        }

        val elapsed = AudioEngine.getElapsedMillis()
        val partJournaled = runCatching { RecordingSessionStore.addPart(this, next.toRecord()) }.isSuccess
        val previousFinalized = RecordingOutputManager.finalize(
            this,
            previous,
            elapsed - currentPartStartedElapsed
        )
        if (previousFinalized) RecordingSessionStore.markFinalized(this, previous.uri)
        nextTracks.forEach { (track, part) ->
            runCatching { RecordingSessionStore.addPart(this, part.toRecord()) }
            currentTrackFiles[track] = currentTrackFiles[track].orEmpty() + part.uri
            currentTrackOutputs.put(track, part)?.let { finished ->
                if (RecordingOutputManager.finalize(this, finished, elapsed - currentPartStartedElapsed)) {
                    RecordingSessionStore.markFinalized(this, finished.uri)
                }
            }
        }
        currentOutput = next
        currentPartIndex = nextIndex
        currentPartStartedElapsed = elapsed
        if (!partJournaled) {
            requestSafetyStop("Could not journal next WAV part. Recording stopped safely.", captureLost = false)
        } else if (!previousFinalized) {
            requestSafetyStop("Previous WAV part could not be published. Recording stopped safely.", captureLost = false)
        }
    }

    /**
     * @param captureLost true when the mixer audio itself failed (USB stalled, stream closed).
     *   Storage-side failures pass false so an active livestream can stay on air.
     */
    private fun requestSafetyStop(message: String, captureLost: Boolean) {
        if (safetyStopPending || _saving.value) return
        safetyStopPending = true
        mainHandler.post {
            if (!_saving.value && (_state.value is RecordingState.Recording || _state.value is RecordingState.Paused)) {
                stopSessionWithError(message, captureLost = captureLost)
            } else {
                safetyStopPending = false
            }
        }
    }

    /**
     * Closes the [UsbAudioManager] connection backing native libusb capture, if this session used it.
     */
    private fun releaseIsoConnectionIfNeeded() {
        if (isUsbIsoSession) {
            (application as DjmRecApplication).usbAudioManager.releaseIsoCaptureConnection()
        }
    }

    /**
     * True when the session open was invalidated by a stop/close that ran while the native open
     * was still probing. Cleans up the just-opened stream so nothing survives an explicit
     * shutdown. Called from the open task itself (the only safe place to touch the engine
     * mid-open) -- see [sessionOpenToken].
     */
    private fun abandonStaleOpen(token: Int): Boolean {
        if (token == sessionOpenToken) return false
        Log.i(TAG, "Session open superseded by stop/close; discarding")
        AudioEngine.close()
        releaseIsoConnectionIfNeeded()
        return true
    }

    private fun failPreparation(message: String) {
        pendingRecordingFormat = null
        _state.value = RecordingState.Error(message)
        _health.value = RecordingHealth(RecordingHealthLevel.ERROR, message)
        dismissNotification()
    }

    /** Marks a track boundary at the current position of the set (and its MP3 copy). */
    fun addTrackMarker() {
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) { markTrack() }
    }

    /**
     * Saves a manual mark. The position comes from the encoder's frame count, so it is where
     * the track is in the file, pre-roll included.
     */
    @Synchronized
    private fun markTrack() {
        val output = currentOutput ?: return
        if (_state.value !is RecordingState.Recording) return
        val elapsed = AudioEngine.getElapsedMillis()
        runCatching {
            // WAV parts each start at 0; the MP3 copy is one file for the whole set.
            val added = TrackMarkerStore.add(this, output.uri, elapsed - currentPartStartedElapsed).also {
                currentCompanion?.let { companion -> TrackMarkerStore.add(this, companion.uri, elapsed) }
            }
            if (added) events.markerCount.value++
        }.onFailure {
            _health.value = RecordingHealth(RecordingHealthLevel.ERROR, "Could not save the track marker. Audio is still recording.",
                textRes = R.string.health_marker_failed)
        }
    }

    fun pauseSession() {
        if (_state.value !is RecordingState.Recording) return
        AudioEngine.pauseRecording()
        micCapture.pause()
        _state.value = RecordingState.Paused
        updateNotification()
    }

    fun resumeSession() {
        if (_state.value !is RecordingState.Paused) return
        AudioEngine.resumeRecording()
        micCapture.resume()
        _state.value = RecordingState.Recording
        updateNotification()
    }

    fun stopSession(notice: String? = null) {
        if (_saving.value) return
        pendingRecordingFormat = null
        if (_state.value is RecordingState.Preparing || _state.value is RecordingState.Error) {
            sessionOpenToken++ // cancel an in-flight session open, if any
            stopLiveStream()
            if (!sessionOpening) {
                AudioEngine.close()
                releaseIsoConnectionIfNeeded()
            }
            _state.value = RecordingState.Idle
            _health.value = RecordingHealth.Ready
            dismissNotification()
            stopSelfAfterVideo()
            return
        }
        if (_state.value is RecordingState.Idle || _state.value is RecordingState.Monitoring) {
            // Full stop from monitoring: close the stream.
            if (_state.value is RecordingState.Monitoring) {
                stopLiveStream()
                AudioEngine.close()
                releaseIsoConnectionIfNeeded()
                releaseWakeLock()
                _state.value = RecordingState.Idle
                resetMultitrackState()
                _health.value = RecordingHealth.Ready
                dismissNotification()
                stopSelfAfterVideo()
            }
            return
        }
        _saving.value = true
        updateNotification()
        lifecycleScope.launch {
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                synchronized(this@RecordingService) { runCatching {
                    val savedOutput = currentOutput
                    val companionName = currentCompanion?.displayName
                    val partStart = currentPartStartedElapsed
                    val sessionId = currentSessionId
                    val duration = AudioEngine.stopRecording()
                    val micNotice = finishPhoneMic()
                    val micSaved = currentTrackOutputs.containsKey(AudioEngine.PHONE_MIC_SLOT)
                    val (tracks, trackNotice, silentTracks) = trackSummary()
                    val finalized = finalizeCurrentOutput(duration)
                    val complete = finalized && RecordingSessionStore.completeIfFinalized(this@RecordingService)
                    StopResult(
                        (duration - partStart).coerceAtLeast(0L), complete, savedOutput, companionName,
                        tracks, sessionId?.takeIf { tracks > 0 || micSaved }?.let(RecordingOutputManager::trackFolder),
                        listOfNotNull(trackNotice, micNotice).joinToString(" ").ifEmpty { null }, micSaved, silentTracks
                    )
                } }
            }
            currentSessionId = null
            currentPartIndex = 0
            val stop = result.getOrDefault(StopResult(0L, false, null, null))
            val (duration, complete, savedOutput, companionName) = stop
            if (!complete) {
                stopSessionWithError("Recording stopped; publication failed. Recovery will retry on next launch.",
                    alreadyStopped = true, captureLost = false)
            } else {
                savedOutput?.let {
                    events.lastSaved.value = com.audiopro.djmrec.audio.SavedRecording(
                        it.uri, it.displayName, duration,
                        notice = listOfNotNull(notice, stop.trackNotice).joinToString(" ").ifEmpty { null },
                        alsoSaved = companionName,
                        tracksSaved = stop.tracksSaved,
                        tracksFolder = stop.tracksFolder,
                        phoneMicSaved = stop.phoneMicSaved,
                        silentTracks = stop.silentTracks
                    )
                }
                _state.value = RecordingState.Monitoring
                isMonitoringOnly = true
                _awaitingAudio.value = false
                _health.value = RecordingHealth(RecordingHealthLevel.GOOD, "Saved to Music/DJMRec", RecordingOutputManager.freeBytes(), Long.MAX_VALUE,
                    R.string.health_saved)
                safetyStopPending = false
            }
            _saving.value = false
            if (complete) updateNotification()
            if (closeAfterSave) closeCaptureAndTask()
        }
    }

    private fun stopAndClose() {
        closeAfterSave = true
        events.closeRequested.value = true
        if (_saving.value) return
        if (_state.value is RecordingState.Recording || _state.value is RecordingState.Paused) stopSession()
        else closeCaptureAndTask()
    }

    private fun closeCaptureAndTask() {
        sessionOpenToken++ // invalidate any session open still probing in the background
        stopLiveStream()
        if (!sessionOpening) {
            AudioEngine.close()
            releaseIsoConnectionIfNeeded()
        }
        releaseWakeLock()
        _state.value = RecordingState.Idle
        _levels.value = StereoLevels(floorLevel, floorLevel)
        _waveformBins.value = emptyWaveform
        resetMultitrackState()
        // Clear callbacks first, then let the monitor thread run the final cancel: any
        // notification update already executing there is serialized before it, so it cannot
        // re-post the ongoing notification after it has been removed.
        monitorHandler.removeCallbacksAndMessages(null)
        dismissNotification()
        (getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).appTasks.forEach { it.finishAndRemoveTask() }
        stopSelfAfterVideo()
    }

    private fun finalizeCurrentOutput(totalDurationMillis: Long): Boolean {
        val companionFinalized = finalizeCompanionOutput(totalDurationMillis)
        val tracksFinalized = finalizeTrackOutputs(totalDurationMillis)
        val output = currentOutput ?: return companionFinalized && tracksFinalized
        val partDuration = (totalDurationMillis - currentPartStartedElapsed).coerceAtLeast(0)
        val finalized = RecordingOutputManager.finalize(this, output, partDuration)
        if (finalized) runCatching { RecordingSessionStore.markFinalized(this, output.uri) }
        currentOutput = null
        return finalized && companionFinalized && tracksFinalized
    }

    /** Publishes every track file; each one's last part spans the master's last part. */
    private fun finalizeTrackOutputs(totalDurationMillis: Long): Boolean {
        if (currentTrackOutputs.isEmpty()) return true
        val partDuration = (totalDurationMillis - currentPartStartedElapsed).coerceAtLeast(0)
        var allFinalized = true
        currentTrackOutputs.values.forEach { output ->
            val finalized = RecordingOutputManager.finalize(this, output, partDuration)
            if (finalized) runCatching { RecordingSessionStore.markFinalized(this, output.uri) }
            allFinalized = allFinalized && finalized
        }
        currentTrackOutputs.clear()
        return allFinalized
    }

    /** For the saved-set dialog: track count, a notice for tracks that failed, and the files without any sound. */
    private fun trackSummary(): Triple<Int, String?, Map<Int, List<Uri>>> {
        val tracks = currentTrackOutputs.keys - AudioEngine.PHONE_MIC_SLOT // reported by finishPhoneMic()
        val failed = tracks intersect MultitrackLayout.tracksIn(AudioEngine.getTrackErrorMask())
        val silent = tracks - failed - MultitrackLayout.tracksIn(AudioEngine.getTrackSoundMask())
        fun notice(@PluralsRes text: Int, lost: Set<Int>) = if (lost.isEmpty()) null
            else resources.getQuantityString(text, lost.size, lost.joinToString(", ") { "${it + 1}" })
        val notices = listOfNotNull(notice(R.plurals.recording_notice_tracks_failed, failed),
            notice(R.plurals.recording_notice_tracks_missing, missingTracks))
        return Triple(tracks.size, notices.joinToString(" ").ifEmpty { null },
            silent.associate { it + 1 to currentTrackFiles[it].orEmpty() })
    }

    /** The MP3 copy spans the whole set (it never rolls over like WAV parts). */
    private fun finalizeCompanionOutput(totalDurationMillis: Long): Boolean {
        val companion = currentCompanion ?: return true
        currentCompanion = null
        if (AudioEngine.getCompanionErrorCode() != 0) {
            Log.w(TAG, "MP3 copy reported error ${AudioEngine.getCompanionErrorCode()}; publishing what was written")
        }
        val finalized = RecordingOutputManager.finalize(this, companion, totalDurationMillis)
        if (finalized) runCatching { RecordingSessionStore.markFinalized(this, companion.uri) }
        return finalized
    }

    @Synchronized
    private fun stopSessionWithError(message: String, alreadyStopped: Boolean = false, captureLost: Boolean = true) {
        // A storage-side failure only ends the recording: the mixer audio is still healthy, so a
        // running livestream must not be taken off air with it.
        val keepCapture = !captureLost && _liveState.value.isActive && AudioEngine.isStreamOpen()
        if (!keepCapture) stopLiveStream("The stream ended: $message")
        val savedOutput = currentOutput
        val partStart = currentPartStartedElapsed
        val duration = if (alreadyStopped) AudioEngine.getElapsedMillis() else AudioEngine.stopRecording()
        finishPhoneMic()
        val trackNotice = trackSummary().second
        val finalized = finalizeCurrentOutput(duration)
        if (finalized) RecordingSessionStore.completeIfFinalized(this)
        if (keepCapture) {
            val reason = message.trimEnd().let { if (it.endsWith('.')) it else "$it." }
            currentSessionId = null
            currentPartIndex = 0
            isMonitoringOnly = true
            _awaitingAudio.value = false
            _state.value = RecordingState.Monitoring
            _health.value = RecordingHealth(
                RecordingHealthLevel.ERROR,
                "$reason Livestream continues.",
                RecordingOutputManager.freeBytes(),
                0
            )
            if (finalized && savedOutput != null) {
                events.lastSaved.value = com.audiopro.djmrec.audio.SavedRecording(
                    savedOutput.uri,
                    savedOutput.displayName,
                    (duration - partStart).coerceAtLeast(0L),
                    notice = listOfNotNull(getString(R.string.recording_notice_livestream_running, MessageTranslator.translate(this, reason)),
                        trackNotice).joinToString(" ")
                )
            }
            safetyStopPending = false
            updateNotification()
            return
        }
        AudioEngine.close()
        releaseIsoConnectionIfNeeded()
        releaseWakeLock()
        resetMultitrackState()
        currentSessionId = null
        currentPartIndex = 0
        isMonitoringOnly = false
        _awaitingAudio.value = false
        _state.value = RecordingState.Error(message)
        _health.value = RecordingHealth(
            RecordingHealthLevel.ERROR,
            message,
            RecordingOutputManager.freeBytes(),
            0
        )
        dismissNotification()
        safetyStopPending = false
    }

    private fun handleDeviceDetached() {
        if (_saving.value) { closeAfterSave = true; return }
        pendingRecordingFormat = null
        if (_state.value is RecordingState.Recording || _state.value is RecordingState.Paused) {
            stopSessionWithError("USB mixer disconnected. Recording finalized safely.")
            return
        }
        sessionOpenToken++ // detach during Preparing: let the in-flight open clean up after itself
        stopLiveStream("The stream ended: USB mixer disconnected")
        if (!sessionOpening) {
            AudioEngine.close()
            releaseIsoConnectionIfNeeded()
        }
        releaseWakeLock()
        resetMultitrackState()
        _state.value = RecordingState.Error("USB mixer disconnected")
        _health.value = RecordingHealth(RecordingHealthLevel.ERROR, "USB mixer disconnected")
        dismissNotification()
    }

    fun setDeviceLabel(label: String) {
        deviceLabel = label
    }

    @Synchronized
    override fun onDestroy() {
        (application as DjmRecApplication).youtubeCoordinator.finishYouTubeSession()
        if (::liveStreamController.isInitialized) liveStreamController.release()
        if (_state.value is RecordingState.Recording || _state.value is RecordingState.Paused) {
            val duration = AudioEngine.stopRecording()
            micCapture.stop()
            if (finalizeCurrentOutput(duration)) RecordingSessionStore.completeIfFinalized(this)
        }
        if (_state.value !is RecordingState.Idle) {
            AudioEngine.close()
            releaseIsoConnectionIfNeeded()
        }
        releaseWakeLock()
        sessionOpenToken++
        monitorHandler.removeCallbacksAndMessages(null)
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)
        monitorThread.quitSafely()
        super.onDestroy()
    }

    // --- WakeLock -----------------------------------------------------------------------

    /**
     * Keeps the CPU awake while capturing. Called on every health tick, which also RENEWS the
     * safety timeout -- `WakeLock.acquire(timeout)` does NOT extend an existing timeout (the
     * earlier release callback still fires), so the lock is released and re-acquired here.
     * Without this renewal any recording longer than the timeout would silently die.
     */
    private fun acquireWakeLock() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        val lock = wakeLock ?: powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK, "djmrec:recording"
        ).apply {
            setReferenceCounted(false)
        }.also { wakeLock = it }
        if (lock.isHeld) lock.release()
        lock.acquire(TimeUnit.HOURS.toMillis(6))
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    // --- Notification --------------------------------------------------------------------

    private fun createNotificationChannel() {
        val channel = NotificationChannelCompat.Builder(CHANNEL_ID, android.app.NotificationManager.IMPORTANCE_LOW)
            .setName(getString(R.string.notification_channel_name))
            .setDescription(getString(R.string.notification_channel_desc))
            .setShowBadge(false)
            .build()
        NotificationManagerCompat.from(this).createNotificationChannel(channel)
    }

    /**
     * Returns false instead of crashing when the OS refuses to promote this service to
     * foreground -- observed on-device as `SecurityException: Starting FGS with type
     * microphone ... requires ... and the app must be in the eligible state/exemptions`,
     * thrown from deep inside `Service.startForeground()` itself (i.e. after
     * `ContextCompat.startForegroundService()` on the caller side already returned normally --
     * catching there, as [com.audiopro.djmrec.ui.MainViewModel.startForegroundServiceSafely]
     * does, is not enough). This can happen even with RECORD_AUDIO granted and
     * FOREGROUND_SERVICE_MICROPHONE declared: Android 14+ additionally requires the app to be
     * in a narrow "recently interacted with" eligibility window for a microphone-type FGS
     * specifically, which a device-attach auto-start can miss by the time onStartCommand runs.
     */
    private fun startForegroundNotification(): Boolean {
        val notification = buildNotification()
        // minSdk is 29 (Q), so the ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE overload is
        // always available — no legacy startForeground(id, notification) fallback needed.
        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            (if (isUsbIsoSession) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                else ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) or
                (if (micForeground) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0) or
                if (cameraForegroundActive) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0
        } else {
            0
        }
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundType)
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "startForeground refused by the OS: ${e.message}")
            false
        } catch (e: IllegalStateException) {
            Log.w(TAG, "startForeground refused by the OS: ${e.message}")
            false
        }
    }

    private fun updateNotification() {
        val savingVideo = _liveState.value.savingVideo
        val active = _saving.value || _state.value is RecordingState.Recording ||
            _state.value is RecordingState.Paused || _state.value is RecordingState.Monitoring || savingVideo
        if (!active) return
        if (events.closeRequested.value && !_saving.value && !savingVideo) return
        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (canNotify) {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification())
        }
    }

    /**
     * Removes the foreground notification and guarantees no racing notification refresh
     * re-posts it afterwards: the final `cancel` is serialized on [monitorHandler], the same
     * thread that runs the periodic notification updates.
     */
    private fun dismissNotification() {
        // The stopped video is joined in the background afterwards; leaving the foreground now could get it killed.
        if (_liveState.value.savingVideo) {
            dismissAfterVideo = true
            updateNotification()
            return
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (::monitorHandler.isInitialized) {
            monitorHandler.post { NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID) }
        } else {
            NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)
        }
    }

    private fun buildNotification(): Notification {
        val isPaused = _state.value is RecordingState.Paused
        val isRecording = _state.value is RecordingState.Recording || isPaused
        val live = _liveState.value
        val elapsed = formatElapsed(_elapsedMillis.value)
        val hasSignal = _levels.value.recentPeakDb > -50f

        val contentIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleAction = if (isPaused) {
            NotificationCompat.Action(
                android.R.drawable.ic_media_play, getString(R.string.action_resume),
                servicePendingIntent(ACTION_RESUME)
            )
        } else {
            NotificationCompat.Action(
                android.R.drawable.ic_media_pause, getString(R.string.action_pause),
                servicePendingIntent(ACTION_PAUSE)
            )
        }
        val finishingVideo = live.finishingVideo && !live.isActive
        val title = when {
            _saving.value -> getString(R.string.notification_saving)
            finishingVideo && !isRecording -> getString(R.string.notification_finishing_video)
            live.isActive && live.localOnly -> getString(R.string.notification_recording_video)
            live.isActive -> getString(R.string.notification_live_on, MessageTranslator.translate(this, live.platform?.label ?: "RTMP"))
            isPaused -> getString(R.string.notification_title_paused)
            isRecording -> getString(R.string.notification_title_recording, deviceLabel)
            else -> getString(R.string.notification_device_connected, deviceLabel)
        }
        val healthWarning = _health.value.takeIf {
            it.level == RecordingHealthLevel.LOW_BATTERY || it.level == RecordingHealthLevel.OVERHEATING
        }?.let { if (it.textRes != 0) getString(it.textRes, it.textArg) else MessageTranslator.translate(this, it.message) }
        val rec = if (isRecording) getString(R.string.notification_rec_elapsed, elapsed) else null
        fun withRec(line: String) = listOfNotNull(line, rec).joinToString(" | ")
        val text = when {
            finishingVideo -> withRec(MessageTranslator.translate(this, live.videoJoinMessage.orEmpty()))
            live.cameraLost -> withRec(getString(R.string.camera_taken))
            live.status == LiveStreamStatus.LIVE && live.localOnly -> withRec(getString(R.string.live_saving_video_joined))
            healthWarning != null -> withRec(healthWarning)
            live.status == LiveStreamStatus.LIVE ->
                withRec(getString(R.string.notification_streaming, live.bitrateBitsPerSecond / 1_000_000f))
            live.isActive -> MessageTranslator.translate(this, live.message)
            // Phone in the booth, screen locked: this is where a DJ sees that the stream is gone.
            live.status == LiveStreamStatus.ERROR -> withRec(MessageTranslator.translate(this, live.message))
            isRecording && !isPaused && _awaitingAudio.value -> getString(R.string.notification_waiting_audio)
            isRecording -> listOfNotNull(getString(R.string.notification_text_elapsed, elapsed),
                getString(R.string.notification_signal).takeIf { hasSignal && !isPaused }).joinToString(" | ")
            else -> getString(if (hasSignal) R.string.health_signal_ready else R.string.notification_waiting_signal)
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            // Full transport controls on the lock screen -- recordings are managed while the
            // phone stays locked during a set.
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        // While saving, transport actions would no-op (onStartCommand drops them), so show none.
        if (isRecording && !_saving.value) {
            builder.addAction(toggleAction)
            builder.addAction(
                NotificationCompat.Action(
                    android.R.drawable.ic_menu_save,
                    getString(R.string.action_stop_save),
                    servicePendingIntent(ACTION_STOP)
                )
            )
        }
        if (live.isActive) {
            builder.addAction(
                NotificationCompat.Action(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    getString(R.string.notification_stop_live),
                    servicePendingIntent(ACTION_STOP_LIVE)
                )
            )
        }
        if (!isRecording && !_saving.value) {
            builder.addAction(
                NotificationCompat.Action(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    getString(R.string.action_stop_close),
                    servicePendingIntent(ACTION_STOP_ALL)
                )
            )
        }
        return builder.build()
    }

    private fun servicePendingIntent(action: String): PendingIntent {
        val intent = Intent(this, RecordingService::class.java).setAction(action)
        return PendingIntent.getService(
            this, action.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun formatElapsed(millis: Long): String {
        val totalSeconds = millis / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}

private data class StopResult(
    val partDurationMillis: Long,
    val complete: Boolean,
    val savedOutput: PendingRecordingOutput?,
    val companionName: String?,
    val tracksSaved: Int = 0,
    val tracksFolder: String? = null,
    val trackNotice: String? = null,
    val phoneMicSaved: Boolean = false,
    val silentTracks: Map<Int, List<Uri>> = emptyMap()
)
