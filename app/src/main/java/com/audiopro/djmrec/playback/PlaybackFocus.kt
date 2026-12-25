package com.audiopro.djmrec.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.core.content.ContextCompat

/**
 * What Android leaves to each app that plays sound: [pause] for a call, for another app that starts
 * to play and when the headphones come out, and [resume] after the call. Main thread only.
 */
class PlaybackFocus(private val context: Context, private val pause: () -> Unit, private val resume: () -> Unit) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(MUSIC)
        .setOnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> resume()
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pause()
                AudioManager.AUDIOFOCUS_LOSS -> stop()
            }
        }.build()
    private var held = false
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = stop()
    }

    /** Before playing. False when Android keeps the sound for something else, such as a call. */
    fun take(): Boolean {
        if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        if (!held) ContextCompat.registerReceiver(context, unplugged,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
        held = true
        return true
    }

    /** After a pause of the user or the end of the set. */
    fun release() {
        if (!held) return
        held = false
        audio.abandonAudioFocusRequest(request)
        context.unregisterReceiver(unplugged)
    }

    private fun stop() {
        pause()
        release()
    }

    companion object {
        val MUSIC: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    }
}
