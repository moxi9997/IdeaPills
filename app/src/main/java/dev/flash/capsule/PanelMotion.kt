package dev.flash.capsule

import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min

/**
 * Pure progress-driven motion mapping for the classic Smartisan-style side capsule panel.
 *
 * - `progress <= 0f`: all elements sit completely off-screen to the right with zero alpha.
 * - `0f < progress < 1f`: top-to-bottom staggered horizontal emergence (and exact reverse
 *   bottom-to-top tuck-away when progress decreases), staying strictly monotonic and finger-coupled.
 * - `progress == 1f`: exact identity transform and alpha on every view and list row.
 * - `progress > 1f` (tuned for `1.00f..1.035f`): restrained, C1-continuous elastic follow-through
 *   that keeps edge-docked chrome welded to the right bezel while floating pills breathe gently left.
 */
class PanelMotion(private val root: View) {
    private val density = root.resources.displayMetrics.density
    private val edgePadPx = 14f * density
    private val pillPadPx = 24f * density
    private val edgeDockThresholdPx = 2f * density
    private val overshootBasePx = 170f * density
    private val overshootCapPx = 14f * density
    private val minLeftMarginPx = 2f * density

    private var resolvedVisualLeft = 0f
    private var resolvedVisualRight = 0f

    fun render(progress: Float) {
        if (!progress.isFinite()) return
        if (progress == 1f) {
            reset()
            return
        }

        val rootW = resolveRootWidth()
        val group = root as? ViewGroup
        if (group == null) {
            applyView(root, slot = 0, progress = progress, rootW = rootW, parentOffsetX = 0f)
            return
        }

        var slot = 0
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child is AbsListView) {
                if (child.visibility != View.VISIBLE) continue
                val listOffsetX = child.left.toFloat()
                for (j in 0 until child.childCount) {
                    val row = child.getChildAt(j)
                    if (isAnimatable(row)) {
                        applyView(row, slot++, progress, rootW, listOffsetX)
                    }
                }
            } else if (isAnimatable(child)) {
                applyView(child, slot++, progress, rootW, 0f)
            }
        }
    }

    fun reset() {
        val group = root as? ViewGroup
        if (group == null) {
            restoreView(root)
            return
        }
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            restoreView(child)
            if (child is AbsListView) {
                for (j in 0 until child.childCount) {
                    restoreView(child.getChildAt(j))
                }
            }
        }
    }

    private fun resolveRootWidth(): Float {
        val w = root.width
        return if (w > 0) w.toFloat() else root.resources.displayMetrics.widthPixels.toFloat()
    }

    private fun isAnimatable(view: View): Boolean {
        return view.visibility == View.VISIBLE && (view.width > 0 || view.height > 0)
    }

    private fun applyView(
        view: View,
        slot: Int,
        progress: Float,
        rootW: Float,
        parentOffsetX: Float
    ) {
        resolveVisualBounds(view, rootW, parentOffsetX)
        val visualLeft = resolvedVisualLeft
        val visualRight = resolvedVisualRight
        val edgeDocked = (rootW - visualRight) <= edgeDockThresholdPx

        if (progress < 1f) {
            // Keep the entire pill shadow outside the window at the first opaque frame.
            val pill = view is PillRow
            val travel = max(0f, rootW - visualLeft) + (if (pill) pillPadPx else edgePadPx)
            val minScale = if (edgeDocked || pill) DOCKED_MIN_SCALE else FLOATING_MIN_SCALE
            val pivotLocalX = if (edgeDocked || pill) {
                view.width.toFloat()
            } else {
                (visualRight - (parentOffsetX + view.left)).coerceIn(0f, view.width.toFloat())
            }
            val pivotLocalY = view.height * 0.5f

            if (progress <= 0f) {
                applyTransform(view, pivotLocalX, pivotLocalY, travel, minScale, minScale, 0f)
                return
            }

            val wave = if (slot > 0) slot.toFloat() / (slot.toFloat() + STAGGER_KNEE) else 0f
            val start = wave * MAX_STAGGER_SPAN
            val span = 1f - start
            val rawU = (progress - start) / span
            if (rawU <= 0f) {
                applyTransform(view, pivotLocalX, pivotLocalY, travel, minScale, minScale, 0f)
                return
            }

            // Strictly monotonic responsive ease-out: f(u) = u + k*u*(1-u), keeping exit slope near 1.
            val k = BASE_CURVE - WAVE_CURVE * wave
            val eased = rawU + k * rawU * (1f - rawU)
            val scale = minScale + (1f - minScale) * eased
            // A translucent row needs a separate render target for its overlapping children.
            val alpha = if (pill || rawU >= ALPHA_RAMP_WINDOW) {
                1f
            } else {
                val alphaU = rawU / ALPHA_RAMP_WINDOW
                alphaU * (2f - alphaU)
            }

            applyTransform(view, pivotLocalX, pivotLocalY, travel * (1f - eased), scale, scale, alpha)
            return
        }

        // Light elastic overshoot for progress > 1f (tuned for 1.00f..1.035f).
        val wave = if (slot > 0) slot.toFloat() / (slot.toFloat() + STAGGER_KNEE) else 0f
        val start = wave * MAX_STAGGER_SPAN
        val span = 1f - start
        val k = BASE_CURVE - WAVE_CURVE * wave
        val overP = progress - 1f
        val exitSlope = (1f - k) / span

        if (edgeDocked) {
            // Keep flush-docked chrome locked to the right bezel; absorb inertia as a hair-thin stretch.
            val rawStretch = overP * exitSlope * DOCKED_OVERSHOOT_SCALE_FACTOR
            val dampedStretch = rawStretch / (1f + rawStretch / DOCKED_MAX_STRETCH)
            applyTransform(view, view.width.toFloat(), view.height * 0.5f, 0f, 1f + dampedStretch, 1f, 1f)
        } else {
            val rawShift = overshootBasePx * exitSlope * overP
            val maxSafeShift = min(overshootCapPx, max(1.5f * density, visualLeft - minLeftMarginPx))
            val dampedShift = rawShift / (1f + rawShift / maxSafeShift)
            val tx = -dampedShift
            if (view.translationX != tx) view.translationX = tx
            if (view.scaleX != 1f) view.scaleX = 1f
            if (view.scaleY != 1f) view.scaleY = 1f
            if (view.alpha != 1f) view.alpha = 1f
            if (view.isPivotSet) view.resetPivot()
        }
    }

    private fun applyTransform(
        view: View,
        pivotX: Float,
        pivotY: Float,
        translationX: Float,
        scaleX: Float,
        scaleY: Float,
        alpha: Float
    ) {
        val needPivot = !view.isPivotSet
        if (needPivot || view.pivotX != pivotX) view.pivotX = pivotX
        if (needPivot || view.pivotY != pivotY) view.pivotY = pivotY
        if (view.translationX != translationX) view.translationX = translationX
        if (view.scaleX != scaleX) view.scaleX = scaleX
        if (view.scaleY != scaleY) view.scaleY = scaleY
        if (view.alpha != alpha) view.alpha = alpha
    }

    private fun restoreView(view: View) {
        if (view.translationX != 0f) view.translationX = 0f
        if (view.scaleX != 1f) view.scaleX = 1f
        if (view.scaleY != 1f) view.scaleY = 1f
        if (view.alpha != 1f) view.alpha = 1f
        if (view.isPivotSet) view.resetPivot()
    }

    private fun resolveVisualBounds(view: View, rootW: Float, parentOffsetX: Float) {
        val baseLeft = parentOffsetX + view.left
        val baseRight = parentOffsetX + view.right
        if (view.background == null && view.width >= rootW * 0.85f) {
            if (view is ViewGroup && view.childCount > 0) {
                var minChildLeft = Float.POSITIVE_INFINITY
                var maxChildRight = Float.NEGATIVE_INFINITY
                for (i in 0 until view.childCount) {
                    val c = view.getChildAt(i)
                    if (c.visibility == View.VISIBLE && (c.width > 0 || c.height > 0)) {
                        val tx = c.translationX
                        val cLeft = c.left + tx
                        val cRight = c.right + tx
                        if (cLeft < minChildLeft) minChildLeft = cLeft
                        if (cRight > maxChildRight) maxChildRight = cRight
                    }
                }
                if (minChildLeft != Float.POSITIVE_INFINITY) {
                    resolvedVisualLeft = (baseLeft + minChildLeft).coerceIn(0f, rootW)
                    resolvedVisualRight = (baseLeft + maxChildRight).coerceIn(0f, rootW)
                    return
                }
            } else if (view is TextView) {
                val textLayout = view.layout
                var minLineLeft = Float.POSITIVE_INFINITY
                if (textLayout != null && textLayout.lineCount > 0) {
                    val lines = min(textLayout.lineCount, 4)
                    for (i in 0 until lines) {
                        val lineLeft = textLayout.getLineLeft(i)
                        if (lineLeft < minLineLeft) minLineLeft = lineLeft
                    }
                }
                resolvedVisualLeft = if (minLineLeft != Float.POSITIVE_INFINITY) {
                    (baseLeft + view.totalPaddingLeft + minLineLeft).coerceIn(0f, rootW)
                } else {
                    max(0f, rootW - min(rootW * 0.65f, 240f * density))
                }
                resolvedVisualRight = (baseRight - view.totalPaddingRight).coerceIn(0f, rootW)
                return
            }
        }
        resolvedVisualLeft = baseLeft.coerceIn(0f, rootW)
        resolvedVisualRight = baseRight.coerceIn(0f, rootW)
    }

    private companion object {
        const val MAX_STAGGER_SPAN = 0.18f
        const val STAGGER_KNEE = 4.5f
        const val BASE_CURVE = 0.12f
        const val WAVE_CURVE = 0.06f
        const val ALPHA_RAMP_WINDOW = 0.28f
        const val FLOATING_MIN_SCALE = 0.94f
        const val DOCKED_MIN_SCALE = 0.97f
        const val DOCKED_OVERSHOOT_SCALE_FACTOR = 0.24f
        const val DOCKED_MAX_STRETCH = 0.016f
    }
}
