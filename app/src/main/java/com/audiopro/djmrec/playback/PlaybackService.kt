package com.audiopro.djmrec.playback

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.audiopro.djmrec.MainActivity
import com.audiopro.djmrec.R
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Keeps [SetPlayback] going with the app out of sight, with its controls on the lock screen and in the notifications. */
class PlaybackService : LifecycleService() {
    private lateinit var session: MediaSession
    private var foreground = false

    override fun onCreate() {
        super.onCreate()
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManager.IMPORTANCE_LOW)
                .setName(getString(R.string.main_nav_recordings)).setShowBadge(false).build())
        session = MediaSession(this, "DJM Rec").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = SetPlayback.play()
                override fun onPause() = SetPlayback.pause()
                override fun onStop() = SetPlayback.close()
                override fun onSeekTo(pos: Long) = SetPlayback.seekTo(pos)
                override fun onCustomAction(action: String, extras: Bundle?) = SetPlayback.close()
            })
            isActive = true
        }
        lifecycleScope.launch {
            combine(SetPlayback.state, SetPlayback.seeks) { playing, _ -> playing }.collect { playing ->
                if (playing == null) stopSelf() else show(playing)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_TOGGLE -> if (SetPlayback.state.value?.playing == true) SetPlayback.pause() else SetPlayback.play()
            ACTION_CLOSE -> SetPlayback.close()
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) = SetPlayback.close()

    override fun onDestroy() {
        session.release()
        super.onDestroy()
    }

    private fun show(playing: SetPlayback.Playing) {
        val title = playing.recording.label(this)
        session.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, playing.durationMillis).build())
        val close = getString(R.string.library_close_player)
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP)
            // Android 13 and later take the buttons from here, older versions from the notification.
            .addCustomAction(ACTION_CLOSE, close, CLOSE_ICON)
            .setState(when {
                playing.playing -> PlaybackState.STATE_PLAYING
                playing.ready -> PlaybackState.STATE_PAUSED
                else -> PlaybackState.STATE_BUFFERING
            }, SetPlayback.positionMillis, if (playing.playing) 1f else 0f).build())
        val toggle = if (playing.playing) action(android.R.drawable.ic_media_pause, getString(R.string.library_pause_playback), ACTION_TOGGLE)
            else action(android.R.drawable.ic_media_play, getString(R.string.library_play_recording), ACTION_TOGGLE)
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1))
            .addAction(toggle)
            .addAction(action(CLOSE_ICON, close, ACTION_CLOSE))
            .build()
        if (!foreground) foreground = runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        }.onFailure { Log.w("PlaybackService", "Not allowed in the foreground", it) }.isSuccess
        else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
    }

    private fun action(icon: Int, title: String, action: String) = Notification.Action.Builder(Icon.createWithResource(this, icon), title,
        PendingIntent.getService(this, action.hashCode(), Intent(this, PlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()

    private companion object {
        const val CHANNEL_ID = "playback"
        const val NOTIFICATION_ID = 1002
        const val ACTION_TOGGLE = "com.audiopro.djmrec.playback.TOGGLE"
        const val ACTION_CLOSE = "com.audiopro.djmrec.playback.CLOSE"
        const val CLOSE_ICON = android.R.drawable.ic_menu_close_clear_cancel
    }
}
