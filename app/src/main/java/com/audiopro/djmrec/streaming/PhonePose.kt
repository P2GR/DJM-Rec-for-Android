package com.audiopro.djmrec.streaming

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.OrientationEventListener
import kotlin.math.abs

/**
 * How the phone is held ([phoneTurn], from its motion sensor) and how its screen is turned ([screenTurn]), both in
 * degrees clockwise from the phone's natural side. They differ with rotation lock on, and on the lock and home screens.
 */
data class PhonePose(val phoneTurn: Int, val screenTurn: Int, val naturalPortrait: Boolean) {
    /** The camera sees an upright picture: taller than wide. */
    val portrait: Boolean get() = isPortrait(phoneTurn)
    val screenPortrait: Boolean get() = isPortrait(screenTurn)

    /** Turns the viewers' picture back to how it belongs on this screen. */
    val previewRotation: Int get() = (screenTurn - phoneTurn + 360) % 360

    private fun isPortrait(turn: Int) = naturalPortrait == (turn % 180 == 0)
}

/** The side the phone is on at [degrees] clockwise, or [current] while it lies flat (-1) or hangs between two sides. */
internal fun phoneTurn(degrees: Int, current: Int): Int {
    if (degrees < 0) return current
    val side = (degrees + 45) / 90 * 90
    return if (abs(degrees - side) <= CLEARLY_TURNED) side % 360 else current
}

/** 15 degrees past the diagonal, so a phone mounted askew does not flip back and forth. */
private const val CLEARLY_TURNED = 30
/** Longer than a knock or a hand reaching for the phone. */
private const val SETTLE_MS = 600L

/** Reports the [PhonePose] on the main thread each time the phone or its screen is turned, until [disable]. */
class PhonePoseSensor(context: Context, private val onPose: (PhonePose) -> Unit) : OrientationEventListener(context),
    DisplayManager.DisplayListener {
    private val displays = context.getSystemService(DisplayManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var turn = screenTurn()
    private var sensed = false

    /** The pose so far: that of the screen until the sensor has spoken. */
    @Volatile
    var pose = poseAt(turn)
        private set

    override fun enable() {
        super.enable()
        displays.registerDisplayListener(this, handler)
    }

    override fun disable() {
        super.disable()
        displays.unregisterDisplayListener(this)
        handler.removeCallbacksAndMessages(null)
    }

    override fun onOrientationChanged(degrees: Int) {
        val settle = if (sensed) SETTLE_MS else 0 // the first reading only corrects the guess from the screen
        sensed = true
        val next = phoneTurn(degrees, turn)
        if (next == turn) return
        turn = next
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ report(next) }, settle)
    }

    override fun onDisplayChanged(displayId: Int) = report(pose.phoneTurn)
    override fun onDisplayAdded(displayId: Int) = Unit
    override fun onDisplayRemoved(displayId: Int) = Unit

    private fun report(phoneTurn: Int) {
        val next = poseAt(phoneTurn)
        if (next == pose) return
        pose = next
        onPose(next)
    }

    private fun screenTurn(): Int = (360 - displays.getDisplay(Display.DEFAULT_DISPLAY).rotation * 90) % 360

    private fun poseAt(turn: Int): PhonePose {
        val mode = displays.getDisplay(Display.DEFAULT_DISPLAY).mode // its sizes are those of the natural side
        return PhonePose(turn, screenTurn(), mode.physicalWidth < mode.physicalHeight)
    }
}
