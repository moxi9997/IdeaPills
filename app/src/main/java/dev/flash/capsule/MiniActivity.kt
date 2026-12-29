package dev.flash.capsule

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.MediaPlayer
import android.os.*
import android.text.Editable
import android.text.TextWatcher
import android.util.AttributeSet
import android.util.Log
import android.view.*
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.roundToInt

class MiniActivity : Activity() {
    private var recording: Capture? = null
    private var started = false
    private var stopping = false
    private var leaving = false
    var editing = false
        private set
    private var player: MediaPlayer? = null
    private var file: File? = null
    private var firstFrame = 0L
    private var startWidth = 0
    private var limit = 0
    private var lastGrowthWidth = 0
    private var growthDone = false
    private var restY = 0
    private var currentColor = 0
    private var originalDraft = ""
    private var hasTranscript = false
    private var countdownGen = 0
    private var confirmDialog: AlertDialog? = null
    private var compactEdit = false
    private var insetLeft = 0
    private var insetTop = 0
    private var insetRight = 0
    private var insetBottom = 0
    private var editLayoutPosted = false

    private var bubbleSurface: GradientDrawable? = null
    private var entranceAnim: ValueAnimator? = null
    private var morphAnim: ValueAnimator? = null
    private var tintAnim: ValueAnimator? = null
    private var editAnim: ValueAnimator? = null
    private var stowAnim: ValueAnimator? = null

