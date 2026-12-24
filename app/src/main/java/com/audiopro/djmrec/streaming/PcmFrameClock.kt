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
    private var lateSince: Long? = null

    /** [pcm] with its time, or null when all of it has to be left out. */
    fun next(pcm: ByteArray, nowMicros: Long): Block? {
        require(sampleRate > 0 && pcm.size >= 8 && pcm.size % 4 == 0)
        val start = nowMicros - pcm.size / 4L * 1_000_000 / sampleRate
        if (origin == null) origin = start
        var time = origin!! + frames * 1_000_000 / sampleRate
        // A busy phone fetches sound late, but then has all of it at once. Only when it stays late was sound really
        // missed: preserve that gap rather than slowly playing queued audio to catch up.
        lateSince = if (start - time > GAP_US) lateSince ?: nowMicros else null
        if (nowMicros - (lateSince ?: nowMicros) >= GAP_PROOF_US) {
            origin = start
            frames = 0
            drift = 0.0
            time = start
        }
        // The first sound of a stream often waited while the phone was busy starting, so what follows comes early.
        // Cut the difference at once: trimmed one frame at a time, sound lags behind the picture for minutes.
        // The same goes for sound that still turns up after its gap was preserved.
        val early = time - start
        if (early > GAP_US) {
            origin = time
            frames = 0
        }
        val cut = if (frames < 2L * sampleRate && early > DRIFT_LIMIT_US) (early * sampleRate / 1_000_000).toInt() * 4 + 4 else 0
        if (cut >= pcm.size) return null
        drift += (early - drift) * SMOOTHING
        val out = when {
            cut > 0 -> pcm.copyOfRange(cut, pcm.size)
            drift > DRIFT_LIMIT_US -> pcm.copyOf(pcm.size - 4) // mixer fast: drop the last frame
            drift < -DRIFT_LIMIT_US -> pcm + pcm.copyOfRange(pcm.size - 4, pcm.size) // slow: repeat it
            else -> pcm
        }
        frames += out.size / 4
        return Block(out, time)
    }

    private companion object {
        const val GAP_US = 250_000L
        const val GAP_PROOF_US = 1_000_000L
        const val DRIFT_LIMIT_US = 20_000.0
        const val SMOOTHING = 0.02 // ~2 s at one block per ~40 ms: ignores read-timing jitter
    }
}
