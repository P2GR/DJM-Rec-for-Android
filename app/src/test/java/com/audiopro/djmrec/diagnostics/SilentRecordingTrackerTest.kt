package com.audiopro.djmrec.diagnostics

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SilentRecordingTrackerTest {
    @Test
    fun flagsARecordingThatOnlyEverHeardSilenceOnce() {
        val tracker = SilentRecordingTracker()
        tracker.onState("Monitoring")
        tracker.onHealth("GOOD") // Monitoring audio does not count for the recording.
        tracker.onState("Recording")
        tracker.onHealth("SILENCE")
        tracker.onHealth("SILENCE")
        tracker.onState("Idle")
        assertTrue(tracker.onSaved())
        assertFalse(tracker.onSaved())
    }

    @Test
    fun keepsQuietIntrosAndPausesFromFlaggingARealRecording() {
        val tracker = SilentRecordingTracker()
        tracker.onState("Recording")
        tracker.onHealth("SILENCE")
        tracker.onState("Paused")
        tracker.onHealth("SILENCE")
        tracker.onState("Recording")
        tracker.onHealth("GOOD")
        assertFalse(tracker.onSaved())
    }

    @Test
    fun ignoresRecordingsWhereOtherWarningsMaskedTheSignalCheck() {
        val tracker = SilentRecordingTracker()
        tracker.onState("Recording")
        tracker.onHealth("LOW_BATTERY")
        assertFalse(tracker.onSaved())
    }
}
