package dev.flash.capsule

import kotlin.math.abs

/** Distances are in dp, measured from the original pointer down in screen coordinates. */
class EdgeGesture {
    enum class Action { WAIT, OPEN, DRAG, IGNORE }
    private var action = Action.WAIT

    fun begin() { action = Action.WAIT }

    fun move(dx: Float, dy: Float): Action {
        if (action != Action.WAIT) return action
        if (abs(dy) >= 10f && abs(dy) > abs(dx)) action = Action.DRAG
        else if (dx <= -24f && -dx > abs(dy)) {
            action = Action.IGNORE
            return Action.OPEN
        } else if (dx > 10f) action = Action.IGNORE
        return action
    }

    fun release(dx: Float, dy: Float): Action {
        val result = move(dx, dy)
        action = Action.IGNORE
        return if (result == Action.WAIT && abs(dx) < 10f && abs(dy) < 10f)
            Action.OPEN else result
    }
}
