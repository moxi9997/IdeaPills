package dev.flash.capsule

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.RenderNode
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import kotlin.math.roundToInt

/** Animate the shell in local coordinates. The text and icons retain their measured size. */
internal class MotionCard(context: Context) : LinearLayout(context) {
    companion object {
        val curve = PathInterpolator(.21f, .25f, .14f, 1f)
        const val OPEN = 240L
        const val CLOSE = 190L
        private val outline = object : ViewOutlineProvider() {
            override fun getOutline(view: View, out: Outline) {
                (view as MotionCard).shell?.getOutline(out)
            }
        }
    }

    private var shell: GradientDrawable? = null
    private var otherW = 0
    private var otherH = 0
    private var otherRadius = 0f
    private var radius = 0f

    private var outgoing: RenderNode? = null

    // Record only the content, before ListView detaches it. No screenshot or bitmap cache.
    fun recordContents(): RenderNode? {
        if (!isHardwareAccelerated || width == 0 || height == 0) return null
        val node = RenderNode("Capsule content")
        node.setPosition(0, 0, width, height)
        val canvas = node.beginRecording()
        try {
            // A ListView rebind discards child display lists. Record the direct
            // text draws themselves so the outgoing caption survives detachment.
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility != VISIBLE) continue
                val saved = canvas.save()
                canvas.translate(child.x, child.y)
                child.draw(canvas)
                canvas.restoreToCount(saved)
            }
        } finally {
            node.endRecording()
        }
        return node
    }

    fun begin(w: Int, h: Int, fromRadius: Float, previous: RenderNode?) {
        outgoing = previous
        val surface = background as? GradientDrawable ?: return
        otherW = w
        otherH = h
        otherRadius = fromRadius
        radius = surface.cornerRadius.coerceAtMost(height * .5f)
        shell = surface.constantState?.newDrawable()?.mutate() as? GradientDrawable ?: return
        outlineProvider = outline
        progress(0f)
    }

    fun progress(t: Float) {
        val shape = shell ?: return
        val w = (otherW + (width - otherW) * t).roundToInt()
        val h = (otherH + (height - otherH) * t).roundToInt()
        shape.setBounds(width - w, 0, width, h)
        shape.cornerRadius = otherRadius + (radius - otherRadius) * t
        outgoing?.alpha = (1f - t / .46f).coerceIn(0f, 1f)
        val rise = resources.displayMetrics.density * 5f
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val delay = (if (outgoing == null) 0f else .20f) + .20f * child.top / height.coerceAtLeast(1)
            val opacity = ((t - delay) / (1f - delay)).coerceIn(0f, 1f)
            child.alpha = opacity
            child.translationY = (1f - opacity) * rise
        }
        invalidateOutline()
        invalidate()
    }

    override fun draw(canvas: Canvas) {
        val shape = shell ?: return super.draw(canvas)
        shape.draw(canvas)
        val prior = outgoing
        if (prior != null && canvas.isHardwareAccelerated && prior.alpha > 0f) {
            val save = canvas.save()
            canvas.translate((width - otherW).toFloat(), 0f)
            canvas.drawRenderNode(prior)
            canvas.restoreToCount(save)
        }
        dispatchDraw(canvas)
    }

    fun finishShape() {
        outgoing = null
        if (shell == null) return
        shell = null
        outlineProvider = ViewOutlineProvider.BACKGROUND
        for (i in 0 until childCount) {
            getChildAt(i).alpha = 1f
            getChildAt(i).translationY = 0f
        }
        invalidateOutline()
        invalidate()
    }
}
