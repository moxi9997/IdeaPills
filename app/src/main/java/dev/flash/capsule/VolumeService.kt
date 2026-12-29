package dev.flash.capsule

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.*
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import dev.flash.capsule.GlobalPress.Result.*

class VolumeService : AccessibilityService() {
    companion object {
        var connected: VolumeService? = null
            private set
        // Main thread only. Let the foreground screen handle its own optional shortcut.
        var localOverride = false
        var busy = false
        var panelVisible = false
        var mini = java.lang.ref.WeakReference<MiniActivity>(null)
        val miniVisible get() = mini.get() != null
        const val EDGE = "edge"
        const val KEYS = "keys"
        const val PREFS = "global_press"
        const val DELAY = "delay"
        val choices = listOf(250, 400, 600, 800)
    }
    private val main = Handler(Looper.getMainLooper())
    private val key = GlobalPress()
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private var window: MiniActivity? = null

    private var edge: EdgeHandle? = null
    var keysEnabled = true
        private set

    // The edge and the global shortcut can be enabled independently.
    private val screenOff = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) close(false)
        }
    }
    private var watchingScreen = false
    private fun watchScreen(enabled: Boolean) {
        if (watchingScreen == enabled) return
        if (!enabled) unregisterReceiver(screenOff)
        else {
            val filter = android.content.IntentFilter(Intent.ACTION_SCREEN_OFF)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff, filter, RECEIVER_NOT_EXPORTED)
            else registerReceiver(screenOff, filter)
        }
        watchingScreen = enabled
    }

    override fun onServiceConnected() {
        // A replacement binding may arrive before the old instance's teardown.
        // Retire its receiver, pull and key timers before attaching another handle.
        connected?.takeIf { it !== this }?.disconnect("replaced")
        connected = this
        android.util.Log.i("CapsuleEdge", "connected instance=" + System.identityHashCode(this))
        applySettings()
    }

    fun applySettings() {
        if (connected !== this) return
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val show = prefs.getBoolean(EDGE, false)
        keysEnabled = prefs.getBoolean(KEYS, true)
        watchScreen(keysEnabled)
        if (!keysEnabled) reset()
        if (!keysEnabled && !show) return disable()
        val flag = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        val info = serviceInfo
        val flags = if (keysEnabled) info.flags or flag else info.flags and flag.inv()
        if (flags != info.flags) {
            info.flags = flags
            serviceInfo = info
        }
        if (show) {
            val current = edge ?: EdgeHandle(this).also { edge = it }
            current.start()
        } else removeEdge()
    }

    fun refreshEdge() { edge?.refresh() }
    private fun removeEdge() {
        edge?.stop()
        edge = null
    }

    override fun onConfigurationChanged(config: android.content.res.Configuration) {
        super.onConfigurationChanged(config)
        if (edge != null) {
            removeEdge()
            applySettings()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = reset()
    private fun disconnect(reason: String) {
        if (connected === this) {
            connected = null
            android.util.Log.i("CapsuleEdge", "$reason instance=" + System.identityHashCode(this))
        }
        watchScreen(false)
        removeEdge()
        reset()
    }
    override fun onUnbind(intent: Intent?): Boolean {
        disconnect("unbind")
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        disconnect("destroy")
        super.onDestroy()
    }

    private fun eligible() = connected === this && !busy && !localOverride && mini.get()?.editing != true &&
        getSystemService(PowerManager::class.java).isInteractive &&
        !getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
        audio.mode == AudioManager.MODE_NORMAL &&
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (connected !== this || !keysEnabled || event.keyCode != KeyEvent.KEYCODE_VOLUME_UP) return false
        val id = event.downTime
        val result = when (event.action) {
            KeyEvent.ACTION_DOWN -> key.down(id, event.repeatCount != 0, event.repeatCount == 0 && eligible())
            KeyEvent.ACTION_UP -> key.up(id, event.isCanceled)
            else -> return false
        }
        when (result) {
            PASS -> return false
            ARM -> {
                val delay = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(DELAY, 400)
                val elapsed = SystemClock.uptimeMillis() - id
                main.postDelayed({ launch(id, elapsed, delay) }, GlobalPress.remainingMs(delay, elapsed))
                // An old timeout must never stop a later recording.
                main.postDelayed({ if (key.active(id)) close(false, held = true) }, 60_000L)
            }
            RAISE -> {
                main.removeCallbacksAndMessages(null)
                try {
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                } catch (_: SecurityException) { /* DND policy takes precedence. */ }
            }
            SAVE -> close(false)
            DISCARD -> close(true)
            else -> Unit
        }
        return true
    }

    private fun launch(id: Long, elapsed: Long, threshold: Int) {
        when (key.fire(id, eligible())) {
            OPEN -> Unit
            DISCARD -> return reset()
            else -> return
        }
        try {
            val launchMs = SystemClock.uptimeMillis() - id
            android.util.Log.i("Capsule", "holdMs=$threshold dispatchMs=$elapsed pressToLaunchMs=$launchMs")
            startActivity(Intent(this, MiniActivity::class.java).putExtra("down", id)
                // The dedicated .mini task may still contain the previous result card.
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION))
            main.postDelayed({
                if (key.active(id) && window == null) {
                    Toast.makeText(this, "未能打开录音窗，请使用快捷磁贴", Toast.LENGTH_SHORT).show()
                    reset()
                }
            }, 1800L)
        } catch (_: RuntimeException) {
            Toast.makeText(this, "无法显示录音窗，请使用快捷磁贴", Toast.LENGTH_SHORT).show()
            reset()
        }
    }

    fun claim(id: Long, activity: MiniActivity): Boolean {
        if (!key.active(id) || !eligible() || window != null) return false
        window = activity
        return true
    }
    fun detach(activity: MiniActivity) {
        if (window === activity) {
            window = null
            main.removeCallbacksAndMessages(null)
            key.windowClosed()
        }
    }
    fun disable() {
        if (connected !== this) return
        disconnect("disabled")
        disableSelf()
    }
    private fun reset() = close(true)
    private fun close(discard: Boolean, held: Boolean = false) {
        main.removeCallbacksAndMessages(null)
        if (held) key.windowClosed() else key.reset()
        val activity = window
        window = null
        activity?.stopCapture(discard)
    }
}
