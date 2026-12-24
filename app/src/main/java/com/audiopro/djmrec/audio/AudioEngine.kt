package com.audiopro.djmrec.audio

/**
 * Thin Kotlin/JNI boundary over the native `UsbAudioEngine`. The engine owns exactly one
 * AAudio exclusive stream + one ring buffer + one encoder at a time, so this wrapper is a
 * singleton object rather than a class — mirrors the native side's lifetime.
 *
 * All native calls are safe to invoke from any thread; the native side takes its own locks
 * around state transitions. However callers should still serialize start/stop/pause calls
 * (the ViewModel does this) to avoid nonsensical overlapping transitions.
 */
object AudioEngine {

    init {
        System.loadLibrary("djmrec_audio")
    }

    /**
     * Opens the exclusive, low-latency AAudio input stream bound to [audioManagerDeviceId] and
     * allocates the ring buffer. Must be called before [startRecording].
     *
     * @return the sample rate AAudio actually negotiated (may differ from a hint if the
     *   hardware does not support it), or -1 on failure.
     */
    external fun open(
        audioManagerDeviceId: Int,
        sampleRateHint: Int,
        channelCount: Int,
        bitDepth: Int
    ): Int

    /**
     * Opens the raw libusb isochronous capture path instead of AAudio/AudioRecord, extracting
     * a stereo pair out of a wider multichannel USB Audio interface. This exists because
     * AAudio has no API to select an arbitrary channel *offset* out of a multichannel UAC2
     * interface -- it only ever gives you channels 1/2 (or all N channels, undifferentiated).
     * Mixers like the Pioneer DJM-A9 expose a combined 12-channel interface. This path can
     * select any stereo pair and, for the DJM-A9, routes MIX (REC OUT) to that pair first.
     *
     * @param fd an *open* `UsbDeviceConnection.getFileDescriptor()` -- the connection must be
     *   kept open (not `.close()`'d) for the entire capture session; see
     *   `UsbAudioManager.openIsoCaptureHandle()`.
     * @param interfaceNumber the AudioStreaming interface number (not AudioControl).
     * @param alternateSetting the alt setting whose isochronous endpoint carries audio (UAC2
     *   devices idle on alt setting 0, which has no endpoint / zero bandwidth).
     * @param endpointAddress the isochronous IN endpoint address (e.g. `0x81`).
     * @param maxPacketSize `wMaxPacketSize` from that endpoint's descriptor.
     * @param totalChannels total interleaved channel count in the *wire* format (e.g. 12).
     * @param subframeSize bytes per sample container on the wire (1/2/3/4).
     * @param bitResolution significant bits per sample within that container (e.g. 24).
     * @param extractChannelOffset 0-indexed first channel of the stereo pair to pull out.
     * @param sampleRateHint trusted as-is; nothing in this path negotiates a rate back from
     *   the device the way AAudio does.
     * @param multitrack advanced mode: also run every wire channel through the track bus so
     *   each stereo pair can be metered and recorded as its own file next to the master.
     * @return `sampleRateHint` on success, or -1 on failure.
     */
    external fun openUsbIso(
        fd: Int,
        interfaceNumber: Int,
        alternateSetting: Int,
        endpointAddress: Int,
        maxPacketSize: Int,
        totalChannels: Int,
        subframeSize: Int,
        bitResolution: Int,
        extractChannelOffset: Int,
        clockControlInterfaceNumber: Int,
        clockSourceId: Int,
        clockSupportsFrequencySet: Boolean,
        feedbackEndpointAddress: Int,
        feedbackMaxPacketSize: Int,
        vendorId: Int,
        productId: Int,
        rawDescriptors: ByteArray,
        sampleRateHint: Int,
        multitrack: Boolean
    ): Int

    /**
     * Begins pulling from the ring buffer into the selected encoder and writing to [outputPath].
     * [format] is [RecordingFormat.nativeValue].
     */
    external fun startRecording(outputPath: String, format: Int): Boolean

    external fun startRecordingFd(fd: Int, format: Int): Boolean

    external fun rollRecordingFd(fd: Int, format: Int): Boolean

    /** Flushes a recoverable checkpoint and returns current part bytes, or -1 on failure. */
    external fun checkpointRecording(): Long

    external fun getRecordingErrorCode(): Int

    external fun isStreamOpen(): Boolean

    /** Starts/stops independent stereo PCM tap used by AAC livestream encoder. */
    external fun startLivePcm(): Boolean

    external fun stopLivePcm()

    /** Reads little-endian stereo PCM16 without consuming recording writer data. */
    external fun readLivePcm16(destination: ByteArray): Int

    external fun pauseRecording()

    external fun resumeRecording()

    /** Stops the encoder, flushes/patches file headers, and returns the final duration in ms. */
    external fun stopRecording(): Long

    /** Tears down the AAudio stream and ring buffer. Safe to call even if never opened. */
    external fun close()

    /**
     * Instantaneous stereo meter reading, in the layout
     * `[leftPeakDb, leftRmsDb, rightPeakDb, rightRmsDb]`, already scaled to dBFS in
     * Trailing floats: committed cursor modulo 1048576, then bin duration in milliseconds.
     * Polled by the monitoring thread; UI scrolling uses the display frame clock.
     */
    external fun getLevels(): FloatArray

    external fun isClipping(): Boolean

    external fun getElapsedMillis(): Long

