package dev.flash.capsule

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.*
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator

/** The edge window retains touch ownership while this short-lived activity draws the queue. */
class PanelActivity : MainActivity() {
    private val swipe = PanelSwipe()
    private var originX = 0f
    private var originY = 0f
    private var touchDensity = 1f
    private lateinit var motion: PanelMotion
    private var pull: PanelPull? = null
    private var animator: ValueAnimator? = null
    private var progress = 0f
    private var ownsEdge = false
    private var closing = false
    private var ready = false

    override fun onStart() {
        super.onStart()
        ownsEdge = true
        showHome(false)
        VolumeService.panelVisible = true
        VolumeService.connected?.refreshEdge()
    }

    private fun detachPull() {
        pull?.listener = null
        pull = null
    }

    private fun stopMotion() {
        animator?.removeAllListeners()
        animator?.cancel()
        animator = null
    }

    override fun onStop() {
        swipe.cancel()
        detachPull()
        stopMotion()
        if (!closing) motion.reset()
        progress = 1f
        restoreEdge()
        if (closing && !isFinishing) super.finish()
        super.onStop()
    }

    // onStop can lag behind a translucent task transition. Restore the handle at
    // the last visible frame, and do not disturb a newer panel during late teardown.
    private fun restoreEdge() {
        if (!ownsEdge) return
        ownsEdge = false
        showHome(true)
        VolumeService.panelVisible = false
        VolumeService.connected?.refreshEdge()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val metrics = resources.displayMetrics
        window.setGravity(Gravity.END)
        window.setLayout(minOf((metrics.widthPixels * 0.84f).toInt(), (420 * metrics.density).toInt()),
            WindowManager.LayoutParams.MATCH_PARENT)
        setFinishOnTouchOutside(true)
        val root = findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        motion = PanelMotion(root)
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT
            ) { finish() }
        }
        if (state != null) {
            ready = true
            progress = 1f
            return
        }
        prepare(root, intent)
    }

    // singleTask can bring an existing panel back after Home, bypassing onCreate.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (closing || isFinishing) return
        setIntent(intent)
        stopMotion()
        detachPull()
        prepare(findViewById<ViewGroup>(android.R.id.content).getChildAt(0), intent)
    }

    private fun prepare(root: View, intent: Intent) {
        ready = false
        progress = 0f
        pull = PanelPull.take(intent.getLongExtra(PanelPull.EXTRA, 0L))
        root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                ready = true
                if (!isFinishing && !closing) {
                    pull?.listener = ::follow
                    follow()
                }
                return true
            }
        })
    }

    private fun follow() {
        val session = pull
        if (session != null) {
            progress = session.progress
            motion.render(progress)
            if (session.result == null) return
            detachPull()
            if (session.result == false) {
                finish()
                return
            }
        }
        // A tap has no drag preview. Draw visible chrome on the first submitted frame.
        if (session == null) {
            progress = .22f
            motion.render(progress)
        }
        settle(true)
    }

    private fun settle(open: Boolean) {
        stopMotion()
        val target = if (open) 1f else 0f
        val distance = kotlin.math.abs(target - progress)
        if (distance < .005f || !ValueAnimator.areAnimatorsEnabled()) {
            complete(open)
            return
        }
        val animation = ValueAnimator.ofFloat(progress, target)
        animator = animation
        animation.duration = if (open) (112 + 114 * distance).toLong() else (70 + 90 * distance).toLong()
        animation.interpolator = if (open) OvershootInterpolator(1.01f) else AccelerateInterpolator(.85f)
        animation.addUpdateListener {
            progress = it.animatedValue as Float
            motion.render(progress)
        }
        animation.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                animator = null
                complete(open)
            }
        })
        animation.start()
    }

    private fun complete(open: Boolean) {
        if (open) {
            progress = 1f
            motion.reset()
        } else {
            motion.render(0f)
            super.finish()
            restoreEdge()
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (closing || pull != null) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (animator != null) {
                    stopMotion()
                    complete(true)
                }
                originX = event.rawX
                originY = event.rawY
                touchDensity = resources.displayMetrics.density
                swipe.begin()
            }
            MotionEvent.ACTION_MOVE -> {
                val already = swipe.tracking
                val dx = (event.rawX - originX) / touchDensity
                if (swipe.move(dx, (event.rawY - originY) / touchDensity,
                        VolumeService.busy || findViewById<SlideList>(R.id.list).ownsGesture)) {
                    if (!already) {
                        val cancel = MotionEvent.obtain(event)
                        cancel.action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                    }
                    progress = swipe.progress(dx)
                    motion.render(progress)
                    return true
                }
            }
            MotionEvent.ACTION_UP -> if (swipe.tracking) {
                if (swipe.release((event.rawX - originX) / touchDensity)) finish() else settle(true)
                return true
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                val active = swipe.tracking
                swipe.cancel()
                if (active) { settle(true); return true }
            }
        }
        return super.dispatchTouchEvent(event)
    }

    override fun finish() {
        if (closing || isFinishing) return
        closing = true
        detachPull()
        if (ready && window.decorView.isAttachedToWindow) settle(false) else super.finish()
    }
}
