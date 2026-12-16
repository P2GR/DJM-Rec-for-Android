package com.audiopro.djmrec.streaming

import androidx.annotation.StringRes
import com.audiopro.djmrec.R

enum class StreamSetupStatus {
    IDLE,
    CONNECTING,
    WAITING_FOR_USER,
    READY,
    ERROR
}

enum class YouTubePrivacy(val apiValue: String, @StringRes val label: Int) {
    PRIVATE("private", R.string.live_privacy_private),
    UNLISTED("unlisted", R.string.live_privacy_unlisted),
    PUBLIC("public", R.string.live_privacy_public)
}

data class StreamCredentials(
    val platform: LivePlatform,
    val serverUrl: String,
    val streamKey: String,
    val destinationUrl: String? = null,
    val shareUrl: String? = null
)

class YouTubeLiveSession internal constructor(
    accessToken: String,
    val broadcastId: String,
    val streamId: String
) {
    /** Refreshed in place on HTTP 401 via [StreamingSetupRepository.accessTokenRefresher]. */
    @Volatile
    internal var accessToken: String = accessToken

    val studioUrl: String = "https://studio.youtube.com/video/$broadcastId/livestreaming"
    val watchUrl: String = "https://www.youtube.com/watch?v=$broadcastId"

    override fun toString(): String =
        "YouTubeLiveSession(broadcastId=$broadcastId, streamId=$streamId, accessToken=***)"
}

data class PreparedYouTubeLive(
    val credentials: StreamCredentials,
    val session: YouTubeLiveSession
)

enum class YouTubeFinishResult {
    COMPLETED,
    DELETED
}

/** Snapshot of a live broadcast's audience and YouTube-reported ingest health. */
data class YouTubeLiveStats(
    val concurrentViewers: Int?,
    val healthLabel: String?,
    val healthIssues: List<String>
)

enum class YouTubeBroadcastStatus {
    IDLE,
    PLANNED,
    WAITING_FOR_INGEST,
    STARTING,
    LIVE,
    /** The stream dropped after going live; the broadcast stays open for a resume. */
    INTERRUPTED,
    COMPLETING,
    COMPLETE,
    ERROR
}

data class YouTubeBroadcastState(
    val status: YouTubeBroadcastStatus = YouTubeBroadcastStatus.IDLE,
    val message: String = "",
    val watchUrl: String? = null,
    val studioUrl: String? = null,
    val viewerCount: Int? = null,
    val healthLabel: String? = null,
    val healthIssues: List<String> = emptyList()
)

data class StreamSetupState(
    val platform: LivePlatform? = null,
    val status: StreamSetupStatus = StreamSetupStatus.IDLE,
    val message: String = "",
    val userCode: String? = null,
    val verificationUrl: String? = null,
    val credentials: StreamCredentials? = null
) {
    val isBusy: Boolean
        get() = status == StreamSetupStatus.CONNECTING || status == StreamSetupStatus.WAITING_FOR_USER
}
