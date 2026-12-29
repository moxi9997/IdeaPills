package dev.flash.capsule

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.os.Build
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.view.View
import android.view.ViewTreeObserver

/** Animate transforms only. Layout can change independently as the IME reports its final insets. */
internal class EditorMotion(
    private val panel: View,
    private val source: View?,
    private val card: MotionCard,
    private val restored: Boolean
) : ViewTreeObserver.OnPreDrawListener {
    private val ease = MotionCard.curve
    private val start = IntArray(2)
    private val location = IntArray(2)
    var targetTop = 0
    private var lastTop: Int? = null
    private var slide: ObjectAnimator? = null
    private var closing = false
    private var imeMoving = false
    private val fromRow = source != null && source.width > 0 && source.height > 0
    private val width = source?.width ?: 0
    private val height = source?.height ?: 0
    private val sourceRadius = ((source?.background as? android.graphics.drawable.GradientDrawable)
        ?.cornerRadius ?: 0f).coerceAtMost(height * .5f)
    private var fraction = 0f

    init {
        source?.getLocationOnScreen(start)
        card.viewTreeObserver.addOnPreDrawListener(this)
        followKeyboard()
    }

    private fun followKeyboard() {
        if (Build.VERSION.SDK_INT < 30) return
        // Layout receives the final IME size before animation starts. Interpolate from
        // the currently rendered position, including an interrupted entry or reversal.
        val parent = card.parent as View
        parent.setWindowInsetsAnimationCallback(object : WindowInsetsAnimation.Callback(DISPATCH_MODE_STOP) {
            private var current: WindowInsetsAnimation? = null
            private var origin = 0f

            override fun onPrepare(animation: WindowInsetsAnimation) {
                if (closing || animation.typeMask and WindowInsets.Type.ime() == 0) return
                slide?.cancel()
                current = animation
                imeMoving = true
                parent.getLocationOnScreen(location)
                origin = if (lastTop == null && fromRow) (start[1] - location[1] - card.top).toFloat() else card.translationY
            }

            override fun onProgress(insets: WindowInsets, runningAnimations: MutableList<WindowInsetsAnimation>): WindowInsets {
                val animation = current ?: return insets
                if (!closing && lastTop != null) {
                    val t = animation.interpolatedFraction.coerceIn(0f, 1f)
                    val y = origin + (targetTop - origin) * t
                    val bottom = parent.height - insets.getInsets(WindowInsets.Type.ime()).bottom
                    val limit = (bottom - card.top - card.height - 8 * card.resources.displayMetrics.density)
                    card.translationY = y.coerceAtMost(limit.coerceAtLeast(0f))
                }
                return insets
            }

            override fun onEnd(animation: WindowInsetsAnimation) {
                if (animation !== current) return
                current = null
                imeMoving = false
                if (!closing) card.translationY = targetTop.toFloat()
            }
        })
    }

    override fun onPreDraw(): Boolean {
        if (closing || card.isLayoutRequested || card.width == 0 || card.height == 0) return true
        // Use the parent's coordinates, independent of our own animated transforms.
        (card.parent as View).getLocationOnScreen(location)
        val base = location[1] + card.top
        val top = base + targetTop
        val previous = lastTop
        lastTop = top
        card.pivotX = card.width.toFloat()
        card.pivotY = 0f
        val animate = ValueAnimator.areAnimatorsEnabled()
        if (previous == null) {
            if (!animate || restored) {
                card.translationY = targetTop.toFloat()
                fraction = 1f
                panel.alpha = 0f
                return true
            }
            if (fromRow) {
                source?.alpha = 0f
                card.begin(width, height, sourceRadius, (source as? MotionCard)?.recordContents())
            } else card.alpha = 0f
            card.animate().setUpdateListener {
                fraction = it.animatedFraction
                panel.alpha = 1f - fraction
                if (fromRow) card.progress(fraction)
            }.alpha(1f).setDuration(MotionCard.OPEN).setInterpolator(ease)
                .withEndAction { card.finishShape() }.start()
        }
        if (previous != top) {
            slide?.cancel()
            if (previous == null) card.translationY = if (fromRow) (start[1] - base).toFloat() else targetTop.toFloat()
            if (imeMoving) return true
            if (!animate) card.translationY = targetTop.toFloat()
            else if (card.translationY != targetTop.toFloat()) {
                slide = ObjectAnimator.ofFloat(card, View.TRANSLATION_Y, targetTop.toFloat()).apply {
                    duration = MotionCard.OPEN
                    interpolator = ease
                    start()
                }
            }
        }
        return true
    }

    fun close(done: () -> Unit) {
        if (closing) return
        closing = true
        if (lastTop == null || !ValueAnimator.areAnimatorsEnabled() || !card.isAttachedToWindow) {
            done()
            return
        }
        slide?.cancel()
        card.animate().cancel()
        val returnToRow = fromRow && source?.isAttachedToWindow == true
        val target = card.animate().setInterpolator(ease).setDuration(MotionCard.CLOSE)
        val initial = fraction
        if (returnToRow) {
            source?.alpha = 0f
            card.begin(width, height, sourceRadius, (source as? MotionCard)?.recordContents())
            card.progress(initial)
            target.translationY((start[1] - lastTop!! + targetTop).toFloat())
        } else target.alpha(0f)
        target.setUpdateListener {
            val remaining = initial * (1f - it.animatedFraction)
            panel.alpha = 1f - remaining
            if (returnToRow) card.progress(remaining)
        }
        target.withEndAction {
            source?.alpha = 1f
            done()
        }.start()
    }

    fun reset() {
        closing = true
        if (card.viewTreeObserver.isAlive) card.viewTreeObserver.removeOnPreDrawListener(this)
        slide?.cancel()
        card.animate().cancel()
        card.animate().setUpdateListener(null)
        card.finishShape()
        source?.alpha = 1f
        panel.alpha = 1f
    }
}
