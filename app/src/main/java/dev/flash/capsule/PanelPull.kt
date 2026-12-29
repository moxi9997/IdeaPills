package dev.flash.capsule

/** One pointer stream. Both the accessibility window and panel run on the main thread. */
internal class PanelPull(private val spanDp: Float) {
    var progress = 0f
        private set
    var result: Boolean? = null
        private set
    var listener: (() -> Unit)? = null

    fun move(distanceDp: Float, released: Boolean) {
        if (result != null) return
        val next = (distanceDp / spanDp).coerceIn(0f, 1f)
        if (!released && next == progress) return
        progress = next
        // Small hysteresis relative to EdgeGesture's 24dp activation threshold.
        if (released) result = distanceDp >= 18f
        listener?.invoke()
    }

    fun cancel() {
        if (result != null) return
        result = false
        listener?.invoke()
    }

    companion object {
        const val EXTRA = "panel_pull"
        private var next = 0L
        private var pending: PanelPull? = null

        // Only the most recent undelivered gesture is retained. No View or Context here.
        fun offer(pull: PanelPull): Long {
            pending = pull
            return ++next
        }

        fun take(token: Long): PanelPull? {
            if (token != next || token == 0L) return null
            return pending.also { pending = null }
        }
    }
}
