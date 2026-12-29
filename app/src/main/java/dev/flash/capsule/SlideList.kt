package dev.flash.capsule

import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.ViewConfiguration
import android.view.animation.PathInterpolator
import android.widget.ListView
import kotlin.math.abs

class SlideList(context: Context, attrs: AttributeSet) : ListView(context, attrs) {
    var onSlide: (Int) -> Unit = {}
    var onDrop: (Int, Int) -> Unit = { _, _ -> }
    var onLongPress: ((Int) -> Unit)? = null
    var canDrag: () -> Boolean = { true }
    var onBlank: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val easeOut = PathInterpolator(0.2f, 0f, 0f, 1f)

    internal val ownsGesture get() = dragging || longPressed || swiping || longPressHandled
    private var dragging = false
    private var longPressed = false
    private var longPressHandled = false
    private var blank = false
    private var swiping = false
    private var swipePast = false
    private var x = 0f
    private var y = 0f
    private var lastY = 0f
    private var dragStartY = 0f
    private var draggedHeight = 0f
    private var hoverPos = -1
    private var row: View? = null
    private var pos = -1

    init {
        clipChildren = false
    }

    private var expandMotion: ValueAnimator? = null
    private var pending: ViewTreeObserver.OnPreDrawListener? = null

    private fun finishExpansion() {
        pending?.let { if (viewTreeObserver.isAlive) viewTreeObserver.removeOnPreDrawListener(it) }
        pending = null
        expandMotion?.end()
        expandMotion = null
    }


