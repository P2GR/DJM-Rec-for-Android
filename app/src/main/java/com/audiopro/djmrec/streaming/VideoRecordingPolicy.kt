package com.audiopro.djmrec.streaming

/** Bitrates, segment length and storage rules for MP4 video saved to the phone. */
object VideoRecordingPolicy {
    /** A killed app loses at most the MP4 segment being written, never the whole set. */
    const val SEGMENT_MINUTES = 10
    const val SEGMENT_DURATION_US = SEGMENT_MINUTES * 60L * 1_000_000L
    /** The file gets the full mixer quality even when the stream uses less. */
    const val AUDIO_BITRATE = 320_000
    /** Video stops below this, leaving the space to the lossless audio recording. */
    const val MIN_FREE_BYTES = 1_000_000_000L
    const val WARN_MINUTES = 30L

    /** Saved-file bitrate, independent of (and higher than) the adaptive stream bitrate. */
    fun recordBitrate(height: Int): Int = when {
        height >= 1440 -> 20_000_000
        height >= 1080 -> 12_000_000
        else -> 8_000_000
    }

    fun bytesPerSecond(videoBitrate: Int): Long = (videoBitrate.toLong() + AUDIO_BITRATE) / 8

    fun gigabytesPerHour(videoBitrate: Int): Double = bytesPerSecond(videoBitrate) * 3600 / 1e9

    /** Minutes of video that fit before [MIN_FREE_BYTES] is reached, next to [otherBytesPerSecond] of audio recording. */
    fun minutesRemaining(freeBytes: Long, videoBitrate: Int, otherBytesPerSecond: Long = 0): Long =
        (freeBytes - MIN_FREE_BYTES).coerceAtLeast(0) / (bytesPerSecond(videoBitrate) + otherBytesPerSecond) / 60

    /**
     * Android 10's MediaMuxer leaves AOSP MPEG4Writer on 32-bit chunk offsets with an implicit 4 GiB
     * limit (a track stops at 95%); Android 11+ always writes 64-bit offsets, so one file of any size.
     * shortcut: on Android 10 a joined set over this size is saved as several MP4s; write our own co64 muxer if users ask.
     */
    const val MAX_JOINED_BYTES_ANDROID_10 = 3_900_000_000L

    /** Consecutive [parts] grouped so each joined file stays within [maxBytes]; a part is never split. */
    fun <T> joinGroups(parts: List<T>, maxBytes: Long, bytes: (T) -> Long): List<List<T>> {
        val groups = mutableListOf<MutableList<T>>()
        var size = 0L
        parts.forEach { part ->
            if (groups.isEmpty() || size + bytes(part) > maxBytes) {
                groups += mutableListOf<T>()
                size = 0
            }
            groups.last() += part
            size += bytes(part)
        }
        return groups
    }

    /** Room to write a joined copy of [bytes] while [MIN_FREE_BYTES] stays free for the audio recording. */
    fun canJoin(freeBytes: Long, bytes: Long): Boolean =
        freeBytes == Long.MAX_VALUE || freeBytes - bytes >= MIN_FREE_BYTES

    /**
     * Where a part's sample lands in the joined file, placed by its track's first sample on the
     * recording's clock ([trackStartUs]) rather than the part's edit list: Android 10's MediaExtractor
     * ignores the start delay of a track that begins after the video.
     */
    fun joinedTimeUs(sampleUs: Long, firstSampleUs: Long, trackStartUs: Long, joinStartUs: Long): Long =
        trackStartUs - joinStartUs + sampleUs - firstSampleUs
}
