package com.audiopro.djmrec.audio

/** Container formats the native encoder chain supports. Ordinal maps 1:1 to the C++ enum. */
enum class RecordingFormat(val nativeValue: Int, val extension: String) {
    WAV(0, "wav"),
    FLAC(1, "flac"),
    MP3(2, "mp3")
}

/** Bit depth requested from the hardware. 24-bit is packed into a 32-bit container by AAudio. */
enum class BitDepth(val bits: Int) {
    PCM_16(16),
    PCM_24(24),
    PCM_32(32)
}

sealed class RecordingState {
    data object Idle : RecordingState()
    data object Preparing : RecordingState()
    /** Audio stream is open and meters/waveform are live, but no file is being written. */
    data object Monitoring : RecordingState()
    data object Recording : RecordingState()
    data object Paused : RecordingState()
    data class Error(val message: String) : RecordingState()
}

/** Real-time peak/RMS reading for one channel, already converted to dBFS by the native meter. */
data class ChannelLevel(val peakDb: Float, val rmsDb: Float, val isClipping: Boolean)

data class StereoLevels(
    val left: ChannelLevel,
    val right: ChannelLevel,
    /** [RecentPeak] of both channels: tells whether there is a signal. Only the main meter holds it. */
    val recentPeakDb: Float = maxOf(left.peakDb, right.peakDb)
)

/** Loudest level of the last [HOLD_MILLIS]: the silence between two kicks is not a lost signal. */
internal class RecentPeak {
    private val readings = ArrayDeque<Pair<Long, Float>>()

    fun add(peakDb: Float, nowMillis: Long): Float {
        readings.addLast(nowMillis to peakDb)
        while (nowMillis - readings.first().first >= HOLD_MILLIS) readings.removeFirst()
        return readings.maxOf { it.second }
    }

    private companion object {
        const val HOLD_MILLIS = 3_000L // one bar at 80 BPM
    }
}
