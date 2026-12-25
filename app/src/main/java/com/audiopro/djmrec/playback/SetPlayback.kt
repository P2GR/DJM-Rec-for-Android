package com.audiopro.djmrec.playback

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.os.PowerManager
import android.util.Log
import androidx.annotation.StringRes
import com.audiopro.djmrec.R
import com.audiopro.djmrec.storage.LibraryRecording
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The recording that plays from the Recordings screen. It lives outside that screen, so turning the
 * phone or the screen off does not end it; [PlaybackService] shows its controls. Main thread only.
 */
object SetPlayback {
    data class Playing(val recording: LibraryRecording, val durationMillis: Long, val ready: Boolean = false, val playing: Boolean = false)

    val state = MutableStateFlow<Playing?>(null)
    /** Why the last recording could not be played. */
    @get:StringRes val failure = MutableStateFlow<Int?>(null)
    /** Goes up with each jump, as the position is not in [state]. */
    val seeks = MutableStateFlow(0)

    private var player: MediaPlayer? = null
    private var focus: PlaybackFocus? = null

    val positionMillis: Long get() = player?.takeIf { state.value?.ready == true }?.currentPosition?.toLong() ?: 0

    fun open(context: Context, recording: LibraryRecording) {
        if (state.value?.recording?.uri == recording.uri) return play()
        close()
        val app = context.applicationContext
        focus = PlaybackFocus(app, pause = ::hold, resume = ::play)
        state.value = Playing(recording, recording.duration)
        val opened = MediaPlayer()
        player = opened
        opened.setAudioAttributes(PlaybackFocus.MUSIC)
        opened.setWakeMode(app, PowerManager.PARTIAL_WAKE_LOCK)
        opened.setOnPreparedListener {
            state.value = Playing(recording, it.duration.toLong().takeIf { known -> known > 0 } ?: recording.duration, ready = true)
            play()
        }
        opened.setOnCompletionListener {
            pause()
            seekTo(0) // or the lock screen stays at the end when it plays again
        }
        opened.setOnErrorListener { _, what, extra ->
            Log.w("SetPlayback", "Playing failed: $what/$extra")
            fail(R.string.library_play_failed)
            true
        }
        runCatching {
            opened.setDataSource(app, recording.uri)
            opened.prepareAsync()
        }.onSuccess {
            runCatching { app.startService(Intent(app, PlaybackService::class.java)) }
                .onFailure { Log.w("SetPlayback", "No lock screen controls", it) }
        }.onFailure {
            Log.w("SetPlayback", "Opening failed", it)
            fail(R.string.library_open_failed)
        }
    }

    fun play() {
        val current = state.value ?: return
        if (!current.ready || current.playing || focus?.take() != true) return
        player?.start()
        state.value = current.copy(playing = true)
    }

    fun pause() {
        hold()
        focus?.release()
    }

    /** Silent, but still first in line for the sound: a call ends by itself. */
    private fun hold() {
        val current = state.value ?: return
        if (!current.playing) return
        player?.pause()
        state.value = current.copy(playing = false)
    }

    fun seekTo(millis: Long) {
        val current = state.value ?: return
        if (!current.ready) return
        player?.seekTo(millis.coerceIn(0, current.durationMillis), MediaPlayer.SEEK_CLOSEST_SYNC)
        seeks.value++
    }

    fun close() {
        focus?.release()
        focus = null
        player?.release()
        player = null
        state.value = null
    }

    private fun fail(@StringRes reason: Int) {
        close()
        failure.value = reason
    }
}
