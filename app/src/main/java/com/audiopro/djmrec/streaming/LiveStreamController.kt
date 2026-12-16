package com.audiopro.djmrec.streaming

import android.content.Context
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.media.MediaCodec
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceView
import com.pedro.common.ConnectChecker
import com.pedro.encoder.CodecErrorCallback
import com.pedro.encoder.input.sources.video.Camera2Source
import com.pedro.encoder.input.sources.video.VideoSource
import com.pedro.encoder.input.video.CameraCallbacks
import com.pedro.encoder.input.video.CameraHelper
import com.pedro.encoder.input.video.FrameCapturedCallback
import com.pedro.encoder.utils.CodecUtil
import com.pedro.encoder.utils.CodecUtil.CodecTypeError
import com.pedro.library.base.recording.RecordController
import com.pedro.library.multiple.MultiStream
import com.pedro.library.multiple.MultiType
import com.audiopro.djmrec.storage.PendingVideoOutput
import com.audiopro.djmrec.storage.RecordingOutputManager
import com.audiopro.djmrec.storage.VideoOutputManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.FileDescriptor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class LiveStreamController(context: Context) : ConnectChecker {
    private companion object {
        const val TAG = "LiveStreamController"
        /** Reconnect attempts per outage (about 5 minutes with [reconnectDelayMs]); refilled after every successful (re)connect. */
        const val MAX_RECONNECT_ATTEMPTS = 14
        /** RootEncoder wants a path; SegmentedMp4RecordController takes files from its sink. */
        const val VIDEO_RECORD_LABEL = "djmrec-video-segments"
        const val STORAGE_CHECK_SECONDS = 10L
        /** Heat protection: frame rate and share of the chosen bitrate while overheating. */
        const val OVERHEAT_FPS = 15
        const val OVERHEAT_BITRATE_PERCENT = 60
        /** RootEncoder's camera transform for a landscape frame (prepareVideo with rotation 0). */
        const val LANDSCAPE_TRANSFORM = 270
    }

    private val appContext = context.applicationContext
    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "DjmRtmpController")
    }
    private val _state = MutableStateFlow(LiveStreamState())
    val state: StateFlow<LiveStreamState> = _state.asStateFlow()

    private var stream: MultiStream? = null
    /** Every destination of [stream]: the main one first, at index 0 of its type. */
    private var destinations: List<Pair<MultiType, Int>> = emptyList()
    private var config: LiveStreamConfig? = null
    /** Failed reconnects in the current outage; sets the backoff. */
    @Volatile private var reconnectAttempt = 0
    private var previewView: SurfaceView? = null
    @Volatile
    private var validationFuture: ScheduledFuture<*>? = null
    private var progressFuture: ScheduledFuture<*>? = null
    private val progressWatchdog = MediaProgressWatchdog()
    private val cameraFramesCaptured = AtomicLong(0)
    // Replaced per stream on the executor; only read by onNewBitrate on the main thread.
    @Volatile
    private var adaptiveVideoBitrate: AdaptiveVideoBitrate? = null
    @Volatile
    private var userStopping = false
    private var storageFuture: ScheduledFuture<*>? = null
    private var bannerFuture: ScheduledFuture<*>? = null
    /** Open MP4 segments by index; written from RootEncoder's muxer coroutine. */
    private val videoSegments = ConcurrentHashMap<Int, PendingVideoOutput>()
    /** Session and published segments of the video being saved; [finishVideo] hands them to [joinExecutor]. */
    private var videoSessionId: String? = null
    private var videoParts: List<VideoPart> = emptyList()
    /** Joins stopped videos on its own low-priority thread, so a long join never holds up the stream or audio. */
    private val joinExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); runnable.run() }, "DjmVideoJoin")
    }
    private val pendingJoins = AtomicInteger()
    private var recordBitrate = 0
    @Volatile
    private var overheating = false
    /** Latest lens focus distance from the camera, used to freeze focus where it is. */
    @Volatile
    private var lastFocusDistance: Float? = null

    private val recordListener = object : RecordController.Listener {
        override fun onStatusChange(status: RecordController.Status) {
            Log.i(TAG, "Video recording: $status")
        }

        override fun onError(e: Exception?) {
            val reason = e?.message ?: "write error"
            runCatching { executor.execute { stopVideoRecording("Video recording stopped: $reason") } }
        }
    }

    fun start(config: LiveStreamConfig, sampleRate: Int) {
        val endpoint = if (!config.streams) null else runCatching { config.extraEndpoints(); config.endpoint() }.getOrElse {
            replaceState(LiveStreamState(
                LiveStreamStatus.ERROR,
                it.message ?: "Invalid streaming settings",
                config.platform,
                config.videoMode
            ))
            return
        }
        if (!config.streams && config.videoMode == LiveVideoMode.ARTWORK) {
            reject("Choose the rear or front camera to record video", config.platform, config.videoMode)
            return
        }
        if (_state.value.isActive) return
        replaceState(LiveStreamState(
            LiveStreamStatus.PREPARING,
            "Preparing AAC and H.264 encoders",
            config.platform,
            config.videoMode
        ))
        executor.execute {
            runCatching { startInternal(config, sampleRate, endpoint) }.onFailure { error ->
                stopInternal(LiveStreamState(LiveStreamStatus.ERROR,
                    "Livestream setup failed (${error.javaClass.simpleName}). Check camera access and retry.",
                    config.platform, config.videoMode))
            }
        }
    }

    private fun startInternal(config: LiveStreamConfig, sampleRate: Int, endpoint: String?) {
        // Compose can create its SurfaceView before the service handles ACTION_START_LIVE.
        // Keep that view across stream replacement or preview remains permanently black.
        stopInternal(null, preservePreview = true)
        if (config.videoMode == LiveVideoMode.ARTWORK && config.artworkUri.isNullOrBlank()) {
            stopInternal(
                LiveStreamState(
                    LiveStreamStatus.ERROR,
                    "Choose custom artwork before going live",
                    config.platform,
                    config.videoMode
                )
            )
            return
        }
        val audioFormat = StreamAudioFormat.fromCapture(sampleRate)
        if (audioFormat == null) {
            stopInternal(LiveStreamState(LiveStreamStatus.ERROR,
                "Mixer reported unsupported rate $sampleRate Hz. Reconnect the mixer to detect its clock again.",
                config.platform, config.videoMode))
            return
        }
        this.config = config
        reconnectAttempt = 0
        cameraFramesCaptured.set(0)
        adaptiveVideoBitrate = AdaptiveVideoBitrate(config.videoBitrate)
        recordBitrate = VideoRecordingPolicy.recordBitrate(config.quality.height)
        lastFocusDistance = null
        userStopping = false
        // The saved file gets full mixer quality; the one AAC encoder feeds stream and file alike.
        val audioBitrate = if (config.recordVideo) VideoRecordingPolicy.AUDIO_BITRATE else config.audioBitrate
        val freeBytes = RecordingOutputManager.freeBytes()
        val videoStorageOk = !config.recordVideo || freeBytes == Long.MAX_VALUE ||
            VideoRecordingPolicy.minutesRemaining(freeBytes, recordBitrate) >= 5
        if (!config.streams && !videoStorageOk) {
            stopInternal(LiveStreamState(LiveStreamStatus.ERROR,
                "Not enough free storage for video. Free at least ${VideoRecordingPolicy.MIN_FREE_BYTES / 1_000_000_000 + 1} GB and try again.",
                config.platform, config.videoMode))
            return
        }
        val recordVideo = config.recordVideo && videoStorageOk
        Log.i(TAG, "Preparing ${config.platform.label} stream: ${config.videoMode}, ${sampleRate}Hz")
        val sourceFailure: (String) -> Unit = { reason ->
            Log.e(TAG, "Livestream source failed: $reason")
            executor.execute {
                stopInternal(
                    LiveStreamState(
                        LiveStreamStatus.ERROR,
                        reason,
                        config.platform,
                        config.videoMode
                    )
                )
            }
        }
        val videoSource = createVideoSource(config, sourceFailure)
        val audioSource = DjmPcmAudioSource(sampleRate, sourceFailure) { totalBytes, peakDb ->
            _state.update { state ->
                if (state.isActive) state.copy(audioPcmBytes = totalBytes, audioPeakDb = peakDb)
                else state
            }
        }
        // One encoder feeds every destination. The main one drives status, reconnects and the
        // adaptive bitrate; an extra one that fails stops on its own and leaves the rest live.
        val urls = if (endpoint == null) emptyList() else listOf(endpoint) + config.extraEndpoints()
        val targets = urls.mapIndexed { i, url -> url.typeOf() to urls.take(i).count { it.typeOf() == url.typeOf() } }
        val checkers = targets.mapIndexed { i, (type, index) -> if (i == 0) this else ExtraDestination(type, index, i) }
        fun checkersOf(type: MultiType) = targets.indices.filter { targets[it].first == type }.map { checkers[it] }.toTypedArray()
        val candidate = MultiStream(appContext, checkersOf(MultiType.RTMP), emptyArray(), checkersOf(MultiType.SRT),
            emptyArray(), videoSource, audioSource)
        destinations = targets
        candidate.setEncoderErrorCallback(object : CodecErrorCallback {
            override fun onCodecError(type: CodecTypeError, e: MediaCodec.CodecException) {
                sourceFailure("${type.label()} encoder failed: ${e.diagnosticInfo}")
            }

            override fun onEncodeError(type: CodecTypeError, e: IllegalStateException): Boolean {
                Log.e(TAG, "${type.label()} encoder crashed; attempting recovery", e)
                return true
            }
        })
        // prepareVideo owns both encoder shape and camera transform. Letting the sensor or a
        // later setOrientation call change only the transform stretches it inside the fixed frame.
        candidate.getGlInterface().autoHandleOrientation = false
        stream = candidate
        val preparation = runCatching {
            destinations.forEach { (type, index) ->
                candidate.getStreamClient(type, index).apply {
                    setLogs(false)
                    setReTries(MAX_RECONNECT_ATTEMPTS)
                    setCheckServerAlive(true)
                }
            }
            com.audiopro.djmrec.diagnostics.RemoteDiagnostics.event("StreamingAudio",
                "LiveStreamController.prepare: capture=${audioFormat.captureRate}Hz stereo PCM16; " +
                    "AAC=${audioFormat.encoderRate}Hz/${audioBitrate}bps; FIR resampling=${sampleRate != audioFormat.encoderRate}")
            fun prepareAac(audioCodec: CodecUtil.CodecType): Boolean {
                candidate.forceCodecType(CodecUtil.CodecType.FIRST_COMPATIBLE_FOUND, audioCodec)
                return candidate.prepareAudio(sampleRate = audioFormat.encoderRate, isStereo = true, bitrate = audioBitrate)
            }
            // Vendor AAC encoders (RootEncoder's first pick) can deliver less than asked; Android's own takes 320 kbps.
            check(prepareAac(CodecUtil.CodecType.SOFTWARE) || prepareAac(CodecUtil.CodecType.FIRST_COMPATIBLE_FOUND)) {
                "AAC audio preparation failed at ${audioFormat.encoderRate} Hz stereo. Check device encoder support."
            }
            check(prepareVideo(candidate, config, recordVideo)) {
                if (config.videoMode == LiveVideoMode.ARTWORK) "Artwork/H.264 preparation failed. Choose a readable image."
                else "Camera/H.264 preparation failed. Close other camera apps and check camera permission."
            }
        }
        if (preparation.isFailure) {
            stopInternal(LiveStreamState(LiveStreamStatus.ERROR,
                preparation.exceptionOrNull()?.message ?: "Livestream preparation failed",
                config.platform, config.videoMode))
            return
        }
        if (endpoint == null) {
            // Phone-only: the MP4 recording is the whole session.
            if (!startVideoRecording(candidate)) {
                stopInternal(LiveStreamState(LiveStreamStatus.ERROR,
                    "Could not start video recording. Check storage and camera access.",
                    config.platform, config.videoMode))
                return
            }
            _state.update {
                it.copy(
                    status = LiveStreamStatus.LIVE,
                    message = "Recording video to Movies/DJMRec",
                    startedAtMillis = SystemClock.elapsedRealtime()
                )
            }
            previewView?.let(::startPreviewIfReady)
            if (overheating) applyThermalLimits()
            return
        }
        replaceState(LiveStreamState(
            LiveStreamStatus.CONNECTING,
            "Connecting securely to ${config.platform.label}",
            config.platform,
            config.videoMode,
            videoMessage = if (config.recordVideo && !recordVideo) "Not enough free storage to save video" else null
        ))
        runCatching {
            urls.forEachIndexed { index, url -> candidate.startStream(destinations[index].first, destinations[index].second, url) }
            showNowPlaying(candidate, config.portraitPicture)
            previewView?.let(::startPreviewIfReady)
        }.onFailure { error ->
            Log.e(TAG, "Could not start RTMP stream", error)
            stopInternal(
                LiveStreamState(
                    LiveStreamStatus.ERROR,
                    "Could not start camera, encoders, or RTMP connection",
                    config.platform,
                    config.videoMode
                )
            )
            return
        }
        // A failed video start never takes the stream down; the state explains it instead.
        if (recordVideo) startVideoRecording(candidate)
        if (overheating) applyThermalLimits()
    }

    private fun MultiStream.mainClient() = getStreamClient(destinations.first().first, destinations.first().second)

    /**
     * An extra destination: retries with the same backoff as the main one, and when it gives up
     * or its key is refused only that destination stops. Status shows in [LiveStreamState.extraMessage].
     */
    private inner class ExtraDestination(private val type: MultiType, private val index: Int, private val number: Int) : ConnectChecker {
        @Volatile private var attempt = 0
        private val prefix = "Extra destination $number: "
        private fun report(message: String?) = _state.update { state ->
            when {
                !state.isActive -> state
                message != null -> state.copy(extraMessage = prefix + message)
                state.extraMessage?.startsWith(prefix) == true -> state.copy(extraMessage = null)
                else -> state
            }
        }
        private fun stopHere(message: String) = executor.execute {
            // Only while the main destination is up: MultiStream stops the shared encoders when
            // the destination it disconnects was the last one streaming.
            if (_state.value.status == LiveStreamStatus.LIVE) runCatching { stream?.stopStream(type, index) }
            report(message)
        }
        override fun onConnectionStarted(url: String) = Unit
        override fun onConnectionSuccess() { attempt = 0; report(null) }
        override fun onConnectionFailed(reason: String) {
            val active = stream ?: return
            val delay = reconnectDelayMs(attempt)
            val retrying = attempt++ < MAX_RECONNECT_ATTEMPTS &&
                runCatching { active.getStreamClient(type, index).reTry(delay, reason, null) }.getOrDefault(false)
            if (retrying) report("reconnecting in ${delay / 1000} s") else stopHere("stopped ($reason)")
        }
        override fun onNewBitrate(bitrate: Long) = Unit
        override fun onDisconnect() = Unit
        override fun onAuthError() = stopHere("stream key refused")
        override fun onAuthSuccess() = Unit
    }

    /** Keeps the Pro DJ Link now-playing line on the encoded video current. Executor thread only. */
    private fun showNowPlaying(candidate: MultiStream, portrait: Boolean) {
        val link = (appContext as com.audiopro.djmrec.DjmRecApplication).djLink
        var shown: Pair<String, com.audiopro.djmrec.prolink.NowPlayingOptions>? = null
        bannerFuture = executor.scheduleWithFixedDelay({
            if (stream !== candidate) return@scheduleWithFixedDelay
            val options = link.options.value
            val banner = options.text(link.state.value) to options
            if (banner != shown) runCatching {
                candidate.getGlInterface().setFilter(NowPlayingBanner.render(banner.first, options, portrait))
            }.onSuccess { shown = banner }
        }, 0, 500, TimeUnit.MILLISECONDS)
    }

    /** Starts MP4 segments on the prepared [candidate]. Executor thread only. */
    private fun startVideoRecording(candidate: MultiStream): Boolean {
        val sessionId = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val parts = CopyOnWriteArrayList<VideoPart>()
        videoSessionId = sessionId
        videoParts = parts
        val segments = SegmentedMp4RecordController(VideoRecordingPolicy.SEGMENT_DURATION_US, videoSegmentSink(sessionId, parts))
        return runCatching {
            candidate.setRecordController(segments)
            candidate.startRecord(VIDEO_RECORD_LABEL, RecordController.RecordTracks.ALL, recordListener)
            _state.update {
                it.copy(recordingVideo = true, videoStartedAtMillis = SystemClock.elapsedRealtime(), videoMessage = null,
                    videoJoinMessage = if (it.finishingVideo) it.videoJoinMessage else null)
            }
            scheduleStorageChecks()
            Log.i(TAG, "Saving video: ${recordBitrate / 1000} kbps, ${VideoRecordingPolicy.SEGMENT_MINUTES} min segments")
            true
        }.getOrElse { error ->
            Log.e(TAG, "Could not start video recording", error)
            _state.update { it.copy(recordingVideo = false, videoMessage = "Could not start video recording") }
            false
        }
    }

    private fun videoSegmentSink(sessionId: String, parts: MutableList<VideoPart>) = object : VideoSegmentSink {
        override fun open(index: Int): FileDescriptor? {
            val output = VideoOutputManager.create(appContext, VideoOutputManager.displayName(sessionId, index)) ?: return null
            videoSegments[index] = output
            return output.descriptor.fileDescriptor
        }

        override fun close(index: Int, durationMillis: Long, playable: Boolean, videoStartUs: Long, audioStartUs: Long) {
            val output = videoSegments.remove(index) ?: return
            val bytes = runCatching { output.descriptor.statSize }.getOrDefault(0L)
            val published = playable && VideoOutputManager.finalize(appContext, output, durationMillis)
            if (!playable) VideoOutputManager.abandon(appContext, output)
            if (published) parts += VideoPart(output.uri, bytes, durationMillis, videoStartUs, audioStartUs)
            Log.i(TAG, "Video segment $index ${if (published) "saved (${durationMillis / 1000} s)" else "discarded"}")
        }
    }

    /** Stops video before free space runs out so the lossless audio recording can finish. */
    private fun scheduleStorageChecks() {
        storageFuture?.cancel(false)
        storageFuture = executor.scheduleWithFixedDelay({
            val freeBytes = RecordingOutputManager.freeBytes()
            if (freeBytes == Long.MAX_VALUE) return@scheduleWithFixedDelay
            if (freeBytes < VideoRecordingPolicy.MIN_FREE_BYTES) {
                stopVideoRecording("Storage almost full: video stopped so the audio recording can finish.")
                return@scheduleWithFixedDelay
            }
            val minutes = VideoRecordingPolicy.minutesRemaining(freeBytes, recordBitrate)
            val warning = if (minutes < VideoRecordingPolicy.WARN_MINUTES) "Storage: about $minutes min of video left" else null
            _state.update { if (it.recordingVideo && it.videoMessage != warning) it.copy(videoMessage = warning) else it }
        }, STORAGE_CHECK_SECONDS, STORAGE_CHECK_SECONDS, TimeUnit.SECONDS)
    }

    /** Stops saving video; a phone-only session ends, a livestream keeps running. */
    fun stopVideoRecording() {
        executor.execute { stopVideoRecording(null) }
    }

    private fun stopVideoRecording(message: String?) {
        val active = stream ?: return
        storageFuture?.cancel(false)
        storageFuture = null
        if (active.isRecording) runCatching { active.stopRecord() }.onFailure { Log.e(TAG, "Stopping video failed", it) }
        finishVideo()
        val current = config
        if (current != null && !current.streams) {
            stopInternal(
                if (message == null) LiveStreamState()
                else LiveStreamState(LiveStreamStatus.ERROR, message, current.platform, current.videoMode)
            )
        } else {
            _state.update { it.copy(recordingVideo = false, videoMessage = message) }
        }
    }

    /** Hands the stopped video's segments to [joinExecutor]. Executor thread, after stopRecord closed the last one. */
    private fun finishVideo() {
        val sessionId = videoSessionId ?: return
        videoSessionId = null
        val parts = videoParts.toList()
        if (parts.isEmpty()) return
        pendingJoins.incrementAndGet()
        _state.update { it.copy(finishingVideo = true, videoJoinMessage = VideoPartJoiner.progress(0)) }
        joinExecutor.execute {
            // The service may be idle now, holding no wake lock; a sleeping CPU would stall the join.
            val wakeLock = (appContext.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "djmrec:video-join").apply { acquire(TimeUnit.HOURS.toMillis(1)) }
            val outcome = runCatching {
                VideoPartJoiner.join(appContext, sessionId, parts) { percent ->
                    _state.update { it.copy(videoJoinMessage = VideoPartJoiner.progress(percent)) }
                }
            }.getOrElse { error ->
                Log.e(TAG, "Joining video failed", error)
                VideoPartJoiner.FAILED
            }
            if (wakeLock.isHeld) wakeLock.release()
            Log.i(TAG, "Video $sessionId (${parts.size} segments): $outcome")
            _state.update { it.copy(finishingVideo = pendingJoins.decrementAndGet() > 0, videoJoinMessage = outcome) }
        }
    }

    /** Heat protection: lower frame rate and video bitrate while the phone is overheating. */
    fun setOverheating(hot: Boolean) {
        runCatching {
            executor.execute {
                if (overheating == hot) return@execute
                overheating = hot
                applyThermalLimits()
            }
        }
    }

    private fun applyThermalLimits() {
        val active = stream ?: return
        val current = config ?: return
        val fps = videoFps(current)
        runCatching { active.getGlInterface().forceFpsLimit(if (overheating) minOf(fps, OVERHEAT_FPS) else fps) }
        if (current.streams) {
            val cap = if (overheating) current.videoBitrate * OVERHEAT_BITRATE_PERCENT / 100 else null
            adaptiveVideoBitrate?.setCap(cap)?.let { runCatching { active.setVideoBitrateOnFly(it) } }
        } else {
            // Phone-only uses one encoder for the file: cap it directly.
            val bitrate = if (overheating) recordBitrate * OVERHEAT_BITRATE_PERCENT / 100 else recordBitrate
            runCatching { active.setVideoBitrateOnFly(bitrate) }
        }
        Log.i(TAG, if (overheating) "Overheating: ${OVERHEAT_FPS} fps, reduced bitrate" else "Temperature normal: full quality")
        _state.update { if (it.isActive) it.copy(overheated = overheating) else it }
    }

    /**
     * Freezes camera exposure, white balance and/or focus at their current values, so club
     * lights and strobes do not make the picture pump. Focus locks at the last measured distance.
     */
    fun setCameraLocks(locks: CameraLocks) {
        executor.execute {
            val camera = stream?.videoSource as? Camera2Source ?: return@execute
            val focusDistance = lastFocusDistance
            val lockFocus = locks.focus && focusDistance != null
            val wasFocusLocked = _state.value.cameraLocks.focus
            val applied = runCatching {
                camera.setCustomRequest { builder ->
                    builder.set(CaptureRequest.CONTROL_AE_LOCK, locks.exposure)
                    builder.set(CaptureRequest.CONTROL_AWB_LOCK, locks.whiteBalance)
                    if (locks.focus && focusDistance != null) {
                        builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                        builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, focusDistance)
                    }
                }
            }.getOrDefault(false)
            if (applied && wasFocusLocked && !lockFocus) runCatching { camera.enableAutoFocus() }
            if (applied) _state.update { it.copy(cameraLocks = locks.copy(focus = lockFocus)) }
        }
    }

    fun stop() {
        userStopping = true
        Log.i(TAG, "Stopping livestream")
        executor.execute { stopInternal(LiveStreamState()) }
    }

    fun stopWithError(message: String) {
        userStopping = true
        val current = _state.value
        executor.execute {
            stopInternal(
                LiveStreamState(
                    LiveStreamStatus.ERROR,
                    message,
                    current.platform,
                    current.videoMode
                )
            )
        }
    }

    fun reject(message: String, platform: LivePlatform?, videoMode: LiveVideoMode) {
        replaceState(LiveStreamState(
            LiveStreamStatus.ERROR,
            message,
            platform,
            videoMode
        ))
    }

    /** Replaces the stream state; a video still being joined outlives its stream, so that part carries over. */
    private fun replaceState(next: LiveStreamState) = _state.update {
        next.copy(finishingVideo = it.finishingVideo, videoJoinMessage = it.videoJoinMessage)
    }

    private fun stopInternal(finalState: LiveStreamState?, preservePreview: Boolean = false) {
        validationFuture?.cancel(false)
        validationFuture = null
        progressFuture?.cancel(false)
        progressFuture = null
        storageFuture?.cancel(false)
        storageFuture = null
        bannerFuture?.cancel(false)
        bannerFuture = null
        val active = stream
        stream = null
        // Finalize the open MP4 segment first, so a later teardown failure cannot lose it.
        runCatching { if (active?.isRecording == true) active.stopRecord() }
            .onFailure { Log.e(TAG, "Finalizing video failed", it) }
        finishVideo()
        runCatching {
            if (active?.isOnPreview == true) active.stopPreview(removeCallbacks = true)
            // MultiStream never disconnects on a plain stop: end each destination, then the encoders.
            if (active != null) destinations.forEach { (type, index) -> active.stopStream(type, index) }
            if (active?.isStreaming == true) active.stopStream()
            active?.release()
        }
        // Anything the muxer never handed back (e.g. teardown raced a segment switch) is unplayable.
        videoSegments.keys.toList().forEach { index ->
            videoSegments.remove(index)?.let { VideoOutputManager.abandon(appContext, it) }
        }
        config = null
        lastFocusDistance = null
        if (!preservePreview) previewView = null
        if (finalState != null) {
            replaceState(finalState.copy(
                recordingVideo = false,
                overheated = false,
                cameraLocks = CameraLocks()
            ))
        }
    }

    fun attachPreview(surfaceView: SurfaceView) {
        executor.execute {
            if (previewView === surfaceView) {
                startPreviewIfReady(surfaceView)
                return@execute
            }
            val active = stream
            if (active?.isOnPreview == true) runCatching {
                active.stopPreview(removeCallbacks = true)
            }
            previewView = surfaceView
            startPreviewIfReady(surfaceView)
        }
    }

    fun detachPreview() {
        executor.execute {
            val active = stream
            if (active?.isOnPreview == true) runCatching {
                active.stopPreview(removeCallbacks = true)
            }
            previewView = null
        }
    }

    private fun startPreviewIfReady(surfaceView: SurfaceView) {
        val active = stream ?: return
        val usesCamera = config?.videoMode?.let {
            it == LiveVideoMode.BACK_CAMERA || it == LiveVideoMode.FRONT_CAMERA
        } == true
        if (!usesCamera || active.isOnPreview) return
        runCatching {
            active.startPreview(surfaceView, autoHandle = true)
        }.onFailure { Log.e(TAG, "Camera preview failed", it) }
    }

    fun switchCamera() {
        executor.execute {
            (stream?.videoSource as? Camera2Source)?.let { runCatching { it.switchCamera() } }
            // The other camera starts with automatic exposure, focus and white balance.
            lastFocusDistance = null
            _state.update { it.copy(cameraLocks = CameraLocks()) }
        }
    }

    fun release() {
        userStopping = true
        executor.submit { stopInternal(LiveStreamState()) }.get()
        executor.shutdownNow()
        // A join still running finishes on its thread; if the process dies first, the segments stay.
        joinExecutor.shutdown()
    }

    override fun onConnectionStarted(url: String) = Unit

    override fun onConnectionSuccess() {
        executor.execute { connectionSucceeded() }
    }

    private fun connectionSucceeded() {
        val current = config ?: return
        Log.i(TAG, "Connected to ${current.platform.label}")
        // RootEncoder only refills its retry budget on a user stop, so without this every
        // network blip in a multi-hour set permanently spends one attempt until the stream dies.
        stream?.mainClient()?.setReTries(MAX_RECONNECT_ATTEMPTS)
        reconnectAttempt = 0
        _state.update { state ->
            state.copy(
                status = LiveStreamStatus.CONNECTING,
                message = "RTMP connected; validating encoded media",
                platform = current.platform,
                videoMode = current.videoMode,
                startedAtMillis = state.startedAtMillis.takeIf { it > 0 } ?: SystemClock.elapsedRealtime()
            )
        }
        progressFuture?.cancel(false)
        progressWatchdog.reset(SystemClock.elapsedRealtime())
        progressFuture = executor.scheduleWithFixedDelay({
            val active = stream ?: return@scheduleWithFixedDelay
            val state = _state.value
            if (state.status != LiveStreamStatus.LIVE) return@scheduleWithFixedDelay
            val client = active.mainClient()
            progressWatchdog.failure(SystemClock.elapsedRealtime(), state.audioPcmBytes,
                client.getSentAudioFrames(), client.getSentVideoFrames())?.let { failure ->
                stopInternal(state.copy(status = LiveStreamStatus.ERROR, message = failure))
            }
        }, 1, 1, TimeUnit.SECONDS)
        validationFuture?.cancel(false)
        validationFuture = executor.schedule({
            val state = _state.value
            if (state.status == LiveStreamStatus.CONNECTING) {
                stopInternal(
                    state.copy(
                        status = LiveStreamStatus.ERROR,
                        message = mediaValidationFailure(state)
                    )
                )
            }
        }, 15, TimeUnit.SECONDS)
    }

    override fun onConnectionFailed(reason: String) {
        val active = stream ?: return
        val current = config ?: return
        val delay = reconnectDelayMs(reconnectAttempt++)
        val retrying = runCatching {
            active.mainClient().reTry(delay, reason, null)
        }.getOrDefault(false)
        if (retrying) {
            _state.update { it.copy(
                status = LiveStreamStatus.RECONNECTING,
                message = "Connection interrupted. Reconnecting in ${delay / 1000} s..."
            ) }
        } else {
            val safeReason = reason.replace(current.streamKey, "***").take(160)
            Log.e(TAG, "Livestream connection failed: $safeReason")
            executor.execute {
                stopInternal(
                    LiveStreamState(
                        LiveStreamStatus.ERROR,
                        "Stream connection failed: $safeReason",
                        current.platform,
                        current.videoMode
                    )
                )
            }
        }
    }

    override fun onNewBitrate(bitrate: Long) {
        val active = stream ?: return
        val client = active.mainClient()
        if (_state.value.status == LiveStreamStatus.LIVE) {
            adaptiveVideoBitrate?.onSample(client.hasCongestion())?.let { video ->
                Log.i(TAG, "Adaptive video bitrate: ${video / 1000} kbps")
                runCatching { active.setVideoBitrateOnFly(video) }
            }
        }
        _state.update { current ->
            if (!current.isActive) {
                current
            } else {
                val audioSent = client.getSentAudioFrames()
                val videoSent = client.getSentVideoFrames()
                val mediaReady = audioSent > 0 && videoSent > 0
                if (mediaReady) {
                    validationFuture?.cancel(false)
                    validationFuture = null
                }
                current.copy(
                    status = if (mediaReady) LiveStreamStatus.LIVE else current.status,
                    bitrateBitsPerSecond = bitrate,
                    droppedAudioFrames = client.getDroppedAudioFrames(),
                    droppedVideoFrames = client.getDroppedVideoFrames(),
                    audioFramesSent = audioSent,
                    videoFramesSent = videoSent,
                    cameraFramesCaptured = cameraFramesCaptured.get(),
                    message = when {
                        mediaReady -> "Encoded audio and video are streaming"
                        current.audioPcmBytes == 0L -> "RTMP connected; waiting for mixer PCM"
                        audioSent == 0L -> "Mixer PCM received; waiting for AAC packets"
                        current.videoMode != LiveVideoMode.ARTWORK && !current.cameraOpened ->
                            "AAC ready; waiting for camera"
                        else -> "AAC ready; waiting for H.264 packets"
                    }
                )
            }
        }
    }

    override fun onDisconnect() {
        if (userStopping) {
            replaceState(LiveStreamState())
        } else {
            executor.execute {
                val state = _state.value
                if (state.isActive && !userStopping) {
                    stopInternal(state.copy(status = LiveStreamStatus.ERROR, message = "Livestream disconnected"))
                }
            }
        }
    }

    override fun onAuthError() {
        val current = config ?: return
        Log.e(TAG, "${current.platform.label} rejected stream credentials")
        executor.execute {
            stopInternal(
                LiveStreamState(
                    LiveStreamStatus.ERROR,
                    "Stream key rejected by ${current.platform.label}",
                    current.platform,
                    current.videoMode
                )
            )
        }
    }

    override fun onAuthSuccess() = Unit

    private fun createVideoSource(
        config: LiveStreamConfig,
        onFailure: (String) -> Unit
    ): VideoSource = when (config.videoMode) {
        LiveVideoMode.ARTWORK -> ArtworkVideoSource(
            appContext,
            config.artworkUri.orEmpty(),
            onFailure
        )
        LiveVideoMode.BACK_CAMERA -> createCameraSource(front = false, onFailure)
        LiveVideoMode.FRONT_CAMERA -> createCameraSource(front = true, onFailure)
    }

    private fun createCameraSource(front: Boolean, onFailure: (String) -> Unit): Camera2Source =
        Camera2Source(appContext).apply {
            if (front) switchCamera()
            setCameraCallback(object : CameraCallbacks {
                override fun onCameraChanged(facing: CameraHelper.Facing) = Unit

                override fun onCameraError(error: String) {
                    onFailure("Camera failed: $error")
                }

                override fun onCameraOpened() {
                    _state.update { it.copy(cameraOpened = true) }
                }

                override fun onCameraDisconnected() {
                    onFailure("Camera disconnected")
                }
            })
            enableFrameCaptureCallback(object : FrameCapturedCallback {
                override fun onFrameCaptured(frameNumber: Long, timestamp: Long) {
                    cameraFramesCaptured.incrementAndGet()
                }
            })
            setCustomOnCaptureCompletedCallback { _, _, result ->
                result.get(CaptureResult.LENS_FOCUS_DISTANCE)?.let { lastFocusDistance = it }
            }
        }

    private fun videoFps(config: LiveStreamConfig): Int = if (config.videoMode == LiveVideoMode.ARTWORK) 15 else 30

    /**
     * Streaming + saving video uses a second encoder for the file at [recordBitrate], so the
     * adaptive stream bitrate never lowers the saved quality. Phone-only uses one encoder.
     */
    private fun prepareVideo(candidate: MultiStream, config: LiveStreamConfig, recordVideo: Boolean): Boolean {
        return liveVideoProfiles(config.videoMode, !config.landscapeFrame, config.quality).any { profile ->
            val separateRecordEncoder = recordVideo && config.streams
            val prepared = runCatching {
                candidate.prepareVideo(
                    width = profile.sourceWidth,
                    height = profile.sourceHeight,
                    bitrate = if (config.streams) config.videoBitrate else recordBitrate,
                    fps = videoFps(config),
                    iFrameInterval = 2,
                    rotation = profile.rotation,
                    recordWidth = if (separateRecordEncoder) profile.sourceWidth else 0,
                    recordHeight = if (separateRecordEncoder) profile.sourceHeight else 0,
                    recordBitrate = recordBitrate
                )
            }.getOrDefault(false)
            if (prepared && config.portrait && config.landscapeFrame) {
                // Upright phone, 16:9 frame: the camera keeps its portrait transform and RootEncoder pillarboxes
                // it; artwork is composed 16:9, so it needs the landscape transform instead of the phone's.
                if (config.portraitPicture) candidate.getGlInterface().setIsPortrait(true)
                else candidate.setOrientation(LANDSCAPE_TRANSFORM)
            }
            if (prepared) {
                Log.i(
                    TAG,
                    "H.264 output ${profile.encodedWidth}x${profile.encodedHeight} at ${videoFps(config)}fps / " +
                        "${(if (config.streams) config.videoBitrate else recordBitrate) / 1000} kbps" +
                        if (separateRecordEncoder) " + file ${recordBitrate / 1000} kbps" else ""
                )
            }
            prepared
        }
    }
}

