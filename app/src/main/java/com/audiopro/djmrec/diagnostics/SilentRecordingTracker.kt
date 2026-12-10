package com.audiopro.djmrec.diagnostics

/** Flags a saved recording whose health checks heard only silence while it was recording. */
internal class SilentRecordingTracker {
    private var state = ""
    private var audibleChecks = 0
    private var silentChecks = 0

    fun onState(next: String) {
        if (next == "Recording" && state != "Paused") {
            audibleChecks = 0
            silentChecks = 0
        }
        state = next
    }

    fun onHealth(level: String) {
        if (state != "Recording") return
        if (level == "GOOD") audibleChecks++ else if (level == "SILENCE") silentChecks++
    }

    /** True at most once per recording. Battery or heat warnings mask silence, so they count as neither. */
    fun onSaved(): Boolean = (silentChecks > 0 && audibleChecks == 0).also {
        audibleChecks = 0
        silentChecks = 0
    }
}
