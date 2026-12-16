package com.audiopro.djmrec.streaming

/**
 * Timestamps stereo PCM16 blocks by sample count (no jitter when several USB buffers arrive
 * together) while keeping that count on the phone clock the video uses. The mixer runs on its
 * own crystal, a few ppm off the phone's: uncorrected, sound and picture drift apart by about
 * 0.2 s per hour at 50 ppm. Once the smoothed drift passes [DRIFT_LIMIT_US], one frame per
 * block is dropped or repeated, which is inaudible in music, so players that clock video off
 * the audio they play stay in sync.
 */
internal class PcmFrameClock(private val sampleRate: Int) {
    class Block(val pcm: ByteArray, val timeMicros: Long)

    private var origin: Long? = null
    private var frames = 0L
    private var drift = 0.0 // smoothed (sample-clock time - phone-clock time) of each block, µs

    fun next(pcm: ByteArray, nowMicros: Long): Block {
        require(sampleRate > 0 && pcm.size >= 8 && pcm.size % 4 == 0)
        val start = nowMicros - pcm.size / 4L * 1_000_000 / sampleRate
        if (origin == null) origin = start
        var time = origin!! + frames * 1_000_000 / sampleRate
        // Preserve a real capture gap rather than slowly playing queued audio to catch up.
        if (start - time > GAP_US) {
            origin = start
            frames = 0
            drift = 0.0
            time = start
        }
        drift += ((time - start) - drift) * SMOOTHING
        val out = when {
            drift > DRIFT_LIMIT_US -> pcm.copyOf(pcm.size - 4) // mixer fast: drop the last frame
            drift < -DRIFT_LIMIT_US -> pcm + pcm.copyOfRange(pcm.size - 4, pcm.size) // slow: repeat it
            else -> pcm
        }
        frames += out.size / 4
        return Block(out, time)
    }

    private companion object {
        const val GAP_US = 250_000L
        const val DRIFT_LIMIT_US = 20_000.0
        const val SMOOTHING = 0.02 // ~2 s at one block per ~40 ms: ignores read-timing jitter
    }
}