    /** Capture the tapped geometry before ListView rebinds, then offset siblings as a group. */
    fun prepareToggle(position: Int, opening: Boolean) {
        finishExpansion()
        if (!ValueAnimator.areAnimatorsEnabled()) return
        val old = getChildAt(position - firstVisiblePosition) as? PillRow ?: return
        val from = old.cardView as? MotionCard ?: return
        val contents = from.recordContents()
        val w = from.width
        val h = from.height
        val oldTop = old.top
        val oldHeight = old.height
        val radius = if (opening) h * .5f else PillRow.CARD_RADIUS * density
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            private var adjusted = false
            override fun onPreDraw(): Boolean {
                val slot = position - firstVisiblePosition
                val row = getChildAt(slot) as? PillRow
                if (!adjusted && opening && row != null && row.bottom > height - paddingBottom) {
                    adjusted = true
                    setSelectionFromTop(position, (height - paddingTop - paddingBottom - row.height).coerceAtLeast(0))
                    return false
                }
                viewTreeObserver.removeOnPreDrawListener(this)
                pending = null
                val body = row?.cardView as? MotionCard ?: return true
                val offset = oldTop - row.top
                val delta = oldHeight - row.height
                val rows = Array(childCount) { getChildAt(it) }
                val ear = if (row.childCount > 1) row.getChildAt(0) else null
                body.begin(w, h, radius, contents)
                fun render(t: Float) {
                    if (row.cardView !== body) return
                    body.progress(t)
                    ear?.alpha = t
                    for (i in rows.indices) {
                        rows[i].translationY = (offset + if (i > slot) delta else 0) * (1f - t)
                    }
                }
                render(0f)
                expandMotion = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = if (opening) MotionCard.OPEN else MotionCard.CLOSE
                    interpolator = MotionCard.curve
                    addUpdateListener { render(it.animatedFraction) }
                    addListener(object : android.animation.AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: android.animation.Animator) {
                            body.finishShape()
                            if (expandMotion === animation) expandMotion = null
                        }
                    })
                    start()
                }
                return true
            }
        }
        pending = listener
        viewTreeObserver.addOnPreDrawListener(listener)
    }

    fun startDrag() {
        val target = row ?: return
        if (pos < 0 || swiping) return
        if (!canDrag()) {
            longPressHandled = true
            val index = pos
            row = null
            target.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            onLongPress?.invoke(index) ?: onDrop(index, index)
            return
        }
        longPressed = true
        dragStartY = lastY
        hoverPos = pos
        target.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        target.animate().cancel()
        target.translationZ = 6f * density
        if (ValueAnimator.areAnimatorsEnabled()) {
            target.animate()
                .scaleX(1.018f)
                .scaleY(1.018f)
                .setDuration(105L)
                .setInterpolator(easeOut)
                .start()
        } else {
            target.scaleX = 1.018f
            target.scaleY = 1.018f
        }
    }

    private fun resolveDropPosition(touchY: Float): Int {
        if (childCount == 0) return -1
        var best = -1
        var bestDist = Float.MAX_VALUE
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val center = (child.top + child.bottom) * 0.5f
            val dist = abs(touchY - center)
            if (dist < bestDist) {
                bestDist = dist
                best = firstVisiblePosition + i
            }
        }
        return best
    }

    private fun updateSiblingDisplacements(fromPos: Int, targetHover: Int) {
        val animate = ValueAnimator.areAnimatorsEnabled()
        for (i in 0 until childCount) {
            val itemPos = firstVisiblePosition + i
            if (itemPos == fromPos) continue
            val child = getChildAt(i)
            val shift = when {
                fromPos < targetHover && itemPos in (fromPos + 1)..targetHover -> -draggedHeight
                fromPos > targetHover && itemPos in targetHover until fromPos -> draggedHeight
                else -> 0f
            }
            child.animate().cancel()
            if (animate) {
                child.animate()
                    .translationY(shift)
                    .setDuration(145L)
                    .setInterpolator(easeOut)
                    .start()
            } else {
                child.translationY = shift
            }
        }
    }

    private fun cancelChildTouch(e: MotionEvent) {
        val cancel = MotionEvent.obtain(e)
        cancel.action = MotionEvent.ACTION_CANCEL
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
    }

    private fun resetVisual(target: View) {
        target.animate().cancel()
        target.translationX = 0f
        target.translationY = 0f
        target.translationZ = 0f
        target.scaleX = 1f
        target.scaleY = 1f
        target.alpha = 1f
    }

    private fun resetAllVisuals() {
        for (i in 0 until childCount) {
            resetVisual(getChildAt(i))
        }
    }

    private fun settleVisual(target: View, durationMs: Long = 160L) {
        target.animate().cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            resetVisual(target)
            return
        }
        target.animate()
            .translationX(0f)
            .translationY(0f)
            .translationZ(0f)
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(durationMs)
            .setInterpolator(easeOut)
            .start()
    }

    private fun settleSiblings(skipPos: Int) {
        val animate = ValueAnimator.areAnimatorsEnabled()
        for (i in 0 until childCount) {
            if (firstVisiblePosition + i == skipPos) continue
            val child = getChildAt(i)
            child.animate().cancel()
            if (animate) {
                child.animate()
                    .translationY(0f)
                    .setDuration(145L)
                    .setInterpolator(easeOut)
                    .start()
            } else {
                child.translationY = 0f
            }
        }
    }

    private fun clampedDragY(target: View, rawDeltaY: Float): Float {
        if (childCount == 0) return rawDeltaY
        val pad = 20f * density
        val minTop = getChildAt(0).top - pad
        val maxBottom = getChildAt(childCount - 1).bottom + pad
        val minDelta = minTop - target.top
        val maxDelta = maxBottom - target.bottom
        return rawDeltaY.coerceIn(minOf(minDelta, 0f), maxOf(maxDelta, 0f))
    }

    override fun onDetachedFromWindow() {
        finishExpansion()
        resetAllVisuals()
        dragging = false
        longPressed = false
        swiping = false
        row = null
        pos = -1
        hoverPos = -1
        super.onDetachedFromWindow()
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        lastY = e.y
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            finishExpansion()
            resetAllVisuals()
            pos = pointToPosition(e.x.toInt(), e.y.toInt())
            row = if (pos >= 0) getChildAt(pos - firstVisiblePosition) else null
            blank = pos < 0 || (row as? PillRow)?.let { r ->
                (0 until r.childCount).none { i ->
                    val child = r.getChildAt(i)
                    e.x >= child.x && e.x <= child.x + child.width
                }
            } == true
            swiping = false
            swipePast = false
            dragging = false
            longPressed = false
            longPressHandled = false
            hoverPos = -1
            x = e.x
            y = e.y
            dragStartY = e.y
        }

        if (longPressHandled) {
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                longPressHandled = false
                cancelChildTouch(e)
            }
            return true
        }

        if (blank && e.actionMasked == MotionEvent.ACTION_UP &&
            abs(e.x - x) < slop && abs(e.y - y) < slop) onBlank?.invoke()

        val target = row ?: return super.dispatchTouchEvent(e)

        if (longPressed && !dragging) {
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.y - dragStartY) > slop * 1.1f) {
                        dragging = true
                        draggedHeight = (target.height + dividerHeight).toFloat()
                        hoverPos = pos
                        target.animate().cancel()
                        target.translationZ = 16f * density
                        if (ValueAnimator.areAnimatorsEnabled()) {
                            target.animate()
                                .scaleX(1.032f)
                                .scaleY(1.032f)
                                .alpha(0.94f)
                                .setDuration(100L)
                                .setInterpolator(easeOut)
                                .start()
                        } else {
                            target.scaleX = 1.032f
                            target.scaleY = 1.032f
                            target.alpha = 0.94f
                        }
                        target.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        target.translationY = clampedDragY(target, e.y - dragStartY)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                    longPressed = false
                    hoverPos = -1
                    settleVisual(target, 120L)
                    cancelChildTouch(e)
                    val index = pos
                    val sameRow = target === getChildAt(index - firstVisiblePosition)
                    row = null
                    if (e.actionMasked == MotionEvent.ACTION_UP && sameRow && index >= 0) {
                        onLongPress?.invoke(index) ?: onDrop(index, index)
                    }
                }
            }
            return true
        }

        if (dragging) {
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val deltaY = clampedDragY(target, e.y - dragStartY)
                    target.translationY = deltaY
                    val draggedCenter = (target.top + target.bottom) * 0.5f + deltaY
                    val nextHover = resolveDropPosition(draggedCenter)
                    if (nextHover >= 0 && nextHover != hoverPos) {
                        hoverPos = nextHover
                        target.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        updateSiblingDisplacements(pos, hoverPos)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                    val from = pos
                    val to = hoverPos.takeIf { it >= 0 } ?: resolveDropPosition(e.y)
                    val sameRow = target === getChildAt(from - firstVisiblePosition)
                    val shouldDrop = e.actionMasked == MotionEvent.ACTION_UP && sameRow && to >= 0 && to != from
                    dragging = false
                    longPressed = false
                    hoverPos = -1
                    row = null
                    cancelChildTouch(e)
                    if (shouldDrop) {
                        resetAllVisuals()
                        onDrop(from, to)
                    } else {
                        settleVisual(target, 165L)
                        settleSiblings(from)
                    }
                }
            }
            return true
        }

        val dx = e.x - x
        val dy = abs(e.y - y)
        if (!swiping && e.actionMasked == MotionEvent.ACTION_MOVE) {
            if (dy > slop && dy > abs(dx) || dx > slop) row = null
            else if (dx < -slop && -dx > 2 * dy) {
                swiping = true
                swipePast = false
                cancelChildTouch(e)
            }
        }
        if (!swiping) return super.dispatchTouchEvent(e)

        val threshold = (target.width * 0.26f).coerceIn(72f * density, 112f * density)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val raw = (-dx).coerceAtLeast(0f)
                val visual = if (raw <= threshold) raw else threshold + (raw - threshold) * 0.42f
                val progress = (raw / threshold).coerceIn(0f, 1f)
                target.translationX = -visual
                target.alpha = 1f - 0.38f * progress
                val s = 1f - 0.015f * progress
                target.scaleX = s
                target.scaleY = s
                val past = raw >= threshold
                if (past != swipePast) {
                    swipePast = past
                    if (past) target.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_DOWN -> {
                val accept = e.actionMasked == MotionEvent.ACTION_UP && -dx >= threshold &&
                    target === getChildAt(pos - firstVisiblePosition)
                swiping = false
                swipePast = false
                row = null
                if (accept) {
                    resetVisual(target)
                    onSlide(pos)
                } else {
                    settleVisual(target, 175L)
                }
            }
        }
        return true
    }
}
