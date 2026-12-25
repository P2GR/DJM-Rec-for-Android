package com.audiopro.djmrec.streaming

import androidx.annotation.StringRes
import com.audiopro.djmrec.R
import java.net.URI

enum class LivePlatform(
    val label: String,
    val defaultServerUrl: String,
    /** Where the user finds the stream key, or turns live streaming on. */
    val setupUrl: String? = null,
    /** The most video the service takes; a higher [LiveStreamQuality] is sent at this rate. */
    val maxVideoBitrate: Int = Int.MAX_VALUE
) {
    YOUTUBE("YouTube", "rtmps://a.rtmps.youtube.com/live2", "https://www.youtube.com/features"),
    TWITCH("Twitch", "rtmps://ingest.global-contribute.live-video.net/app",
        "https://dashboard.twitch.tv/settings/stream", 6_000_000),
    /** Mixcloud warns of viewer buffering above 3500 kbps; the margin covers encoder overshoot. */
    MIXCLOUD("Mixcloud", "rtmp://rtmp.mixcloud.com/broadcast", "https://www.mixcloud.com/live/new/", 3_000_000),
    CUSTOM("Custom server", ""),
    /** No stream: camera video with mixer audio is only saved to the phone. */
    LOCAL("Phone only (record video)", "")
}

enum class LiveVideoMode(@StringRes val label: Int) {
    BACK_CAMERA(R.string.live_mode_rear),
    FRONT_CAMERA(R.string.live_mode_front),
    /** The rear one large and the front one small in a corner; switching the camera swaps them. */
    BOTH_CAMERAS(R.string.live_mode_both),
    ARTWORK(R.string.live_mode_artwork)
}

/**
 * Concrete stream quality: encoder source size + video bitrate. Presets are named by
 * their resolution (720p/1080p/1440p); Custom carries the user-chosen size and a
 * 5-30 Mbps bitrate. [detail] renders resolution + bitrate for buttons and summaries.
 */
data class LiveStreamQuality(
    val id: String,
    val label: String,
    val width: Int,
    val height: Int,
    val videoBitrate: Int,
    val preset: Boolean = true
) {
    val detail: String
        get() = (if (preset) "" else "Custom \u00b7 ") + "${height}p \u00b7 ${videoBitrate / 1_000_000} Mbps"

    companion object {
        val P720 = LiveStreamQuality("720", "720p", 1280, 720, 5_000_000)
        val P1080 = LiveStreamQuality("1080", "1080p", 1920, 1080, 8_000_000)
        val P1440 = LiveStreamQuality("1440", "1440p", 2560, 1440, 15_000_000)
        val PRESETS = listOf(P720, P1080, P1440)
    }
}