    private val easeOut = PathInterpolator(0.2f, 0f, 0f, 1f)
    private val easeStow = PathInterpolator(0.32f, 0f, 0.2f, 1f)
    private val timer = Handler(Looper.getMainLooper())
    private val shrink = Runnable { stow() }
    private val density get() = resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).roundToInt()

    private lateinit var miniRoot: FrameLayout
    private lateinit var levels: LevelView
    private lateinit var miniStatus: TextView
    private lateinit var recordingBar: View
    private lateinit var bubble: LinearLayout
    private lateinit var reviewContent: View
    private lateinit var paletteView: LinearLayout
    private lateinit var resultText: TextView
    private lateinit var editPanel: LinearLayout
    private lateinit var editDivider: View
    private lateinit var editInput: EditText
    private lateinit var waveBox: FrameLayout
    private lateinit var reviewDivider: View
    private lateinit var stowProgress: View
    private lateinit var reviewActions: View
    private lateinit var editActions: View
    private lateinit var replay: Button
    private lateinit var revise: Button
    private lateinit var stowButton: Button
    private lateinit var editCancel: Button
    private lateinit var editSave: Button

    override fun onStart() {
        super.onStart()
        VolumeService.mini = java.lang.ref.WeakReference(this)
        MainActivity.updateCaptureFooter()
        VolumeService.connected?.refreshEdge()
    }

    override fun onStop() {
        if (VolumeService.mini.get() === this) {
            VolumeService.mini.clear()
            MainActivity.updateCaptureFooter()
        }
        VolumeService.connected?.refreshEdge()
        super.onStop()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.mini)
        val dm = resources.displayMetrics
        window.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        limit = minOf((dm.widthPixels * 0.92f).toInt(), dp(356))
        startWidth = minOf(dp(236), limit)
        lastGrowthWidth = startWidth
        growthDone = startWidth >= limit
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        restY = minOf(dp(64), dm.heightPixels / 10)
        window.attributes = window.attributes.apply { y = restY }
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
        )
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
        if (Build.VERSION.SDK_INT >= 30) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        window.setDimAmount(0.38f)
        setFinishOnTouchOutside(false)

        miniRoot = findViewById(R.id.mini_root)
        bubble = findViewById(R.id.bubble)
        recordingBar = findViewById(R.id.recording_bar)
        levels = findViewById(R.id.levels)
        miniStatus = findViewById(R.id.mini_status)

        if (Build.VERSION.SDK_INT >= 30) {
            miniRoot.setOnApplyWindowInsetsListener { _, insets ->
                if (editing) {
                    val bars = insets.getInsets(
                        WindowInsets.Type.systemBars() or
                            WindowInsets.Type.displayCutout() or
                            WindowInsets.Type.ime()
                    )
                    insetLeft = bars.left
                    insetTop = bars.top
                    insetRight = bars.right
                    insetBottom = bars.bottom
                    applyMiniRootPadding()
                    scheduleEditLayout()
                    WindowInsets.CONSUMED
                } else {
                    insetLeft = 0
                    insetTop = 0
                    insetRight = 0
                    insetBottom = 0
                    setRootPaddingIfChanged(dp(10), dp(12), dp(10), dp(10))
                    insets
                }
            }
        }
        miniRoot.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (editing) scheduleEditLayout()
        }

        bubble.clipToOutline = true
        bubble.isClickable = true
        bubble.layoutParams.width = startWidth
        bubbleSurface = PillRow.cardSurface(this, 0, 28)
        bubble.background = bubbleSurface

        miniRoot.setOnClickListener {
            if (file != null && !editing && !leaving) stow()
        }

        PillRow.applyTextShadow(miniStatus, 0)
        findViewById<Button>(R.id.abort).apply {
            background = pillRipple(0x36, 22)
            PillRow.applyTextShadow(this, 0)
            setOnClickListener { stopCapture(true) }
        }

        playEntrance()
    }

    private fun playEntrance() {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        bubble.alpha = 0f
        bubble.scaleX = 0.90f
        bubble.scaleY = 0.90f
        bubble.translationY = dp(14).toFloat()
        bubble.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                bubble.viewTreeObserver.removeOnPreDrawListener(this)
                if (leaving || isFinishing) return true
                bubble.pivotX = bubble.width * 0.5f
                bubble.pivotY = bubble.height.toFloat()
                entranceAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 155L
                    interpolator = easeOut
                    addUpdateListener {
                        val t = it.animatedValue as Float
                        bubble.alpha = t
                        val s = 0.90f + 0.10f * t
                        bubble.scaleX = s
                        bubble.scaleY = s
                        bubble.translationY = dp(14) * (1f - t)
                    }
                    addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            entranceAnim = null
                            if (!leaving) {
                                bubble.alpha = 1f
                                bubble.scaleX = 1f
                                bubble.scaleY = 1f
                                bubble.translationY = 0f
                            }
                        }
                    })
                    start()
                }
                return true
            }
        })
    }

    private fun setRootPaddingIfChanged(l: Int, t: Int, r: Int, b: Int) {
        if (miniRoot.paddingLeft != l || miniRoot.paddingTop != t ||
            miniRoot.paddingRight != r || miniRoot.paddingBottom != b
        ) {
            miniRoot.setPadding(l, t, r, b)
        }
    }

    private fun applyMiniRootPadding() {
        val padH = if (compactEdit) dp(8) else dp(10)
        val padTop = if (compactEdit) dp(4) else dp(12)
        val padBot = if (compactEdit) dp(4) else dp(10)
        setRootPaddingIfChanged(insetLeft + padH, insetTop + padTop, insetRight + padH, insetBottom + padBot)
    }

    private fun applyEditMode(compact: Boolean) {
        compactEdit = compact
        if (!::editPanel.isInitialized) return
        paletteView.visibility = if (compact) View.GONE else View.VISIBLE
        editDivider.visibility = if (compact) View.GONE else View.VISIBLE
        editPanel.orientation = if (compact) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        editPanel.gravity = if (compact) Gravity.CENTER_VERTICAL else Gravity.CENTER_HORIZONTAL
        if (compact) {
            editPanel.setPadding(dp(10), dp(6), dp(6), dp(6))
            editInput.minLines = 1
            editInput.setPadding(dp(10), dp(8), dp(10), dp(8))
            editInput.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
            editActions.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            listOf(editCancel, editSave).forEach { btn ->
                btn.minWidth = dp(52)
                btn.setPadding(dp(10), dp(10), dp(10), dp(10))
                btn.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
        } else {
            editPanel.setPadding(0, 0, 0, 0)
            editInput.minLines = 2
            editInput.setPadding(dp(12), dp(10), dp(12), dp(10))
            editInput.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(14)
                topMargin = dp(4)
                marginEnd = dp(14)
                bottomMargin = dp(10)
            }
            editActions.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            listOf(editCancel, editSave).forEach { btn ->
                btn.minWidth = dp(48)
                btn.setPadding(dp(8), dp(10), dp(8), dp(10))
                btn.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        }
        if (editing) applyMiniRootPadding()
    }

    private fun scheduleEditLayout() {
        if (!editing || !::editInput.isInitialized) return
        if (miniRoot.isInLayout || bubble.isInLayout) {
            if (!editLayoutPosted) {
                editLayoutPosted = true
                miniRoot.post {
                    editLayoutPosted = false
                    fitEditInputHeight()
                }
            }
        } else {
            fitEditInputHeight()
        }
    }

    private fun fitEditInputHeight() {
        if (!editing || !::editInput.isInitialized) return
        val availH = miniRoot.height - insetTop - insetBottom
        val availW = miniRoot.width - insetLeft - insetRight
        if (availH <= 0 || availW <= 0) return

        val wantCompact = if (compactEdit) availH < dp(204) else availH < dp(188)
        if (wantCompact != compactEdit) {
            applyEditMode(wantCompact)
        }

        val targetW = if (compactEdit) {
            minOf(maxOf(limit, dp(480)), (availW - dp(16)).coerceAtLeast(dp(220)))
        } else {
            minOf(limit, (availW - dp(20)).coerceAtLeast(dp(220)))
        }
        val targetGravity = if (compactEdit) {
            Gravity.CENTER
        } else {
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        }
        val bLp = bubble.layoutParams as FrameLayout.LayoutParams
        if (bLp.width != targetW || bLp.gravity != targetGravity) {
            bLp.width = targetW
            bLp.gravity = targetGravity
            bubble.layoutParams = bLp
        }

        if (compactEdit) {
            val compactLines = if (availH >= dp(108)) 2 else 1
            val lineH = editInput.lineHeight.takeIf { it > 0 } ?: dp(22)
            val lineCap = lineH * compactLines + editInput.paddingTop + editInput.paddingBottom
            val allowed = minOf(lineCap, (availH - dp(20)).coerceAtLeast(dp(40)))
            if (editInput.maxHeight != allowed) editInput.maxHeight = allowed
        } else {
            val fiveLineCap = if (editInput.lineHeight > 0) {
                editInput.lineHeight * 5 + editInput.paddingTop + editInput.paddingBottom
            } else {
                dp(148)
            }
            val allowed = minOf(fiveLineCap, (availH - dp(148)).coerceAtLeast(dp(56)))
            if (editInput.maxHeight != allowed) editInput.maxHeight = allowed
        }
    }

    // Piggybacks on Capture's 60 ms audio level ticks with >=2dp quantization so recording growth
    // avoids 60-120 Hz per-frame full-tree requestLayout() wakeups on the translucent window.
    private fun stepGrowth(now: Long) {
        if (growthDone || firstFrame <= 0L || stopping || leaving) return
        if (!ValueAnimator.areAnimatorsEnabled()) {
            growthDone = true
            return
        }
        val next = CapsuleMotion.width(startWidth, limit, now - firstFrame).coerceAtMost(limit)
        val stepPx = dp(2).coerceAtLeast(3)
        if (next >= limit || next - lastGrowthWidth >= stepPx) {
            lastGrowthWidth = next
            if (next >= limit) growthDone = true
            if (bubble.layoutParams.width != next) {
                bubble.layoutParams.width = next
                bubble.requestLayout()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || started || stopping || isFinishing) return
        val down = intent.getLongExtra("down", -1)
        if (VolumeService.connected?.claim(down, this) != true) {
            finish()
            return
        }
        started = true
        VolumeService.busy = true
        val session = Capture(filesDir) { level ->
            runOnUiThread {
                if (!stopping && !leaving) {
                    stepGrowth(SystemClock.uptimeMillis())
                    levels.push(level)
                }
            }
        }
        recording = session
        thread(name = "mini-capture") {
            val result = session.run {
                val time = SystemClock.uptimeMillis()
                Log.i("Capsule", "pressToFrameMs=" + (time - down))
                runOnUiThread {
                    if (!stopping && !isFinishing) {
                        firstFrame = time
                        levels.setLive(true)
                        miniStatus.animate().cancel()
                        miniStatus.alpha = 0.45f
                        miniStatus.setText(R.string.mini_ready)
                        if (ValueAnimator.areAnimatorsEnabled()) {
                            miniStatus.animate().alpha(1f).setDuration(130L).setInterpolator(easeOut).start()
                        } else {
                            miniStatus.alpha = 1f
                        }
                        levels.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
            }
            runOnUiThread {
                VolumeService.busy = false
                recording = null
                VolumeService.connected?.detach(this)
                val saved = session.saved
                if (saved != null) Transcriber.submit(applicationContext, saved)
                if (saved == null || session.interrupted) {
                    Toast.makeText(applicationContext, result, Toast.LENGTH_SHORT).show()
                }
                if (saved == null) {
                    if (!isFinishing) finish()
                } else if (!leaving && !isFinishing && !isDestroyed) review(saved)
            }
        }
    }

    fun stopCapture(discard: Boolean) {
        if (stopping) return
        stopping = true
        growthDone = true
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        recording?.finish(discard)
        VolumeService.connected?.detach(this)
        if (discard || recording == null) {
            leaving = true
            cancelAllAnimations()
            finish()
        } else {
            findViewById<Button>(R.id.abort).apply {
                isEnabled = false
                alpha = 0.55f
            }
        }
    }

    private fun pillRipple(alpha: Int, radiusDp: Int): RippleDrawable {
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = radiusDp * density
        }
        return RippleDrawable(ColorStateList.valueOf((alpha shl 24) or 0x00ffffff), null, mask)
    }

    private fun wellSurface(radiusDp: Int, withStroke: Boolean): GradientDrawable =
        GradientDrawable().apply {
            setColor(0x1b000000)
            cornerRadius = radiusDp * density
            if (withStroke) {
                setStroke((0.8f * density).roundToInt().coerceAtLeast(1), 0x42ffffff)
            }
        }

    private fun review(saved: File) {
        file = saved
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT
            ) { if (editing) cancelEdit() else stow() }
        }
        stopping = true
        growthDone = true
        entranceAnim?.cancel()
        entranceAnim = null
        bubble.alpha = 1f
        bubble.scaleX = 1f
        bubble.scaleY = 1f
        bubble.translationY = 0f

        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setFinishOnTouchOutside(true)
        Transcriber.preview(this)

        val startW = bubble.width.coerceAtLeast(startWidth)
        val startH = bubble.height.coerceAtLeast(recordingBar.height).coerceAtLeast(dp(54))
        val startRadius = startH * 0.5f
        val endRadius = dp(PillRow.CARD_RADIUS).toFloat()

        reviewContent = findViewById<ViewStub>(R.id.review_stub).inflate()
        paletteView = findViewById(R.id.palette)
        resultText = findViewById(R.id.result_text)
        editPanel = findViewById(R.id.edit_panel)
        editDivider = findViewById(R.id.edit_divider)
        editInput = findViewById(R.id.edit_input)
        waveBox = findViewById(R.id.wave)
        reviewDivider = findViewById(R.id.review_divider)
        stowProgress = findViewById(R.id.stow_progress)
        reviewActions = findViewById(R.id.review_actions)
        editActions = findViewById(R.id.edit_actions)
        replay = findViewById(R.id.replay)
        revise = findViewById(R.id.revise)
        stowButton = findViewById(R.id.stow)
        editCancel = findViewById(R.id.edit_cancel)
        editSave = findViewById(R.id.edit_save)

        waveBox.background = wellSurface(10, withStroke = false)
        waveBox.clipToOutline = true
        waveBox.addView(WavePreview(this, saved))

        editInput.background = wellSurface(11, withStroke = true)
        editInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                editSave.isEnabled = !s.isNullOrBlank()
                editSave.alpha = if (editSave.isEnabled) 1f else 0.42f
                if (editInput.error != null) editInput.error = null
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        resultText.background = pillRipple(0x22, 8)
        listOf(replay, revise, stowButton, editCancel, editSave).forEach {
            it.background = PillRow.lightRipple(0x32)
            it.isFocusableInTouchMode = false
        }

        replay.setOnClickListener { play(saved) }
        stowButton.setOnClickListener { stow() }
        revise.setOnClickListener { enterEdit(saved) }
        resultText.setOnClickListener { enterEdit(saved) }
        editCancel.setOnClickListener { cancelEdit() }
        editSave.setOnClickListener { saveEdit() }

        PillRow.addSwatches(paletteView, limit - dp(16)) { i ->
            if (currentColor != i) {
                getSharedPreferences("pill_marks", MODE_PRIVATE).edit().putInt(saved.name, i).apply()
                tint(i, animate = true)
            }
            schedule()
        }

        tint(0, animate = false)
        transcribed(saved)

        reviewContent.measure(
            View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val targetH = reviewContent.measuredHeight.coerceAtLeast(startH)

        if (!ValueAnimator.areAnimatorsEnabled()) {
            finishMorphLayout(endRadius)
            return
        }

        bubbleSurface?.cornerRadius = startRadius
        reviewContent.alpha = 0f
        reviewContent.translationY = dp(8).toFloat()

        var morphCancelled = false
        morphAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 250L
            interpolator = easeOut
            addUpdateListener {
                val t = it.animatedValue as Float
                bubble.layoutParams.width = (startW + (limit - startW) * t).roundToInt()
                bubble.layoutParams.height = (startH + (targetH - startH) * t).roundToInt()
                bubbleSurface?.cornerRadius = startRadius + (endRadius - startRadius) * t

                val outP = (t / 0.42f).coerceIn(0f, 1f)
                recordingBar.alpha = 1f - outP
                recordingBar.translationY = -dp(6) * outP

                val inP = ((t - 0.22f) / 0.78f).coerceIn(0f, 1f)
                reviewContent.alpha = inP
                reviewContent.translationY = dp(8) * (1f - inP)
                bubble.requestLayout()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    morphCancelled = true
                }
                override fun onAnimationEnd(animation: Animator) {
                    morphAnim = null
                    if (!leaving && !morphCancelled) {
                        finishMorphLayout(endRadius)
                    }
                }
            })
            start()
        }
    }

    private fun finishMorphLayout(endRadius: Float) {
        recordingBar.visibility = View.GONE
        recordingBar.alpha = 1f
        recordingBar.translationY = 0f
        if (::reviewContent.isInitialized) {
            reviewContent.alpha = 1f
            reviewContent.translationY = 0f
        }
        bubbleSurface?.cornerRadius = endRadius
        bubble.layoutParams.width = limit
        bubble.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        bubble.requestLayout()
    }

    private fun cardStops(index: Int): IntArray = PillRow.cardStops(index)

    private fun lerpColor(from: Int, to: Int, fraction: Float): Int {
        val r = (Color.red(from) + (Color.red(to) - Color.red(from)) * fraction).roundToInt()
        val g = (Color.green(from) + (Color.green(to) - Color.green(from)) * fraction).roundToInt()
        val b = (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * fraction).roundToInt()
        return Color.rgb(r, g, b)
    }

    private fun tint(index: Int, animate: Boolean = false) {
        val prevColor = currentColor
        currentColor = index.coerceIn(PillRow.colors.indices)
        val surface = bubbleSurface ?: PillRow.cardSurface(this, currentColor, PillRow.CARD_RADIUS).also {
            bubbleSurface = it
            bubble.background = it
        }

        tintAnim?.cancel()
        tintAnim = null
        val endStops = cardStops(currentColor)
        if (animate && prevColor != currentColor && ValueAnimator.areAnimatorsEnabled()) {
            val startStops = cardStops(prevColor)
            val blended = IntArray(endStops.size)
            tintAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 175L
                interpolator = easeOut
                addUpdateListener {
                    val t = it.animatedValue as Float
                    for (k in blended.indices) blended[k] = lerpColor(startStops[k], endStops[k], t)
                    PillRow.tintCard(surface, blended)
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        tintAnim = null
                        PillRow.tintCard(surface, endStops)
                    }
                })
                start()
            }
        } else {
            PillRow.tintCard(surface, endStops)
        }

        if (::resultText.isInitialized) {
            listOf(resultText, editInput, replay, revise, stowButton, editCancel, editSave).forEach {
                PillRow.applyTextShadow(it, currentColor)
            }
        }
        if (::paletteView.isInitialized) PillRow.selectSwatch(paletteView, currentColor, animate)
    }

    fun transcribed(saved: File) {
        if (leaving || file != saved || !::resultText.isInitialized) return
        val text = Transcripts.read(saved)
        val arrived = text.isNotBlank()
        val display = if (arrived) {
            text
        } else {
            when {
                Transcriber.busy(saved) -> "原音已保存 · 正在转写…"
                Transcriber.enabled(this@MiniActivity) -> "已保留原音 · 点此补充文字"
                else -> "语音已保存 · 点此添加文字"
            }
        }
        val shouldCrossFade = arrived && !hasTranscript && !editing && ValueAnimator.areAnimatorsEnabled()
        hasTranscript = arrived
        resultText.setTextColor(if (arrived) Color.WHITE else 0xdeffffff.toInt())
        resultText.text = display
        if (shouldCrossFade) {
            resultText.animate().cancel()
            resultText.alpha = 0.35f
            resultText.animate().alpha(1f).setDuration(170L).setInterpolator(easeOut).start()
        }

        if (editing && arrived && originalDraft.isBlank() && editInput.text.isNullOrBlank()) {
            originalDraft = text
            editInput.setText(text)
            editInput.setSelection(text.length)
        }
        schedule()
    }

    private fun stopCountdown(fadeOut: Boolean = false) {
        countdownGen++
        if (!::stowProgress.isInitialized) return
        stowProgress.animate().cancel()
        if (fadeOut && stowProgress.alpha > 0f && ValueAnimator.areAnimatorsEnabled()) {
            stowProgress.animate().alpha(0f).setDuration(110L).start()
        } else {
            stowProgress.alpha = 0f
            stowProgress.scaleX = 1f
        }
    }

    private fun startCountdown(delayMs: Long) {
        stopCountdown(fadeOut = false)
        if (!::stowProgress.isInitialized || !ValueAnimator.areAnimatorsEnabled() || delayMs <= 0L) return
        val gen = countdownGen
        stowProgress.post {
            if (gen != countdownGen || leaving || editing || player != null || file == null) return@post
            stowProgress.animate().cancel()
            stowProgress.pivotX = stowProgress.width.toFloat()
            stowProgress.scaleX = 1f
            stowProgress.alpha = 0.56f
            stowProgress.animate()
                .scaleX(0f)
                .setDuration(delayMs)
                .setInterpolator(LinearInterpolator())
                .start()
        }
    }

    private fun schedule() {
        timer.removeCallbacks(shrink)
        val wav = file ?: return
        if (leaving) return
        val pending = Transcriber.busy(wav)
        val delay = CapsuleMotion.remaining(pending, editing || player != null)
        if (delay != null) {
            timer.postDelayed(shrink, delay)
            startCountdown(delay)
        } else {
            stopCountdown(fadeOut = true)
        }
    }

    private fun play(saved: File) {
        if (player != null) {
            releasePlayer()
            schedule()
            return
        }
        val p = MediaPlayer()
        player = p
        schedule()
        replay.setText(R.string.mini_stop)
        replay.paint.isFakeBoldText = true
        try {
            p.setDataSource(saved.path)
            p.setOnPreparedListener { if (it === player) it.start() }
            p.setOnCompletionListener { releasePlayer(); schedule() }
            p.setOnErrorListener { _, _, _ -> releasePlayer(); schedule(); true }
            p.prepareAsync()
        } catch (_: Exception) {
            releasePlayer()
            schedule()
        }
    }

    private fun releasePlayer() {
        player?.apply {
            setOnPreparedListener(null)
            setOnCompletionListener(null)
            setOnErrorListener(null)
            release()
        }
        player = null
        if (::replay.isInitialized) {
            replay.setText(R.string.replay)
            replay.paint.isFakeBoldText = false
        }
    }

    private fun animateSwap(vararg views: View) {
        editAnim?.cancel()
        editAnim = null
        if (!ValueAnimator.areAnimatorsEnabled()) {
            views.forEach {
                it.alpha = 1f
                it.translationY = 0f
            }
            return
        }
        views.forEach {
            it.alpha = 0f
            it.translationY = dp(6).toFloat()
        }
        editAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 170L
            interpolator = easeOut
            addUpdateListener {
                val t = it.animatedValue as Float
                val ty = dp(6) * (1f - t)
                views.forEach { v ->
                    v.alpha = t
                    v.translationY = ty
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    editAnim = null
                    views.forEach { v ->
                        v.alpha = 1f
                        v.translationY = 0f
                    }
                }
            })
            start()
        }
    }

    private fun enterEdit(saved: File) {
        if (editing || leaving) return
        if (morphAnim != null) {
            morphAnim?.cancel()
            morphAnim = null
            finishMorphLayout(dp(PillRow.CARD_RADIUS).toFloat())
        }
        editing = true
        releasePlayer()
        schedule()
        setFinishOnTouchOutside(false)
        originalDraft = Transcripts.read(saved)
        if (compactEdit) applyEditMode(false)
        resultText.visibility = View.GONE
        waveBox.visibility = View.GONE
        reviewDivider.visibility = View.GONE
        reviewActions.visibility = View.GONE
        editPanel.visibility = View.VISIBLE
        editInput.setText(originalDraft)
        editInput.setSelection(editInput.length())
        editInput.error = null
        animateSwap(editPanel)
        miniRoot.layoutParams.height = ViewGroup.LayoutParams.MATCH_PARENT
        miniRoot.requestLayout()
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        window.attributes = window.attributes.apply { y = 0 }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(0, mask)
        }
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        )
        miniRoot.requestApplyInsets()
        editInput.requestFocus()
        editInput.post {
            if (editing && !leaving && !isFinishing) {
                fitEditInputHeight()
                getSystemService(InputMethodManager::class.java)
                    ?.showSoftInput(editInput, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    private fun exitEdit() {
        confirmDialog?.dismiss()
        confirmDialog = null
        if (::editInput.isInitialized) {
            getSystemService(InputMethodManager::class.java)
                ?.hideSoftInputFromWindow(editInput.windowToken, 0)
            editInput.clearFocus()
            if (compactEdit) applyEditMode(false)
            paletteView.visibility = View.VISIBLE
            editInput.maxLines = 5
            editPanel.visibility = View.GONE
            reviewDivider.visibility = View.VISIBLE
            resultText.visibility = View.VISIBLE
            waveBox.visibility = View.VISIBLE
            reviewActions.visibility = View.VISIBLE
            val bLp = bubble.layoutParams as FrameLayout.LayoutParams
            bLp.width = limit
            bLp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bubble.layoutParams = bLp
            animateSwap(resultText, waveBox, reviewActions)
        }
        editing = false
        insetLeft = 0
        insetTop = 0
        insetRight = 0
        insetBottom = 0
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(true)
        miniRoot.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        setRootPaddingIfChanged(dp(10), dp(12), dp(10), dp(10))
        miniRoot.requestLayout()
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        window.attributes = window.attributes.apply { y = restY }
        miniRoot.requestApplyInsets()
        setFinishOnTouchOutside(true)
        schedule()
    }

    private fun saveEdit(): Boolean {
        val saved = file ?: return false
        val value = editInput.text.toString()
        if (value.isBlank()) return false
        val ok = runCatching { Transcripts.save(saved, value, true) }.getOrDefault(false)
        return if (ok) {
            hasTranscript = true
            exitEdit()
            transcribed(saved)
            true
        } else {
            editInput.error = "保存失败"
            false
        }
    }

    private fun cancelEdit() {
        if (!editing) return
        if (editInput.text.toString() == originalDraft) {
            exitEdit()
            return
        }
        if (confirmDialog?.isShowing == true) return
        confirmDialog = AlertDialog.Builder(this)
            .setTitle("尚未保存修改")
            .setMessage("是否保存这条胶囊的编辑内容？")
            .setPositiveButton("保存") { _, _ -> saveEdit() }
            .setNegativeButton("继续编辑", null)
            .setNeutralButton("放弃") { _, _ -> exitEdit() }
            .show().also { it.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = editInput.text.isNotBlank() }
    }

    @Deprecated("Deprecated in Java")
    // Legacy dispatch on API 29–32. API 33+ registers a native dispatcher callback.
    @android.annotation.SuppressLint("GestureBackNavigation")
    override fun onBackPressed() {
        when {
            editing -> cancelEdit()
            file != null && !leaving -> stow()
            else -> super.onBackPressed()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (file != null && !editing && !leaving && event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            stow()
            return true
        }
        return super.onTouchEvent(event)
    }

    private fun cancelAllAnimations() {
        entranceAnim?.cancel(); entranceAnim = null
        morphAnim?.cancel(); morphAnim = null
        tintAnim?.cancel(); tintAnim = null
        editAnim?.cancel(); editAnim = null
        stowAnim?.cancel(); stowAnim = null
        if (::bubble.isInitialized) bubble.animate().cancel()
        if (::miniStatus.isInitialized) miniStatus.animate().cancel()
        if (::resultText.isInitialized) resultText.animate().cancel()
        if (::stowProgress.isInitialized) stowProgress.animate().cancel()
    }

    private fun stow() {
        if (leaving) return
        leaving = true
        confirmDialog?.dismiss()
        confirmDialog = null
        releasePlayer()
        timer.removeCallbacks(shrink)
        cancelAllAnimations()

        if (!ValueAnimator.areAnimatorsEnabled() || bubble.width <= 0) {
            if (!isFinishing) finish()
            return
        }

        val screenW = resources.displayMetrics.widthPixels
        val scaledW = bubble.width * 0.28f
        val travelX = (screenW - bubble.right + scaledW + dp(16)).toFloat().coerceAtLeast(screenW * 0.55f)
        val liftY = -dp(24).toFloat()
        val startRadius = bubbleSurface?.cornerRadius ?: dp(PillRow.CARD_RADIUS).toFloat()
        val pillRadius = (bubble.height * 0.48f).coerceAtLeast(dp(28).toFloat())

        bubble.pivotX = bubble.width.toFloat()
        bubble.pivotY = bubble.height * 0.44f

        val contentToFade = if (::reviewContent.isInitialized) reviewContent else null

        stowAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 250L
            interpolator = easeStow
            addUpdateListener {
                val t = it.animatedValue as Float
                bubble.translationX = travelX * t
                bubble.translationY = liftY * t
                bubble.scaleX = 1f - 0.72f * t
                bubble.scaleY = 1f - 0.76f * t
                bubbleSurface?.cornerRadius = startRadius + (pillRadius - startRadius) * t
                contentToFade?.alpha = (1f - t / 0.42f).coerceIn(0f, 1f)
                bubble.alpha = if (t < 0.64f) 1f else (1f - (t - 0.64f) / 0.36f).coerceIn(0f, 1f)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    stowAnim = null
                    if (!isFinishing) finish()
                }
            })
            start()
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (file != null && !leaving && !editing && event.actionMasked == MotionEvent.ACTION_DOWN) {
            timer.removeCallbacks(shrink)
            stopCountdown(fadeOut = true)
        }
        val handled = super.dispatchTouchEvent(event)
        if (file != null && !leaving && !editing &&
            (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL)
        ) {
            schedule()
        }
        return handled
    }

    override fun onPause() {
        if (editing) {
            val saved = file
            val draft = if (::editInput.isInitialized) editInput.text.toString() else ""
            if (saved != null && draft.isNotBlank() && draft != originalDraft) {
                runCatching { Transcripts.save(saved, draft, true) }
            }
        }
        confirmDialog?.dismiss()
        confirmDialog = null
        leaving = true
        timer.removeCallbacks(shrink)
        cancelAllAnimations()
        releasePlayer()
        Transcriber.clearPreview(this)
        if (!stopping) stopCapture(false)
        if (!isFinishing) finish()
        super.onPause()
    }
}

class LevelView(context: android.content.Context, attrs: AttributeSet) : View(context, attrs) {
    private val bars = FloatArray(40)
    private var live = false
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeCap = Paint.Cap.ROUND
    }

    fun setLive(active: Boolean) {
        if (live != active) {
            live = active
            invalidate()
        }
    }

    fun push(level: Float) {
        val prev = bars[bars.lastIndex]
        val smoothed = (level.coerceIn(0f, 1f) * 0.82f + prev * 0.18f).coerceIn(0f, 1f)
        bars.copyInto(bars, 0, 1, bars.size)
        bars[bars.lastIndex] = smoothed
        live = true
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val count = bars.size
        if (width <= 0 || height <= 0 || count == 0) return
        val step = width.toFloat() / count
        val stroke = (step * 0.54f).coerceIn(1.5f, 3.6f * resources.displayMetrics.density)
        ink.strokeWidth = stroke
        val cy = height * 0.5f
        val maxHalf = (cy - stroke * 0.6f).coerceAtLeast(1f)
        val minHalf = maxOf(1.1f, height * 0.045f)

        for (i in 0 until count) {
            val x = step * (i + 0.5f)
            val edgeFade = when {
                i < 4 -> (i + 1) / 5f
                i >= count - 4 -> (count - i) / 5f
                else -> 1f
            }
            val level = if (live) bars[i] else 0f
            val shaped = level * (0.45f + 0.55f * level)
            val half = minHalf + (maxHalf - minHalf) * shaped
            val alphaBase = if (live) (135 + (120 * level).roundToInt()) else 110
            ink.alpha = (alphaBase * edgeFade).roundToInt().coerceIn(28, 255)
            canvas.drawLine(x, cy - half, x, cy + half, ink)
        }
    }
}
