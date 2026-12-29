package dev.flash.capsule

/** Tracks only the volume-up gesture that this screen accepted. */
class HoldKey {
    enum class Action { PASS, CONSUME, START, SAVE, CANCEL }
    var pressed = false
        private set

    fun down(enabled: Boolean, repeat: Boolean, busy: Boolean): Action {
        if (pressed) return Action.CONSUME
        if (!enabled || repeat) return Action.PASS
        pressed = true
        ownsRecording = !busy
        return if (ownsRecording) Action.START else Action.CONSUME
    }

    private var ownsRecording = false
    fun up(cancelled: Boolean): Action {
        if (!pressed) return Action.PASS
        pressed = false
        if (!ownsRecording) return Action.CONSUME
        ownsRecording = false
        return if (cancelled) Action.CANCEL else Action.SAVE
    }
}