data class LiveStreamConfig(
    val platform: LivePlatform,
    val serverUrl: String,
    val streamKey: String,
    val videoMode: LiveVideoMode,
    val portrait: Boolean,
    val artworkUri: String? = null,
    val audioBitrate: Int = when (platform) {
        LivePlatform.YOUTUBE -> 128_000
        LivePlatform.MIXCLOUD -> 320_000
        else -> 256_000
    },
    val quality: LiveStreamQuality = LiveStreamQuality.P720,
    /** Also save camera video + mixer audio as one MP4 in Movies/DJMRec. */
    val recordVideo: Boolean = platform == LivePlatform.LOCAL,
    /** Start the normal lossless audio recording together with the stream. */
    val alsoRecordAudio: Boolean = true,
    /** More full stream URLs (server and key in one), each sent the same encoded stream. */
    val extraDestinations: List<String> = emptyList()
) {
    /** Video bitrate follows the selected [quality], up to what the platform takes. */
    val videoBitrate: Int
        get() = minOf(quality.videoBitrate, platform.maxVideoBitrate)

    /**
     * The encoded frame is 16:9. Mixcloud's player is 16:9 only, so it gets one even with the
     * phone upright: the camera picture is pillarboxed (centred, black bars at the sides) and
     * artwork fills the frame. Other platforms take the shape the phone is held in.
     */
    val landscapeFrame: Boolean
        get() = !portrait || platform == LivePlatform.MIXCLOUD

    /** The picture itself is upright 9:16: the camera with the phone held in portrait. */
    val portraitPicture: Boolean
        get() = portrait && (!landscapeFrame || videoMode != LiveVideoMode.ARTWORK)

    /** False for [LivePlatform.LOCAL], which only records video to the phone. */
    val streams: Boolean
        get() = platform != LivePlatform.LOCAL

    fun endpoint(): String {
        require(streams) { "Phone-only recording has no stream destination" }
        val server = serverUrl.trim().trimEnd('/')
        val key = streamKey.trim().trimStart('/')
        checkStreamUrl(server)
        require(!key.any(Char::isWhitespace)) { "Stream key cannot contain spaces" }
        if (server.startsWith("srt://")) {
            // SRT servers name the stream in the streamid; some take it in the URL instead.
            return if (key.isEmpty()) named(server) else withStreamId(server, key)
        }
        require(key.isNotEmpty()) { "Stream key is required" }
        return "$server/$key"
    }

    /** [extraDestinations], checked. Each one sends the full stream again, so upload adds up. */
    fun extraEndpoints(): List<String> {
        val urls = extraDestinations.map { it.trim() }.filter { it.isNotEmpty() }
        require(urls.size <= MAX_EXTRA_DESTINATIONS) { "Extra destinations: at most $MAX_EXTRA_DESTINATIONS" }
        urls.forEachIndexed { index, url ->
            // "Extra destination" leads every message so the screen shows it under those fields.
            runCatching {
                checkStreamUrl(url)
                require(!url.any(Char::isWhitespace)) { "remove the spaces" }
                require(url.startsWith("srt://") || URI(url).path.trim('/').contains('/')) {
                    "add the stream key, such as rtmp://live.twitch.tv/app/YOUR-KEY"
                }
            }.onFailure { throw IllegalArgumentException("Extra destination ${index + 1}: ${it.message}") }
        }
        return urls.map { if (it.startsWith("srt://")) named(it) else it }
    }

    companion object {
        const val MAX_EXTRA_DESTINATIONS = 3

        private fun withStreamId(srt: String, id: String) = "$srt${if ('?' in srt) '&' else '?'}streamid=$id"

        /** Receivers such as OBS and vMix need no stream name and ignore one, but the library refuses to call without. */
        private fun named(srt: String) =
            if ("streamid=" in srt || URI(srt).path.trim('/').isNotEmpty()) srt else withStreamId(srt, "live")

        private fun checkStreamUrl(url: String) {
            require(url.startsWith("rtmp://") || url.startsWith("rtmps://") || url.startsWith("srt://")) {
                "Server URL must start with rtmp://, rtmps:// or srt://"
            }
            val uri = runCatching { URI(url) }.getOrNull()
            require(uri?.host?.isNotBlank() == true) { "Enter a valid server URL" }
            require(!url.startsWith("srt://") || uri!!.port > 0) { "SRT needs a port, such as srt://example.com:9000" }
        }
    }
}

enum class LiveStreamStatus {
    IDLE,
    PREPARING,
    CONNECTING,
    RECONNECTING,
    LIVE,
    ENDING,
    ERROR
}

data class LiveStreamState(
    val status: LiveStreamStatus = LiveStreamStatus.IDLE,
    val message: String = "Ready to stream",
    val platform: LivePlatform? = null,
    val videoMode: LiveVideoMode = LiveVideoMode.ARTWORK,
    val bitrateBitsPerSecond: Long = 0,
    val droppedAudioFrames: Long = 0,
    val droppedVideoFrames: Long = 0,
    val audioFramesSent: Long = 0,
    val videoFramesSent: Long = 0,
    val cameraFramesCaptured: Long = 0,
    val cameraOpened: Boolean = false,
    /** Another app has the camera: sound goes on, with the last picture. */
    val cameraLost: Boolean = false,
    val audioPcmBytes: Long = 0,
    val audioPeakDb: Float = -60f,
    val startedAtMillis: Long = 0,
    /** MP4 video is being saved to the phone (with or without a stream). */
    val recordingVideo: Boolean = false,
    val videoStartedAtMillis: Long = 0,
    /** A stopped video's segments are being joined into one MP4; this outlives the stream. */
    val finishingVideo: Boolean = false,
    /** Progress or outcome of joining the last video, shown until the next video starts. */
    val videoJoinMessage: String? = null,
    /** Storage/recording warning for the video file, shown next to the stream status. */
    val videoMessage: String? = null,
    /** Trouble with an extra destination; the main stream is unaffected. */
    val extraMessages: List<String> = emptyList(),
    /** Frame rate and bitrate are reduced because the phone is overheating. */
    val overheated: Boolean = false,
    val cameraLocks: CameraLocks = CameraLocks()
) {
    val isActive: Boolean
        get() = status != LiveStreamStatus.IDLE && status != LiveStreamStatus.ERROR

    val usesCamera: Boolean
        get() = videoMode != LiveVideoMode.ARTWORK

    /** Video is still being written or joined, so the service must stay in the foreground. */
    val savingVideo: Boolean
        get() = recordingVideo || finishingVideo

    /** Phone-only video recording: "live" means recording, nothing goes to viewers. */
    val localOnly: Boolean
        get() = platform == LivePlatform.LOCAL
}

/** Camera auto-adjustments frozen at their current values (club lights make them pump). */
data class CameraLocks(
    val exposure: Boolean = false,
    val focus: Boolean = false,
    val whiteBalance: Boolean = false
)
