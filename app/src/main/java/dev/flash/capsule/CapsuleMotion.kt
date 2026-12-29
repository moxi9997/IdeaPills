package dev.flash.capsule

object CapsuleMotion {
    fun width(start: Int, limit: Int, elapsed: Long): Int {
        val first = minOf(start, limit)
        val t = elapsed.coerceIn(0L, 4200L) / 4200f
        return first + ((limit-first) * (1f-(1f-t)*(1f-t))).toInt()
    }

    fun remaining(pending: Boolean, interacting: Boolean): Long? = when {
        interacting -> null
        pending -> 6500L
        else -> 3200L
    }
}