    /** Underrun/overrun counters on the ring buffer, useful for diagnosing dropped audio. */
    external fun getXRunCount(): Int

    /** [completed, missed, empty, partial, bytes, nonZeroBytes, resubmitFailures] for raw USB capture. */
    external fun getUsbIsoTransferStats(): LongArray

    /** Structured native pipeline/session snapshot included in release diagnostic reports. */
    external fun getDiagnosticSummary(): String

    /**
     * RGB waveform snapshot: returns `kWaveformBinCount * 4 + 2` floats in the layout
     * `[amp0, low0, mid0, high0, amp1, low1, mid1, high1, ...]`, each in [0, 1].
     * Low ≈ red, mid ≈ green, high ≈ blue — the CDJ-3000 color mapping.
     * Trailing floats: committed cursor modulo 1048576, then bin duration in milliseconds.
     * Polled by the monitoring thread; UI scrolling uses the display frame clock.
     */
    external fun getWaveformBins(): FloatArray

    /** Enables native frequency analysis for the optional live waveform. */
    external fun setRecordingGainDb(gainDb: Int)

    external fun setWaveformEnabled(enabled: Boolean)

    /**
     * Applies to the next [startRecording]/[startRecordingFd]: drop the digital silence before
     * the first audible sample (about -60 dBFS), keeping a short pre-roll before the onset.
     */
    external fun setTrimLeadingSilence(enabled: Boolean)

    /** True while a recording is running but still discarding leading silence. */
    external fun isAwaitingAudio(): Boolean

    /** Look-ahead safety limiter at -1 dBFS on the recording gain stage (default on). */
    external fun setLimiterEnabled(enabled: Boolean)

    /** Largest limiter gain reduction since the previous call, in dB (0 when not limiting). */
    external fun takeLimiterReductionDb(): Float

    /** Keep the last 15 s while monitoring and prepend them when recording starts. */
    external fun setPreRecordEnabled(enabled: Boolean)

    /** Silent audio (below about -60 dBFS) at the end of the file so far, in ms. */
    external fun getTrailingSilenceMillis(): Long

    /**
     * Opens a second writer (e.g. an MP3 copy of a WAV/FLAC set) that the next
     * [startRecordingFd] fills with the same audio. Call while not recording.
     */
    external fun prepareCompanionFd(fd: Int, format: Int): Boolean

    external fun clearPendingCompanion()

    /** Non-zero once the companion writer failed; the master recording is unaffected. */
    external fun getCompanionErrorCode(): Int

    // --- Multitrack (only after openUsbIso(..., multitrack = true)) ---

    /** Wire channels feeding the tracks, or 0 when multitrack is off. */
    external fun getTrackChannelCount(): Int

    /** Opens track [track]'s file for the next [startRecordingFd]; call while not recording. */
    external fun prepareTrackFd(track: Int, fd: Int, format: Int): Boolean

    external fun clearPendingTracks()

    /** Next WAV part for [track]; the next [rollRecordingFd] swaps it in on the master's frame. */
    external fun prepareTrackRollFd(track: Int, fd: Int, format: Int): Boolean

    /** Bit t is set once track t's file failed; the master and the other tracks continue. */
    external fun getTrackErrorMask(): Int

    /** Bit t is set once track t's file holds sound above -60 dBFS; cleared when a recording starts. */
    external fun getTrackSoundMask(): Int

    /** -24..+12 dB. Above 0 dB the track's own limiter keeps peaks under -1 dBFS. */
    external fun setTrackGainDb(track: Int, gainDb: Float)

    external fun setTrackWaveformsEnabled(enabled: Boolean)

    /**
     * Three floats per wire channel: peak dBFS since the previous call, smoothed RMS dBFS and
     * 1f when it clipped since the previous call. Null while the engine is busy opening.
     */
    external fun getTrackLevels(): FloatArray?

    /** Same layout as [getWaveformBins], for one track. */
    external fun getTrackWaveformBins(track: Int): FloatArray

    /** First channel of the pair recorded as the master; -1 while AUTO is still choosing. */
    external fun getMasterChannelOffset(): Int

    /**
     * Routes Pioneer USB output [output] to vendor [source]; 0 or a negative error code.
     * [restoreSource] >= 0 for mixers that cannot report routes: written back on stop.
     */
    external fun setPioneerTrackSource(output: Int, source: Int, restoreSource: Int): Int

    /** Current vendor source of Pioneer USB output [output], or -1 when unreadable. */
    external fun getPioneerTrackSource(output: Int): Int

    // --- Phone mic (see MicCapture) ---

    /**
     * Writer slot of the phone-mic file for [prepareTrackFd], [prepareTrackRollFd] and
     * [getTrackErrorMask]; mirrors native UsbAudioEngine::kMicTrack. A recording whose mic file
     * is prepared carries the mic as one more channel, lined up with the master from frame 0.
     */
    const val PHONE_MIC_SLOT = 16

    /** Mic samples at [micSampleRate] start arriving: on Record, or on resume with [newRecording] false. */
    external fun beginPhoneMic(micSampleRate: Int, newRecording: Boolean)

    /** The mic stopped (pause, failure or close); its channel records silence. */
    external fun endPhoneMic()

    /** Mono PCM16 from the mic's reader thread; dropped when the native mic buffer is full. */
    external fun pushPhoneMic(samples: ShortArray, count: Int)
}
