package com.audiopro.djmrec.streaming

/** Cumulative packet totals alone cannot prove that a live stream still carries audio/video. */
internal class MediaProgressWatchdog {
    companion object {
        /** Sound and picture stopped together, or never arrived: the network is gone, not an encoder. */
        const val NOTHING_SENT = "nothing sent or confirmed"
        private const val LIMIT_MS = 10_000L

        /** A slow uplink takes data in blocks of 1 MB, so at 500 kbit/s a healthy stream stands still for 17 s. */
        private const val SEND_LIMIT_MS = 25_000L
    }

    private val counts = LongArray(4)
    private val advancedAt = LongArray(4)
    private var roundTrips = 0
    fun reset(now: Long) {
        counts.fill(0)
        advancedAt.fill(now)
        roundTrips = 0
    }

    /**
     * [roundTrip] is what an SRT server measured, in microseconds, when it last confirmed our data. SRT sends into a
     * dead network without an error, so only this figure standing still gives it away. Leave it 0 for other servers.
     */
    fun failure(now: Long, pcm: Long, audio: Long, video: Long, roundTrip: Long = 0): String? {
        val current = longArrayOf(pcm, audio, video, roundTrip)
        for (i in current.indices) {
            if (current[i] != counts[i]) {
                counts[i] = current[i]
                advancedAt[i] = now
                if (i == 3) roundTrips++
            }
        }
        val lastSent = maxOf(advancedAt[1], advancedAt[2])
        // A server that always reports the same figure does not measure, so it proves nothing.
        val unconfirmed = roundTrips > 1 && now - advancedAt[3] >= LIMIT_MS
        return when {
            now - advancedAt[0] >= LIMIT_MS -> NO_MIXER_SOUND
            unconfirmed || now - lastSent >= SEND_LIMIT_MS -> NOTHING_SENT
            lastSent - advancedAt[1] >= SEND_LIMIT_MS -> NO_SOUND_SENT
            lastSent - advancedAt[2] >= SEND_LIMIT_MS -> NO_PICTURE_SENT
            else -> null
        }
    }
}
