package com.audiopro.djmrec.streaming

import android.content.Context
import android.graphics.Bitmap
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.media.MediaCodec
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceView
import com.pedro.common.ConnectChecker
import com.pedro.common.socket.base.SocketType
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
import com.pedro.library.util.streamclient.RtmpStreamClient
import com.pedro.library.util.streamclient.SrtStreamClient
import com.pedro.library.util.streamclient.StreamBaseClient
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
import java.util.concurrent.CompletableFuture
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
        /** How RTMP and SRT servers say no, as the library passes it on. */
        val REFUSALS = listOf("NetStream", "NetConnection", "SRT_REJ", "unknown handshake type")
        /** A server that has not answered by then counts as a failed try. */
        const val CONNECT_TIMEOUT_MS = 10_000L
        /** Android reports a freed camera in a burst of calls; one try after it is enough. */
        const val CAMERA_RETRY_MS = 2_000L
        const val CAMERA_ANSWER_MS = 5_000L
        /** RootEncoder wants a path; SegmentedMp4RecordController takes files from its sink. */
        const val VIDEO_RECORD_LABEL = "djmrec-video-segments"
        const val STORAGE_CHECK_SECONDS = 10L
        /** Heat protection: frame rate and share of the chosen bitrate while overheating. */
        const val OVERHEAT_FPS = 15
        const val OVERHEAT_BITRATE_PERCENT = 60

        /**
         * About 13 s of sound and picture. A slow uplink takes data in blocks of 1 MB, a pause of 8 s at 1 Mbit/s;
         * a queue that fills up in that time loses sound.
         */
        const val SEND_QUEUE_FRAMES = 1_000

        /** The picture gets smaller once about a second is waiting. */
        const val CONGESTED_PERCENT = 8f
    }

    private val appContext = context.applicationContext
    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "DjmRtmpController")
    }
    private val _state = MutableStateFlow(LiveStreamState())
    val state: StateFlow<LiveStreamState> = _state.asStateFlow()

    @Volatile // the encoders ask on their own threads whether their stream is still on
    private var stream: MultiStream? = null
    /** Every destination of [stream]: the main one first, at index 0 of its type. */
    private var destinations: List<Pair<MultiType, Int>> = emptyList()
    private var extras: List<ExtraDestination> = emptyList()
    private var config: LiveStreamConfig? = null
    private var reconnects = ReconnectPolicy()
    private var connectFuture: ScheduledFuture<*>? = null
    private var previewView: SurfaceView? = null
    /** Only with both cameras: the small picture. */
    private var second: SecondCamera? = null
    /** On while a camera stream runs, to [keepUpright]. */
    private var poseSensor: PhonePoseSensor? = null
    @Volatile
    private var validationFuture: ScheduledFuture<*>? = null
    private var progressFuture: ScheduledFuture<*>? = null
    private val progressWatchdog = MediaProgressWatchdog()
    private val cameraFramesCaptured = AtomicLong(0)
    // Replaced per stream on the executor; only read by onNewBitrate on the main thread.
    @Volatile
    private var adaptiveVideoBitrate: AdaptiveVideoBitrate? = null
    private var storageFuture: ScheduledFuture<*>? = null
    /** Open MP4 segments by index; written from RootEncoder's muxer coroutine. */
    private val videoSegments = ConcurrentHashMap<Int, PendingVideoOutput>()
    /** Session and published segments of the video being saved; [finishVideo] hands them to [joinExecutor]. */
    private var videoSessionId: String? = null
    private var videoParts: List<VideoPart> = emptyList()
    private var videoRecorder: SegmentedMp4RecordController? = null
    /** Joins stopped videos on its own low-priority thread, so a long join never holds up the stream or audio. */
    private val joinExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); runnable.run() }, "DjmVideoJoin")
    }
    private val pendingJoins = AtomicInteger()
    private var recordBitrate = 0
    /** Says that the phone could not do the chosen size; shown as long as there is nothing more urgent. */
    private var smallerNotice: String? = null
    @Volatile
    private var overheating = false
    /** Latest lens focus distance from the camera, used to freeze focus where it is. */
    @Volatile
    private var lastFocusDistance: Float? = null
    /** What viewers see while the camera is lost. */
    private var heldPicture: HeldPicture? = null
    private var framesAtReturn = 0L
    private var cameraRetry: ScheduledFuture<*>? = null
    /** Whether Android gave [restartCamera] the camera. */
    @Volatile
    private var cameraAnswer = CompletableFuture<Boolean>()
    private val cameras = appContext.getSystemService(CameraManager::class.java)
    private val cameraFree = object : CameraManager.AvailabilityCallback() {
        override fun onCameraAvailable(cameraId: String) {
            if (cameraId == currentCameraId()) retryCameraSoon()
        }

        override fun onCameraUnavailable(cameraId: String) {
            if (cameraId == currentCameraId()) cameraRetry?.cancel(false)
        }

        private fun currentCameraId() = (stream?.videoSource as? Camera2Source)?.getCurrentCameraId()
    }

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
            "Getting ready",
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
        reconnects = ReconnectPolicy()
        cameraFramesCaptured.set(0)
        adaptiveVideoBitrate = AdaptiveVideoBitrate(config.videoBitrate)
        recordBitrate = VideoRecordingPolicy.recordBitrate(config.quality.height)
        lastFocusDistance = null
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
                // A stream that was ended meanwhile has nothing left to fail.
                if (this.config === config) stopInternal(LiveStreamState(LiveStreamStatus.ERROR, reason, config.platform, config.videoMode))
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
        // MultiStream refuses to exist without a destination, also for phone-only video that never connects.
        val rtmpCheckers = if (urls.isEmpty()) arrayOf<ConnectChecker>(this) else checkersOf(MultiType.RTMP)
        val candidate = MultiStream(appContext, rtmpCheckers, emptyArray(), checkersOf(MultiType.SRT),
            emptyArray(), videoSource, audioSource)
        destinations = targets
        extras = checkers.filterIsInstance<ExtraDestination>()
        candidate.setEncoderErrorCallback(object : CodecErrorCallback {
            override fun onCodecError(type: CodecTypeError, e: MediaCodec.CodecException) {
                sourceFailure("${type.label()} encoder failed: ${e.diagnosticInfo}")
            }

            override fun onEncodeError(type: CodecTypeError, e: IllegalStateException): Boolean {
                // Closing an encoder can interrupt its last frame; recovering then would start it again for good.
                if (stream !== candidate) return false
                Log.e(TAG, "${type.label()} encoder crashed; attempting recovery", e)
                return true
            }
        })
        // keepUpright() does this: the library's own version turns the picture but not its shape, which stretches it.
        candidate.getGlInterface().autoHandleOrientation = false
        stream = candidate
        if (config.videoMode == LiveVideoMode.BOTH_CAMERAS) {
            second = SecondCamera(appContext, executor).also { candidate.getGlInterface().addFilter(it.picture) }
        }
        if (videoSource is Camera2Source) poseSensor = PhonePoseSensor(appContext) { pose ->
            // A held picture is upright already.
            runCatching { executor.execute { if (!_state.value.cameraLost) keepUpright(pose) } }
        }.also { it.enable() }
        smallerNotice = null
        val preparation = runCatching {
            destinations.zip(urls).forEach { (destination, url) ->
                candidate.getStreamClient(destination.first, destination.second).apply {
                    setLogs(false)
                    setReTries(Int.MAX_VALUE) // ReconnectPolicy decides when to stop trying
                    resizeCache(SEND_QUEUE_FRAMES)
                    // The default sockets never tell a secure server which name they want, and YouTube refuses those.
                    if (url.startsWith("rtmps://") && this is RtmpStreamClient) {
                        setSocketType(SocketType.JAVA)
                        addCertificates(SecureStreamTrust)
                    }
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
            val size = checkNotNull(prepareVideo(candidate, config, recordVideo)) {
                if (config.videoMode == LiveVideoMode.ARTWORK) ARTWORK_UNUSABLE else CAMERA_NOT_STARTED
            }
            if (size.sourceHeight < config.quality.height) smallerNotice = smallerVideo(config.quality.height, size.sourceHeight)
        }
        if (preparation.isFailure) {
            stopInternal(LiveStreamState(LiveStreamStatus.ERROR,
                preparation.exceptionOrNull()?.message ?: "Livestream preparation failed",
                config.platform, config.videoMode))
            return
        }
        if (videoSource is Camera2Source) openSecond(videoSource)
        if (endpoint == null) {
            // Phone-only: the MP4 recording is the whole session.
            if (!startVideoRecording(candidate)) {
                stopInternal(LiveStreamState(LiveStreamStatus.ERROR,
                    "Could not start video recording. Check storage and camera access.",
                    config.platform, config.videoMode))
                return
            }
            second?.film()
            _state.update {
                it.copy(
                    status = LiveStreamStatus.LIVE,
                    message = "Recording video to Movies/DJMRec",
                    startedAtMillis = SystemClock.elapsedRealtime(),
                    videoMessage = smallerNotice
                )
            }
            previewView?.let(::startPreviewIfReady)
            if (overheating) applyThermalLimits()
            return
        }
        replaceState(LiveStreamState(
            LiveStreamStatus.CONNECTING,
            "Connecting to ${config.platform.label}",
            config.platform,
            config.videoMode,
            videoMessage = if (config.recordVideo && !recordVideo) "Not enough free storage to save video" else smallerNotice
        ))
        runCatching {
            urls.forEachIndexed { index, url -> candidate.startStream(destinations[index].first, destinations[index].second, url) }
            second?.film()
            expectConnection()
            extras.forEach { it.expectConnection() }
            previewView?.let(::startPreviewIfReady)
        }.onFailure { error ->
            Log.e(TAG, "Could not start RTMP stream", error)
            stopInternal(
                LiveStreamState(
                    LiveStreamStatus.ERROR,
                    STREAM_NOT_STARTED,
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
     * An extra destination: retries by the same rules as the main one, and when it gives up
     * or its key is refused only that destination stops. Status shows in [LiveStreamState.extraMessages].
     * Everything runs on the executor thread, where an ended stream's destinations are no longer in [extras].
     */
    private inner class ExtraDestination(private val type: MultiType, private val index: Int, private val number: Int) : ConnectChecker {
        private val reconnects = ReconnectPolicy()
        private val watchdog = MediaProgressWatchdog()
        private var connectFuture: ScheduledFuture<*>? = null
        private var connected = false
        private var message: String? = null
        private fun report(problem: String?) {
            message = problem?.let { "Extra destination $number: $it" }
            _state.update { if (it.isActive) it.copy(extraMessages = extras.mapNotNull { extra -> extra.message }) else it }
        }
        private fun stopHere(message: String) {
            connectFuture?.cancel(false)
            // Only while the main destination is up: MultiStream stops the shared encoders when
            // the destination it disconnects was the last one streaming.
            if (_state.value.status == LiveStreamStatus.LIVE) runCatching { stream?.stopStream(type, index) }
            report(message)
        }
        /** Every second: a network that went quiet reports nothing by itself. */
        fun check(active: MultiStream, pcmBytes: Long) {
            if (!connected) return
            if (watchdog.failure(active.getStreamClient(type, index), pcmBytes) == MediaProgressWatchdog.NOTHING_SENT) {
                failed(MediaProgressWatchdog.NOTHING_SENT)
            }
        }
        fun expectConnection(afterMs: Long = 0) {
            connectFuture?.cancel(false)
            connectFuture = executor.schedule({ failed("no answer") }, afterMs + CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }
        private fun failed(reason: String) {
            connected = false
            val active = stream
            if (active == null || this !in extras) return
            Log.w(TAG, "Extra destination $number has no connection")
            val delay = reconnects.failed(SystemClock.elapsedRealtime())
            if (delay != null && active.getStreamClient(type, index).startOver(delay, reason)) {
                expectConnection(delay)
                report("reconnecting in ${delay / 1000} s")
            } else stopHere(reconnects.outcome(reason, "stream key refused"))
        }
        override fun onConnectionStarted(url: String) = Unit
        override fun onConnectionSuccess() = executor.execute {
            connectFuture?.cancel(false)
            val now = SystemClock.elapsedRealtime()
            reconnects.connected(now)
            watchdog.reset(now)
            connected = true
            report(null)
        }
        override fun onConnectionFailed(reason: String) = executor.execute { failed(reason) }
        override fun onNewBitrate(bitrate: Long) = Unit
        override fun onDisconnect() = Unit
        override fun onAuthError() = executor.execute { if (this in extras) stopHere("stream key refused") }
        override fun onAuthSuccess() = Unit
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
            videoRecorder = segments
            candidate.startRecord(VIDEO_RECORD_LABEL, RecordController.RecordTracks.ALL, recordListener)
            _state.update {
                it.copy(recordingVideo = true, videoStartedAtMillis = SystemClock.elapsedRealtime(),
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
            val warning = if (minutes < VideoRecordingPolicy.WARN_MINUTES) "Storage: about $minutes min of video left" else smallerNotice
            _state.update { if (it.recordingVideo && it.videoMessage != warning) it.copy(videoMessage = warning) else it }
        }, STORAGE_CHECK_SECONDS, STORAGE_CHECK_SECONDS, TimeUnit.SECONDS)
    }

    /** Stops saving video; a phone-only session ends, a livestream keeps running. */
    fun stopVideoRecording() {
        executor.execute { stopVideoRecording(null) }
    }

    private fun stopVideoRecording(message: String?) {
        if (stream == null) return
        storageFuture?.cancel(false)
        storageFuture = null
        finishVideo()
        val current = config
        if (current != null && !current.streams) {
            stopInternal(
                if (message == null) LiveStreamState()
                else LiveStreamState(LiveStreamStatus.ERROR, message, current.platform, current.videoMode)
            )
        } else {
            _state.update { it.copy(recordingVideo = false, videoMessage = message ?: smallerNotice) }
        }
    }

    /**
     * Closes the MP4 being saved and hands its segments to [joinExecutor]. Executor thread. Not through
     * MultiStream.stopRecord: without a stream that also frees GL, see [closeRenderer].
     */
    private fun finishVideo() {
        runCatching { videoRecorder?.stopRecord() }.onFailure { Log.e(TAG, "Finalizing video failed", it) }
        videoRecorder = null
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
        // Not back by itself, see reopenCamera(): a phone just below the limit would go to and fro.
        if (overheating) second?.close()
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
        Log.i(TAG, "Stopping livestream")
        // Closing the camera and the video file can take seconds; show at once that the tap counted.
        _state.update {
            if (it.isActive) it.copy(status = LiveStreamStatus.ENDING, message = "Stopping. This takes a moment.") else it
        }
        executor.execute { stopInternal(LiveStreamState()) }
    }

    fun stopWithError(message: String) {
        val current = _state.value
        // With nothing on air there is no stream to report on, and the reason an earlier one ended stays readable.
        val end = if (current.isActive) LiveStreamState(LiveStreamStatus.ERROR, message, current.platform, current.videoMode) else null
        executor.execute { stopInternal(end) }
    }

    fun reject(message: String, platform: LivePlatform?, videoMode: LiveVideoMode) {
        replaceState(LiveStreamState(
            LiveStreamStatus.ERROR,
            message,
            platform,
            videoMode
        ))
    }

    /** A new recording starts clean: the notification would keep showing the error of an old stream. */
    fun clearError() = _state.update {
        if (it.status == LiveStreamStatus.ERROR) it.copy(status = LiveStreamStatus.IDLE, message = LiveStreamState().message) else it
    }

    /** Replaces the stream state; a video still being joined outlives its stream, so that part carries over. */
    private fun replaceState(next: LiveStreamState) = _state.update {
        next.copy(finishingVideo = it.finishingVideo, videoJoinMessage = it.videoJoinMessage)
    }

    private fun stopInternal(finalState: LiveStreamState?, preservePreview: Boolean = false) {
        connectFuture?.cancel(false)
        connectFuture = null
        validationFuture?.cancel(false)
        validationFuture = null
        progressFuture?.cancel(false)
        progressFuture = null
        storageFuture?.cancel(false)
        storageFuture = null
        poseSensor?.disable()
        poseSensor = null
        cameraBack()
        heldPicture?.stop()
        heldPicture = null
        val active = stream
        stream = null
        extras = emptyList()
        finishVideo() // first, so a later teardown failure cannot lose it
        second?.close()
        active?.let(::closeRenderer)
        runCatching {
            if (active?.isOnPreview == true) active.stopPreview()
            // MultiStream never disconnects on a plain stop: end each destination, then the encoders.
            if (active != null) destinations.forEach { (type, index) -> active.stopStream(type, index) }
            if (active?.isStreaming == true) active.stopStream()
            active?.release()
        }
        second?.release()
        second = null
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

    /**
     * RootEncoder 2.7.2 frees its GL contexts on this thread while its render thread may still be drawing
     * with them or freeing the same ones, which crashed the whole app, recording included. So: no new
     * frames, let the last one finish, then close GL here; the library's own stop finds nothing left to free.
     */
    private fun closeRenderer(active: MultiStream) {
        runCatching {
            active.videoSource.stop()
            // shortcut: a fixed wait, the library offers nothing to wait on; drop this with a RootEncoder that frees GL on its render thread.
            Thread.sleep(LAST_FRAME_MS)
            active.getGlInterface().stop()
        }
    }

    fun attachPreview(surfaceView: SurfaceView) {
        executor.execute {
            val active = stream
            if (previewView !== surfaceView && active?.isOnPreview == true) runCatching { active.stopPreview() }
            previewView = surfaceView
            startPreviewIfReady(surfaceView)
            reopenCamera() // the DJ is back and looking at the picture
        }
    }

    fun detachPreview() {
        executor.execute {
            val active = stream
            if (active?.isOnPreview == true) runCatching { active.stopPreview() }
            else active?.getGlInterface()?.deAttachPreview() // attached while the camera was lost
            previewView = null
        }
    }

    private fun startPreviewIfReady(surfaceView: SurfaceView) {
        val active = stream ?: return
        if (active.videoSource !is Camera2Source || !surfaceView.holder.surface.isValid) return
        runCatching {
            if (active.isOnPreview) active.getGlInterface().setPreviewResolution(surfaceView.width, surfaceView.height)
            // startPreview would start the lost camera, in the way of the held picture.
            else if (_state.value.cameraLost) active.getGlInterface().apply {
                attachPreview(surfaceView.holder.surface)
                setPreviewResolution(surfaceView.width, surfaceView.height)
            }
            // Not autoHandle: that stops following the view once it was hidden, and works from the main thread.
            else active.startPreview(surfaceView)
        }.onFailure { Log.e(TAG, "Camera preview failed", it) }
    }

    /**
     * The frame keeps the shape it went live in, but the picture in it stays upright however the phone is held,
     * with black bars where the shapes differ. Viewers and the file get the front camera as others see it, so
     * text reads normally; only the preview is a mirror.
     */
    private fun keepUpright(pose: PhonePose) {
        val active = stream ?: return
        val camera = active.videoSource as? Camera2Source ?: return
        val front = camera.getCameraFacing() == CameraHelper.Facing.FRONT
        second?.picture?.let {
            it.pose = pose
            it.mainIsFront = front
        }
        active.getGlInterface().apply {
            setCameraOrientation(pose.phoneTurn)
            setStreamIsPortrait(pose.portrait)
            setPreviewIsPortrait(pose.screenPortrait)
            setPreviewRotation(pose.previewRotation)
            setIsStreamHorizontalFlip(front)
        }
    }

    fun switchCamera() {
        executor.execute {
            val camera = stream?.videoSource as? Camera2Source ?: return@execute
            camera.stop()
            camera.switchCamera() // only picks the other one: it is not running
            restartCamera(camera)
        }
    }

    /**
     * Another app took the camera, or it failed. The sound goes on with the last picture, because a stream
     * without pictures ends. Android says when a camera is free again.
     */
    private fun cameraLost() {
        val active = stream ?: return
        runCatching { active.videoSource.stop() }
        second?.close()
        if (!_state.value.cameraLost) {
            Log.w(TAG, "Camera lost: holding the last picture")
            _state.update { it.copy(cameraLost = true) }
            cameras.registerAvailabilityCallback(executor, cameraFree)
            // Lost again before its first new picture: the held one is still the last.
            if (cameraFramesCaptured.get() > framesAtReturn) heldPicture = null
        }
        heldPicture?.let { return hold(it) }
        active.getGlInterface().apply {
            takePhoto { photo ->
                executor.execute {
                    if (stream === active && _state.value.cameraLost && heldPicture == null)
                        hold(HeldPicture(surfaceTexture, asSeen(photo), active.videoSource.fps, executor))
                }
            }
            onFrameAvailable(null) // draws the last picture once more, for the photo
        }
    }

    /** The library stretches its photo over the frame; viewers see the phone's own shape with bars. */
    private fun asSeen(photo: Bitmap): Bitmap {
        val sameShape = poseSensor?.pose?.portrait == photo.height > photo.width
        return if (sameShape) photo else centredOnBlack(photo, photo.height, photo.width, photo.width, photo.height)
    }

    /** Not through the library's changeVideoSource: that paints the stream black first. */
    private fun hold(held: HeldPicture) {
        val active = stream ?: return
        active.getGlInterface().apply {
            setCameraOrientation(0)
            setIsPortrait(held.portrait)
            setPreviewRotation(0)
            setIsStreamHorizontalFlip(false)
        }
        held.start()
        heldPicture = held
    }

    private fun retryCameraSoon() {
        cameraRetry?.cancel(false)
        cameraRetry = executor.schedule({ reopenCamera() }, CAMERA_RETRY_MS, TimeUnit.MILLISECONDS)
    }

    /**
     * Only for a free camera or when the DJ asks: Android would also let us take it from an app that is just opening.
     * A small picture that went away comes back here too, as that takes a restart of both.
     */
    private fun reopenCamera() {
        val camera = stream?.videoSource as? Camera2Source ?: return
        if (_state.value.cameraLost || (second?.ended == true && !overheating)) restartCamera(camera)
    }

    /** Waits for the answer, as a stop halfway leaves the camera open. After a lost camera the library forgets to. */
    private fun restartCamera(camera: Camera2Source) {
        val active = stream ?: return
        camera.stop()
        val answer = CompletableFuture<Boolean>().also { cameraAnswer = it }
        val opened = runCatching {
            openSecond(camera)
            if (_state.value.cameraLost) {
                heldPicture?.stop()
                poseSensor?.let { keepUpright(it.pose) }
            }
            camera.start(active.getGlInterface().surfaceTexture)
            answer.get(CAMERA_ANSWER_MS, TimeUnit.MILLISECONDS)
        }.onFailure { Log.w(TAG, "Camera ${camera.getCameraFacing()} not opened", it) }.getOrDefault(false)
        if (opened) {
            cameraBack()
            second?.film()
        } else cameraLost()
    }

    /** With [camera] still closed, see [SecondCamera]. A hot phone keeps to one. */
    private fun openSecond(camera: Camera2Source) {
        if (!overheating) second?.open(
            if (camera.getCameraFacing() == CameraHelper.Facing.FRONT) CameraHelper.Facing.BACK else CameraHelper.Facing.FRONT
        )
    }

    private fun cameraBack() {
        cameraRetry?.cancel(false)
        cameras.unregisterAvailabilityCallback(cameraFree)
        framesAtReturn = cameraFramesCaptured.get()
        // It starts with automatic exposure, focus and white balance.
        lastFocusDistance = null
        _state.update { it.copy(cameraLost = false, cameraLocks = CameraLocks()) }
        poseSensor?.let { keepUpright(it.pose) }
    }

    fun release() {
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
        connectFuture?.cancel(false)
        reconnects.connected(SystemClock.elapsedRealtime())
        _state.update { state ->
            state.copy(
                status = LiveStreamStatus.CONNECTING,
                message = "Connected. Starting sound and picture.",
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
            extras.forEach { it.check(active, state.audioPcmBytes) }
            if (state.status != LiveStreamStatus.LIVE) return@scheduleWithFixedDelay
            progressWatchdog.failure(active.mainClient(), state.audioPcmBytes)?.let { failure ->
                if (failure == MediaProgressWatchdog.NOTHING_SENT) connectionFailed(failure)
                else stopInternal(state.copy(status = LiveStreamStatus.ERROR, message = failure))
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

    private fun MediaProgressWatchdog.failure(client: StreamBaseClient, pcmBytes: Long) = failure(
        SystemClock.elapsedRealtime(), pcmBytes, client.getSentAudioFrames(), client.getSentVideoFrames(),
        (client as? SrtStreamClient)?.getRtt()?.toLong() ?: 0
    )

    /** The library's connect has no timeout: without this, a wrong address looks like "connecting" for minutes. */
    private fun expectConnection(afterMs: Long = 0) {
        connectFuture?.cancel(false)
        connectFuture = executor.schedule({ connectionFailed("no answer") }, afterMs + CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    }

    override fun onConnectionFailed(reason: String) {
        executor.execute { connectionFailed(reason) }
    }

    private fun connectionFailed(reason: String) {
        val active = stream ?: return
        val current = config ?: return
        connectFuture?.cancel(false)
        val cause = current.streamKey.trim().let { if (it.isEmpty()) reason else reason.replace(it, "***") }.take(160)
        Log.w(TAG, "Connection lost: $cause")
        com.audiopro.djmrec.diagnostics.RemoteDiagnostics.event("Streaming", "Connection lost: $cause")
        val delay = reconnects.failed(SystemClock.elapsedRealtime())
        if (delay != null && active.mainClient().startOver(delay, reason)) {
            expectConnection(delay)
            _state.update { it.copy(
                status = LiveStreamStatus.RECONNECTING,
                message = (if (reconnects.held) "Connection interrupted. Reconnecting" else "No connection yet. Trying again") +
                    " in ${delay / 1000} s..."
            ) }
            return
        }
        stopInternal(LiveStreamState(
            LiveStreamStatus.ERROR,
            reconnects.outcome(reason, refused(current.platform)),
            current.platform,
            current.videoMode
        ))
    }

    /**
     * Connects again after [delay] ms; false when the library refuses. It first closes the old connection, which over
     * RTMP waits for the send buffer to empty: on a dead network, for ever. A second retry breaks that wait. Only one
     * of the two may connect, or the other stays open on the server until long after the stream; so the first never does.
     */
    private fun StreamBaseClient.startOver(delay: Long, reason: String): Boolean = runCatching {
        if (this is RtmpStreamClient && reason == MediaProgressWatchdog.NOTHING_SENT) reTry(Long.MAX_VALUE, reason, null)
        reTry(delay, reason, null)
    }.getOrDefault(false)

    /** Why a destination was given up, in words the DJ can act on. */
    private fun ReconnectPolicy.outcome(reason: String, refused: String) = when {
        held -> "The connection was lost and did not come back. Check your internet connection, then go live again."
        answered || REFUSALS.any { it in reason } -> refused
        else -> "Could not reach the server. Check the server address and your internet connection."
    }

    private fun refused(platform: LivePlatform) = "${platform.label} refused the stream. Check your stream key."

    override fun onNewBitrate(bitrate: Long) {
        val active = stream ?: return
        val client = active.mainClient()
        if (_state.value.status == LiveStreamStatus.LIVE) {
            adaptiveVideoBitrate?.onSample(client.hasCongestion(CONGESTED_PERCENT))?.let { video ->
                Log.i(TAG, "Adaptive video bitrate: ${video / 1000} kbps")
                runCatching { active.setVideoBitrateOnFly(video) }
            }
        }
        _state.update { current ->
            // The library may report once more after its connection was given up or ended.
            if (!current.isActive || current.status == LiveStreamStatus.RECONNECTING || current.status == LiveStreamStatus.ENDING) {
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
                        mediaReady -> "Sound and picture are streaming"
                        current.audioPcmBytes == 0L -> "Connected. Waiting for sound from the mixer."
                        current.videoMode != LiveVideoMode.ARTWORK && !current.cameraOpened ->
                            "Connected. Waiting for the camera."
                        else -> "Connected. Starting sound and picture."
                    }
                )
            }
        }
    }

    /** Only ever answers our own stop, which has already set the final state. */
    override fun onDisconnect() = Unit

    override fun onAuthError() {
        val current = config ?: return
        Log.e(TAG, "${current.platform.label} rejected stream credentials")
        executor.execute {
            stopInternal(
                LiveStreamState(
                    LiveStreamStatus.ERROR,
                    refused(current.platform),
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
        LiveVideoMode.BACK_CAMERA, LiveVideoMode.BOTH_CAMERAS -> createCameraSource(front = false, onFailure)
        LiveVideoMode.FRONT_CAMERA -> createCameraSource(front = true, onFailure)
    }

    private fun createCameraSource(front: Boolean, onFailure: (String) -> Unit): Camera2Source =
        Camera2Source(appContext).apply {
            if (front) switchCamera()
            fun lost(then: () -> Unit) {
                val attempt = cameraAnswer
                attempt.complete(false)
                // Android can report one refusal twice: the second must not end a later, successful try.
                executor.execute { if (stream?.videoSource === this && cameraAnswer === attempt) then() }
            }
            setCameraCallback(object : CameraCallbacks {
                override fun onCameraChanged(facing: CameraHelper.Facing) = Unit

                override fun onCameraError(error: String) = lost {
                    val state = _state.value
                    when {
                        // Not every phone that promises both cameras at once can do it.
                        second?.giveUp() == true -> restartCamera(this@apply)
                        state.cameraOpened || state.cameraLost -> cameraLost()
                        else -> onFailure("Camera failed: $error")
                    }
                }

                override fun onCameraOpened() {
                    _state.update { it.copy(cameraOpened = true) }
                    cameraAnswer.complete(true)
                }

                override fun onCameraDisconnected() = lost(::cameraLost)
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
     * Returns the first size the camera and encoder take, or null when they take none.
     */
    private fun prepareVideo(candidate: MultiStream, config: LiveStreamConfig, recordVideo: Boolean): LiveVideoProfile? {
        return liveVideoProfiles(config.videoMode, !config.landscapeFrame, config.quality).firstOrNull { profile ->
            val separateRecordEncoder = recordVideo && config.streams
            recordBitrate = VideoRecordingPolicy.recordBitrate(profile.sourceHeight)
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
            if (prepared) {
                poseSensor?.let { keepUpright(it.pose) } // prepareVideo has just set its own turn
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

private fun String.typeOf(): MultiType = if (startsWith("srt://")) MultiType.SRT else MultiType.RTMP

/** Backoff between reconnects: 2, 4, 8, 16 s, then every 30 s, so a few minutes' outage is ridden out. */
internal fun reconnectDelayMs(attempt: Int): Long = minOf(2_000L shl attempt.coerceIn(0, 4), 30_000L)

/**
 * Whether to try a destination again. A connection that held makes the next failure a new outage, with
 * about 5 minutes of tries. One the server never took, or dropped at once, points to a wrong address or
 * key: that ends after 3 tries with an explanation instead of reconnecting forever.
 */
internal class ReconnectPolicy {
    private var connectedAt: Long? = null
    private var attempt = 0
    /** A connection has lasted, so a failure is the network, not the settings. */
    var held = false
        private set
    /** The server took a connection at least once, so its address is right. */
    var answered = false
        private set

    fun connected(now: Long) {
        connectedAt = now
        answered = true
    }

    /** How long to wait before the next try, or null to give up. */
    fun failed(now: Long): Long? {
        if (connectedAt?.let { now - it >= HELD_MS } == true) {
            held = true
            attempt = 0
        }
        connectedAt = null
        return if (attempt < (if (held) OUTAGE_RETRIES else SETUP_RETRIES)) reconnectDelayMs(attempt++) else null
    }

    companion object {
        const val HELD_MS = 15_000L
        const val SETUP_RETRIES = 2
        const val OUTAGE_RETRIES = 14
    }
}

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
        if (quality.height > 1080) add(1920 to 1080)
        add(1280 to 720)
        if (videoMode != LiveVideoMode.ARTWORK) add(640 to 480)
        // Android promises no more than this for two cameras at once.
        if (videoMode == LiveVideoMode.BOTH_CAMERAS) removeAll { it.second > 1080 }
    }.distinct()
    return sizes.map { (width, height) -> LiveVideoProfile(width, height, rotation) }
}

internal const val NO_MIXER_SOUND =
    "No sound from the mixer is reaching the stream. Check the mixer and its cable, then go live again."
internal const val NO_SOUND_SENT = "The phone could not send the sound. Go live again."
internal const val NO_PICTURE_SENT = "The phone could not send the picture. Choose a lower quality, then go live again."
internal const val CAMERA_NOT_STARTED =
    "The camera could not start. Close other camera apps or choose a lower quality, then try again."
internal const val ARTWORK_UNUSABLE = "This picture cannot be used. Choose another one."
internal const val STREAM_NOT_STARTED = "The stream did not start. Go live again."
internal fun smallerVideo(asked: Int, got: Int) = "This phone cannot do ${asked}p, so the picture is ${got}p."

internal fun mediaValidationFailure(state: LiveStreamState): String = when {
    state.audioPcmBytes == 0L -> NO_MIXER_SOUND
    state.audioFramesSent == 0L -> NO_SOUND_SENT
    state.usesCamera && !state.cameraOpened -> CAMERA_NOT_STARTED
    state.videoFramesSent == 0L -> NO_PICTURE_SENT
    else -> STREAM_NOT_STARTED
}

private fun CodecTypeError.label(): String = when (this) {
    CodecTypeError.AUDIO_CODEC -> "AAC"
    CodecTypeError.VIDEO_CODEC -> "H.264"
}
