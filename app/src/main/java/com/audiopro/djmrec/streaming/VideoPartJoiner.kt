package com.audiopro.djmrec.streaming

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.util.Log
import com.audiopro.djmrec.storage.RecordingOutputManager
import com.audiopro.djmrec.storage.VideoOutputManager
import java.io.FileDescriptor
import java.nio.ByteBuffer

/** A published MP4 segment, and its first video and audio sample on the recording's clock (-1: none). */
internal data class VideoPart(
    val uri: Uri,
    val bytes: Long,
    val durationMillis: Long,
    val videoStartUs: Long,
    val audioStartUs: Long
)

/**
 * Joins a recording's MP4 segments into one file by copying their samples (no re-encoding). The
 * segments are deleted only after the joined file is published; until then it stays pending, so a
 * kill mid-join keeps every segment and [VideoOutputManager.removeInterrupted] deletes the copy.
 */
internal object VideoPartJoiner {
    private const val TAG = "VideoPartJoiner"
    const val JOINED = "Video saved as one MP4 in Movies/DJMRec"
    const val NO_STORAGE = "Not enough free storage to join the video: its parts are in Movies/DJMRec"
    const val FAILED = "Could not join the video: its parts are in Movies/DJMRec"

    fun joinedFiles(files: Int) = "Video saved as $files MP4 files in Movies/DJMRec"

    fun progress(percent: Int) = "Finishing video: $percent%"

    /** Joins [parts] (in recording order) and returns the outcome as an English message. Blocking. */
    fun join(context: Context, sessionId: String, parts: List<VideoPart>, onProgress: (percent: Int) -> Unit): String {
        val maxBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Long.MAX_VALUE
            else VideoRecordingPolicy.MAX_JOINED_BYTES_ANDROID_10
        val groups = VideoRecordingPolicy.joinGroups(parts, maxBytes) { it.bytes }
        val total = parts.sumOf { it.bytes }.coerceAtLeast(1)
        var done = 0L
        var shown = -1
        groups.forEachIndexed { index, group ->
            val name = VideoOutputManager.joinedName(sessionId, index + 1, groups.size)
            val bytes = group.sumOf { it.bytes }
            if (group.size == 1) {
                VideoOutputManager.rename(context, group[0].uri, name)
            } else {
                if (!VideoRecordingPolicy.canJoin(RecordingOutputManager.freeBytes(), bytes)) return NO_STORAGE
                val output = VideoOutputManager.create(context, name) ?: return FAILED
                val copied = runCatching {
                    remux(context, group, output.descriptor.fileDescriptor) { copiedBytes ->
                        val percent = ((done + copiedBytes) * 100 / total).toInt()
                        if (percent != shown) {
                            shown = percent
                            onProgress(percent)
                        }
                    }
                }.onFailure { Log.e(TAG, "Joining $name failed", it) }.isSuccess
                val last = group.last()
                val durationMillis = (last.videoStartUs - group[0].videoStartUs) / 1000 + last.durationMillis
                if (!copied || !VideoOutputManager.finalize(context, output, durationMillis)) {
                    VideoOutputManager.abandon(context, output)
                    return FAILED
                }
                group.forEach { VideoOutputManager.delete(context, it.uri) }
            }
            done += bytes
        }
        return if (groups.size == 1) JOINED else joinedFiles(groups.size)
    }

    /** Copies [group]'s samples into one MP4 at [out], each track placed by its start on the recording's clock. */
    private fun remux(context: Context, group: List<VideoPart>, out: FileDescriptor, onBytes: (Long) -> Unit) {
        val muxer = MediaMuxer(out, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            var formats: List<MediaFormat>? = null
            var tracks: List<Int> = emptyList()
            var buffer = ByteBuffer.allocateDirect(1 shl 20)
            val info = MediaCodec.BufferInfo()
            var copied = 0L
            group.forEach { part ->
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(context, part.uri, null)
                    val partFormats = List(extractor.trackCount, extractor::getTrackFormat)
                    val first = formats ?: partFormats.also {
                        tracks = it.map(muxer::addTrack)
                        muxer.start()
                        formats = it
                    }
                    // One file holds one SPS/PPS: an encoder restart mid-set could have changed them.
                    check(partFormats.size == first.size && partFormats.indices.all { partFormats[it].sameStream(first[it]) }) {
                        "Segment ${part.uri} has different tracks"
                    }
                    val starts = partFormats.map {
                        if (it.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")) part.videoStartUs else part.audioStartUs
                    }
                    val firsts = LongArray(partFormats.size) { -1 }
                    partFormats.indices.forEach(extractor::selectTrack)
                    while (true) {
                        val track = extractor.sampleTrackIndex
                        if (track < 0) break
                        val size = extractor.sampleSize.toInt()
                        if (size > buffer.capacity()) buffer = ByteBuffer.allocateDirect(size)
                        val read = extractor.readSampleData(buffer, 0)
                        if (read < 0) break
                        if (firsts[track] < 0) firsts[track] = extractor.sampleTime
                        val timeUs = VideoRecordingPolicy.joinedTimeUs(extractor.sampleTime, firsts[track], starts[track], group[0].videoStartUs)
                        val flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                        info.set(0, read, timeUs, flags)
                        muxer.writeSampleData(tracks[track], buffer, info)
                        copied += read
                        onBytes(copied)
                        extractor.advance()
                    }
                } finally {
                    extractor.release()
                }
            }
            muxer.stop()
        } finally {
            muxer.release()
        }
    }

    private fun MediaFormat.sameStream(other: MediaFormat) =
        getString(MediaFormat.KEY_MIME) == other.getString(MediaFormat.KEY_MIME) &&
            getByteBuffer("csd-0") == other.getByteBuffer("csd-0") && getByteBuffer("csd-1") == other.getByteBuffer("csd-1")
}
