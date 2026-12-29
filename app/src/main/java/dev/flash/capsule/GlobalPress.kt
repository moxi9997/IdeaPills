package dev.flash.capsule

/** The physical down time identifies a press; stale timers must not start a new session. */
class GlobalPress {
    companion object {
        // Android can hold volume keys briefly while checking system key combinations.
        // Keep a grace period for queued key-up events, even with stale timestamps.
        fun remainingMs(threshold: Int, elapsedMs: Long): Long {
            val hold = threshold.coerceIn(250, 800).toLong()
            return (hold - elapsedMs.coerceIn(0L, 150L)).coerceAtLeast(150L)
        }
    }
    enum class Result { PASS, ARM, CONSUME, RAISE, OPEN, SAVE, DISCARD }
    private var token: Long? = null
    private var ended: Long? = null
    private var fired = false

    fun down(id: Long, repeat: Boolean, eligible: Boolean): Result {
        if (ended == id && repeat) return Result.CONSUME
        if (token != null) return Result.CONSUME
        if (repeat || !eligible) return Result.PASS
        ended = null
        token = id
        fired = false
        return Result.ARM
    }

    fun fire(id: Long, eligible: Boolean): Result {
        if (token != id || fired) return Result.CONSUME
        if (!eligible) {
            reset()
            return Result.DISCARD
        }
        fired = true
        return Result.OPEN
    }

    fun active(id: Long) = token == id && fired

    fun up(id: Long, canceled: Boolean): Result {
        if (ended == id) {
            ended = null
            return Result.CONSUME
        }
        if (token == null) return Result.PASS
        if (token != id) return Result.CONSUME
        token = null
        return when {
            canceled -> Result.DISCARD
            fired -> Result.SAVE
            else -> Result.RAISE
        }
    }

    // A button in the window can stop capture while the physical key is still held.
    fun windowClosed() {
        ended = token
        token = null
        fired = false
    }

    fun reset() { token = null; ended = null; fired = false }
}