/** Backoff between reconnects: 2, 4, 8, 16 s, then every 30 s, so a few minutes' outage is ridden out. */
private fun String.typeOf(): MultiType = if (startsWith("srt://")) MultiType.SRT else MultiType.RTMP

internal fun reconnectDelayMs(attempt: Int): Long = minOf(2_000L shl attempt.coerceIn(0, 4), 30_000L)

internal data class LiveVideoProfile(
    val sourceWidth: Int,
    val sourceHeight: Int,
    val rotation: Int
) {
    val encodedWidth: Int
        get() = if (rotation == 90 || rotation == 270) sourceHeight else sourceWidth
    val encodedHeight: Int
        get() = if (rotation == 90 || rotation == 270) sourceWidth else sourceHeight
}

internal fun liveVideoProfiles(
    videoMode: LiveVideoMode,
    portrait: Boolean,
    quality: LiveStreamQuality = LiveStreamQuality.P720
): List<LiveVideoProfile> {
    val rotation = if (portrait) 90 else 0
    // The requested quality leads; classic sizes remain as encoder-capability fallbacks.
    val sizes = buildList {
        add(quality.width to quality.height)
        add(1280 to 720)
        if (videoMode != LiveVideoMode.ARTWORK) add(640 to 480)
    }.distinct()
    return sizes.map { (width, height) -> LiveVideoProfile(width, height, rotation) }
}

internal fun mediaValidationFailure(state: LiveStreamState): String = when {
    state.audioPcmBytes == 0L -> "No mixer PCM reached livestream encoder"
    state.audioFramesSent == 0L -> "AAC encoder produced no stream packets"
    state.usesCamera && !state.cameraOpened -> "Camera did not open"
    state.videoFramesSent == 0L -> "H.264 encoder produced no stream packets"
    else -> "Livestream media validation timed out"
}

private fun CodecTypeError.label(): String = when (this) {
    CodecTypeError.AUDIO_CODEC -> "AAC"
    CodecTypeError.VIDEO_CODEC -> "H.264"
}
