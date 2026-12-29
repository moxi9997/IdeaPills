package dev.flash.capsule

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.Button

/** Quick mode and accessibility clicks toggle. Normal touch is push-to-talk. */
class RecordButton(context: Context, attrs: AttributeSet) : Button(context, attrs) {
    var toggleMode = false
    var begin: () -> Unit = {}
    var move: (Boolean) -> Unit = {}
    var finish: (Boolean) -> Unit = {}
    private var pointer = -1

    private var releasing = false

    override fun performClick(): Boolean {
        if (!releasing) return super.performClick()
        finish(false)
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (toggleMode) return super.onTouchEvent(event)
        val above = event.y < -40 * resources.displayMetrics.density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointer = event.getPointerId(0)
                begin()
            }
            MotionEvent.ACTION_MOVE -> if (pointer >= 0) move(above)
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                pointer = -1
                finish(true)
            }
            MotionEvent.ACTION_UP -> {
                if (pointer == event.getPointerId(0)) {
                    if (above) finish(true) else {
                        releasing = true
                        try { performClick() } finally { releasing = false }
                    }
                }
                pointer = -1
            }
        }
        return true
    }
}
