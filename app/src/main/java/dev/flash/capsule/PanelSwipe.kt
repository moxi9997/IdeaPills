package dev.flash.capsule

import kotlin.math.abs

/** Physical right swipe. First decisive motion locks the axis for the entire pointer stream. */
class PanelSwipe {
    var tracking = false
        private set
    private var waiting = false
    fun begin() { waiting = true; tracking = false }
    fun cancel() { waiting = false; tracking = false }
    fun move(dx: Float, dy: Float, blocked: Boolean): Boolean {
        if (waiting && (blocked || abs(dx) >= 10f || abs(dy) >= 10f)) {
            waiting = false
            tracking = !blocked && dx > 0 && dx > abs(dy) * 1.6f
        }
        return tracking
    }
    fun progress(distanceDp: Float) = (1f - (distanceDp - 10f) / 205f).coerceIn(0f, 1f)
    fun release(distanceDp: Float): Boolean {
        val close = tracking && distanceDp >= 68f
        cancel()
        return close
    }
}
