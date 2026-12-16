package com.audiopro.djmrec

import android.app.Application
import android.content.res.Configuration
import com.audiopro.djmrec.diagnostics.RemoteDiagnostics
import kotlinx.coroutines.*
import com.audiopro.djmrec.storage.RecordingOutputManager
import com.audiopro.djmrec.usb.UsbAudioManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Owns app-wide singletons. [UsbAudioManager] must observe attach/detach for the whole app
 * lifetime (not just while an Activity is visible), since a mixer could be plugged in while
 * the app is backgrounded and the user expects the notification/UI to reflect it immediately
 * when they return.
 */
class DjmRecApplication : Application() {
    val youtubeCoordinator = com.audiopro.djmrec.streaming.YouTubeBroadcastCoordinator()
    val sessionEvents = com.audiopro.djmrec.audio.SessionEvents()
    /** Pro DJ Link now-playing; idle until the user connects it in Settings. */
    val djLink by lazy { com.audiopro.djmrec.prolink.ProLinkClient(this) }

    lateinit var usbAudioManager: UsbAudioManager
        private set

    private val _recoveryNotice = MutableStateFlow<String?>(null)
    val recoveryNotice: StateFlow<String?> = _recoveryNotice.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        AppLanguage.applyToProcess(this)
        RemoteDiagnostics.start(this)
        val recovery = RecordingOutputManager.recoverInterrupted(this)
        if (recovery.hasWork) _recoveryNotice.value = recovery.text(this)
        // A crash mid-video leaves the open MP4 segment without its index; earlier parts are saved.
        // A crash mid-join leaves a half-written joined file; all its parts are still saved.
        val video = com.audiopro.djmrec.storage.VideoOutputManager
        val interrupted = video.removeInterrupted(this)
        val notices = listOfNotNull(
            R.string.recovery_video_part_lost.takeIf { interrupted.any(video::isSegment) },
            R.string.recovery_video_join_interrupted.takeIf { interrupted.any { !video.isSegment(it) } }
        ).map(::getString)
        if (notices.isNotEmpty()) {
            _recoveryNotice.value = (listOfNotNull(_recoveryNotice.value) + notices).joinToString(" ")
        }
        usbAudioManager = UsbAudioManager(this)
        usbAudioManager.start()
        val diagnosticsScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        diagnosticsScope.launch { usbAudioManager.deviceState.collect { RemoteDiagnostics.device(it) } }
        diagnosticsScope.launch { sessionEvents.lastSaved.collect { saved ->
            saved?.let { RemoteDiagnostics.event("RecordingSaved", "Published successfully; duration_ms=${it.durationMillis}") }
        } }
        if (recovery.hasWork) RemoteDiagnostics.event("Recovery", recovery.text(AppLanguage.english(this)))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppLanguage.applyToProcess(this)
    }

    fun dismissRecoveryNotice() {
        _recoveryNotice.value = null
    }
}
