package dev.flash.capsule

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.util.AttributeSet
import android.widget.Button
import kotlin.math.roundToInt

class PanelTool(context: Context, attrs: AttributeSet) : Button(context, attrs) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xF5FFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val divider = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x1AFFFFFF
    }
    private val path = Path()

    init {
        val d = resources.displayMetrics.density
        val inset = (4f * d).roundToInt()
        val mask = InsetDrawable(
            GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 20f * d
            },
            inset
        )
        background = RippleDrawable(ColorStateList.valueOf(0x2CFFFFFF), null, mask)
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        if (id != R.id.active) {
            divider.strokeWidth = (0.75f * d).coerceAtLeast(1f)
            val x = divider.strokeWidth / 2f
            canvas.drawLine(x, height * 0.30f, x, height * 0.70f, divider)
        }
        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(d, d)
        ink.strokeWidth = 1.75f
        when (id) {
            R.id.active -> {
                canvas.drawCircle(0f, 0f, 4.4f, ink)
                repeat(8) {
                    canvas.drawLine(0f, -5.3f, 0f, -6.75f, ink)
                    canvas.rotate(45f)
                }
            }
            R.id.archive -> {
                if (!isSelected) {
                    canvas.drawLine(0f, -6.2f, 0f, 6.2f, ink)
                }
                repeat(2) {
                    if (isSelected) {
                        canvas.drawLine(0f, -7.0f, 0f, -2.5f, ink)
                        path.reset()
                        path.moveTo(-3.2f, -5.3f)
                        path.lineTo(0f, -2.1f)
                        path.lineTo(3.2f, -5.3f)
                    } else {
                        path.reset()
                        path.moveTo(-3.2f, -3.8f)
                        path.lineTo(0f, -7.0f)
                        path.lineTo(3.2f, -3.8f)
                    }
                    canvas.drawPath(path, ink)
                    canvas.rotate(180f)
                }
            }
            R.id.write -> {
                canvas.drawCircle(0f, 0f, 6.9f, ink)
                canvas.drawLine(0f, -3.0f, 0f, 3.0f, ink)
                canvas.drawLine(-3.0f, 0f, 3.0f, 0f, ink)
            }
            else -> {
                path.reset()
                path.moveTo(-2.3f, -5.6f)
                path.lineTo(3.1f, 0f)
                path.lineTo(-2.3f, 5.6f)
                canvas.drawPath(path, ink)
            }
        }
        canvas.restore()
    }
}
