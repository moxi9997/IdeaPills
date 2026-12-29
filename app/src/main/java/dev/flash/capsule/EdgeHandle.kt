package dev.flash.capsule

import android.app.KeyguardManager
import android.content.*
import android.graphics.*
import android.hardware.display.DisplayManager
import android.os.*
import android.view.*
import android.widget.Toast
import kotlin.math.roundToInt

/** One small non-focusable window. No full-screen touch layer or idle frame callbacks. */
class EdgeHandle(private val service: VolumeService) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private val prefs = service.getSharedPreferences(VolumeService.PREFS, Context.MODE_PRIVATE)
    private val density get() = service.resources.displayMetrics.density
    private fun dp(n: Int) = (n * density).roundToInt()
    private val heightPx get() = service.resources.displayMetrics.heightPixels
    private val keyguard = service.getSystemService(KeyguardManager::class.java)
    private val power = service.getSystemService(PowerManager::class.java)
    private var handle: View? = null
    private var pull: PanelPull? = null
    private var registered = false
    // Oplus can skip USER_PRESENT even for an exported protected receiver.
    // Bounded checks use uptime only: no alarm, no wake lock and no screen-off work.
    private val main = Handler(Looper.getMainLooper())
    // The 8T can also skip SCREEN_ON. Watch the default display only until
    // unlock, so refresh-rate changes during normal use never call into the app.
    private val displays = service.getSystemService(DisplayManager::class.java)
    private var watching = false
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = Unit
        override fun onDisplayRemoved(id: Int) = Unit
        override fun onDisplayChanged(id: Int) {
            if (registered && watching && id == Display.DEFAULT_DISPLAY &&
                displays.getDisplay(id)?.state == Display.STATE_ON) {
                watchDisplay(false)
                checkScreen()
            }
        }
    }
    private fun watchDisplay(enable: Boolean) {
        if (watching == enable) return
        watching = enable
        if (enable) displays.registerDisplayListener(displayListener, main)
        else displays.unregisterDisplayListener(displayListener)
    }

    private val delays = longArrayOf(350, 600, 1000, 1500, 3000, 6000, 12000)
    private var attempt = 0
    private val verifyUnlock = object : Runnable {
        override fun run() {
            if (!registered) return
            if (power.isInteractive && !keyguard.isKeyguardLocked) {
                watchDisplay(false)
                refresh()
            } else if (attempt < delays.size) {
                main.postDelayed(this, delays[attempt++])
            }
        }
    }
    private fun checkScreen() {
        main.removeCallbacks(verifyUnlock)
        attempt = 0
        if (!power.isInteractive) {
            remove()
            watchDisplay(true)
            if (displays.getDisplay(Display.DEFAULT_DISPLAY)?.state != Display.STATE_ON) return
        } else if (keyguard.isKeyguardLocked) remove()
        verifyUnlock.run()
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!registered) return
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    main.removeCallbacks(verifyUnlock)
                    watchDisplay(true)
                    remove()
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> checkScreen()
            }
        }
    }

    fun start() {
        if (!registered) {
            val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                addAction(Intent.ACTION_SCREEN_ON)
            }
            // USER_PRESENT comes from SystemUI's own UID on the 8T. Export only this
            // protected action and always verify actual power/keyguard state in refresh().
            if (Build.VERSION.SDK_INT >= 33) {
                service.registerReceiver(screen, filter, Context.RECEIVER_NOT_EXPORTED)
                service.registerReceiver(screen, IntentFilter(Intent.ACTION_USER_PRESENT), Context.RECEIVER_EXPORTED)
            } else {
                filter.addAction(Intent.ACTION_USER_PRESENT)
                service.registerReceiver(screen, filter)
            }
            registered = true
        }
        checkScreen()
    }

    fun stop() {
        if (registered) service.unregisterReceiver(screen)
        registered = false
        watchDisplay(false)
        main.removeCallbacks(verifyUnlock)
        remove()
    }

    private fun remove() {
        pull?.cancel()
        pull = null
        handle?.let { runCatching { wm.removeViewImmediate(it) } }
        handle = null
    }

    private fun available() = registered && power.isInteractive && !keyguard.isKeyguardLocked &&
        !VolumeService.panelVisible && !VolumeService.miniVisible

    @android.annotation.SuppressLint("RtlHardcoded") // Physical right edge, independent of language.
    fun refresh() {
        // Keep the original touch target alive until UP, even after the panel starts.
        if (pull != null && registered && power.isInteractive && !keyguard.isKeyguardLocked &&
            !VolumeService.miniVisible) return
        if (!available()) return remove()
        if (handle != null) return
        val params = WindowManager.LayoutParams(dp(24), dp(88),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL
            title = "CapsuleEdge"
            y = (prefs.getFloat("edge_offset", 0.07f) * heightPx).roundToInt()
        }
        fun launch(session: PanelPull? = null): Boolean {
            if (!available() || VolumeService.busy) return false
            val intent = Intent(service, PanelActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            if (session != null) intent.putExtra(PanelPull.EXTRA, PanelPull.offer(session))
            return try {
                service.startActivity(intent)
                true
            } catch (_: RuntimeException) {
                Toast.makeText(service, "无法打开侧栏，请使用快捷磁贴", Toast.LENGTH_SHORT).show()
                false
            }
        }
        val view = object : View(service) {
            val ink = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun performClick(): Boolean {
                super.performClick()
                launch()
                return true
            }
            override fun onDraw(canvas: Canvas) {
                val x = width.toFloat()
                ink.color = 0x95211F1B.toInt()
                canvas.drawRoundRect(x-dp(8), dp(12).toFloat(), x+dp(8), height-dp(12).toFloat(), dp(8).toFloat(), dp(8).toFloat(), ink)
                ink.color = 0xffffda39.toInt()
                canvas.drawRoundRect(x-dp(5), dp(27).toFloat(), x-dp(2), height-dp(27).toFloat(), density*1.5f, density*1.5f, ink)
            }
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
            }
        }
        view.contentDescription = service.getString(R.string.open_edge)
        view.isClickable = true
        val gesture = EdgeGesture()
        var startX = 0f
        var startY = 0f
        var offset = 0
        var interrupted = false
        fun endPull() {
            pull = null
            view.alpha = 1f
            if (VolumeService.panelVisible) view.post { refresh() }
        }
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    interrupted = false
                    startX = e.rawX
                    startY = e.rawY
                    offset = params.y
                    gesture.begin()
                }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                    if (interrupted) return@setOnTouchListener true
                    val dx = (e.rawX - startX) / density
                    val dy = (e.rawY - startY) / density
                    val up = e.actionMasked == MotionEvent.ACTION_UP
                    val current = pull
                    if (current != null) {
                        current.move(-dx, up)
                        if (up) endPull()
                        return@setOnTouchListener true
                    }
                    when (if (up) gesture.release(dx, dy) else gesture.move(dx, dy)) {
                        EdgeGesture.Action.OPEN -> if (up) v.performClick() else {
                            val span = (service.resources.displayMetrics.widthPixels / density * .65f)
                                .coerceIn(160f, 272f)
                            val session = PanelPull(span)
                            session.move(-dx, false)
                            if (launch(session)) {
                                pull = session
                                view.alpha = 0f
                            }
                        }
                        EdgeGesture.Action.DRAG -> {
                            val limit = (heightPx / 2 - dp(92)).coerceAtLeast(0)
                            params.y = (offset + (e.rawY - startY).roundToInt()).coerceIn(-limit, limit)
                            if (v.isAttachedToWindow) wm.updateViewLayout(v, params)
                            if (up) prefs.edit().putFloat("edge_offset", params.y.toFloat()/heightPx).apply()
                        }
                        else -> Unit
                    }
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                    interrupted = true
                    pull?.cancel()
                    endPull()
                    params.y = offset
                    if (v.isAttachedToWindow) wm.updateViewLayout(v, params)
                }
            }
            true
        }
        try {
            wm.addView(view, params)
            handle = view
        } catch (_: RuntimeException) {
            Toast.makeText(service, "系统未能显示侧边入口，请使用快捷磁贴", Toast.LENGTH_SHORT).show()
        }
    }
}
