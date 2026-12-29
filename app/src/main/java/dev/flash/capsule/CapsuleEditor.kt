package dev.flash.capsule

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.io.File
import kotlin.math.roundToInt

/** The side editor replaces the whole panel visually, including recycled rows. */
class CapsuleEditor(private val host: Activity) {
    private val dp = host.resources.displayMetrics.density
    private fun px(n: Int) = (dp * n).roundToInt()
    private var dialog: Dialog? = null
    private var confirmDialog: AlertDialog? = null

    // Only plain values cross a configuration change; never retain a view or Activity.
    class Draft(val file: File?, val text: String, val color: Int)
    private var snapshot: (() -> Draft)? = null
    fun retain(): Draft? = if (active) snapshot?.invoke() else null

    val active get() = dialog?.isShowing == true

    fun dismiss() {
        confirmDialog?.dismiss()
        confirmDialog = null
        dialog?.dismiss()
        snapshot = null
        dialog = null
    }

    fun show(anchor: View, file: File?, initial: Int, draft: String = "", restored: Draft? = null, save: (String, Int) -> Boolean) {
        dismiss()
        if (host.isFinishing || host.isDestroyed) return

        val initialColor = initial.coerceIn(PillRow.colors.indices)
        val initialText = file?.let(Transcripts::read) ?: draft
        var index = restored?.color ?: initialColor

        // A refresh can replace every row while the IME is opening. Keep the panel
        // laid out for scroll restoration, but never depend on a particular row staying bound.
        val panelRoot = (host as? PanelActivity)?.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0)
        val backdrop = FrameLayout(host).apply {
            setBackgroundColor(if (host is PanelActivity) 0x26000000 else 0x42000000)
            isClickable = true
        }

        if (panelRoot != null) {
            backdrop.clipChildren = false
            backdrop.clipToPadding = false
        }
        val card = MotionCard(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(12), px(6), px(12), px(2))
            gravity = Gravity.CENTER_HORIZONTAL
            clipToOutline = true
            elevation = px(10).toFloat()
            isClickable = true
        }

        val palette = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
        }

        val inputWell = GradientDrawable().apply {
            setColor(0x1c000000)
            cornerRadius = px(11).toFloat()
            setStroke((0.8f * dp).roundToInt().coerceAtLeast(1), 0x42ffffff)
        }
        val input = EditText(host).apply {
            setText(restored?.text ?: initialText)
            setSelection(length())
            hint = "记下此刻的想法"
            minLines = 2
            maxLines = 5
            setTextColor(Color.WHITE)
            setHintTextColor(0xd8ffffff.toInt())
            background = inputWell
            textCursorDrawable = GradientDrawable().apply {
                setColor(Color.WHITE)
                setSize(px(2).coerceAtLeast(2), px(20))
            }
            setPadding(px(12), px(10), px(12), px(10))
            setLineSpacing(px(2).toFloat(), 1f)
            textSize = 16f
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        }

        val actionButtons = mutableListOf<TextView>()

        fun tint(animate: Boolean = false) {
            card.background = PillRow.cardSurface(host, index, PillRow.CARD_RADIUS)
            PillRow.applyTextShadow(input, index)
            actionButtons.forEach { PillRow.applyTextShadow(it, index) }
            PillRow.selectSwatch(palette, index, animate)
        }

        val original = (anchor as? PillRow)?.cardView ?: (anchor as? PillRow)?.getChildAt(0)
        val anchorScreen = IntArray(2)
        (original ?: anchor).getLocationOnScreen(anchorScreen)
        val anchorWidth = (original ?: anchor).width

        val rootW = anchor.rootView.width.takeIf { it > 0 } ?: host.resources.displayMetrics.widthPixels
        // Use the expanded row margins even when opened from a compact pencil button.
        val panelWidth = ((panelRoot?.width?.takeIf { it > 0 } ?: rootW) - px(18)).coerceIn(px(200), px(402))
        val cardWidth = if (panelRoot != null) panelWidth else minOf(
            rootW - px(24),
            px(340),
            if (anchor is PillRow && anchor.width > px(120)) anchor.width - px(12) else px(340)
        ).coerceAtLeast(px(220))

        PillRow.addSwatches(palette, cardWidth - px(24)) { i ->
            index = i
            tint(true)
        }

        val editorRow = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val divider = View(host).apply { setBackgroundColor(0x48ffffff) }

        card.addView(palette, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        editorRow.addView(
            input,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = px(4)
                bottomMargin = px(10)
                leftMargin = px(2)
                rightMargin = px(2)
            }
        )
        editorRow.addView(
            divider,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (0.6f * dp).roundToInt().coerceAtLeast(1))
        )

        val buttons = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(48)
        }
        editorRow.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(editorRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val cardLp = FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            topMargin = if (panelRoot == null) px(48) else 0
            rightMargin = px(12)
        }
        backdrop.addView(card, cardLp)

        fun isDirty() = draft.isNotEmpty() || input.text.toString() != initialText || index != initialColor

        lateinit var dlg: Dialog

        var motion: EditorMotion? = null
        var leaving = false
        fun closeEditor() {
            if (leaving) return
            leaving = true
            val transition = motion
            if (transition == null) dlg.dismiss() else {
                input.isCursorVisible = false
                host.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(input.windowToken, 0)
                transition.close { dlg.dismiss() }
            }
        }

        fun attemptSave(): Boolean {
            if (leaving) return false
            val value = input.text.toString()
            return when {
                value.isBlank() -> false
                save(value, index) -> {
                    closeEditor()
                    true
                }
                else -> {
                    input.error = "保存失败，请检查存储空间"
                    false
                }
            }
        }

        fun requestClose() {
            if (leaving) return
            if (!isDirty()) {
                closeEditor()
                return
            }
            if (confirmDialog?.isShowing == true) return
            val blank = input.text.isBlank()
            confirmDialog = AlertDialog.Builder(host)
                .setTitle("尚未保存修改")
                .setMessage(if (blank) "内容为空，无法保存，是否放弃当前编辑？" else "是否保存这条胶囊的编辑内容？")
                .apply {
                    if (!blank) setPositiveButton("保存") { _, _ -> attemptSave() }
                }
                .setNegativeButton("继续编辑", null)
                .setNeutralButton("放弃") { _, _ -> closeEditor() }
                .show()
        }

        dlg = object : Dialog(host, R.style.EditorDialogTheme) {
            // Legacy dispatch on API 29–32. API 33+ registers a native dispatcher callback.
            @android.annotation.SuppressLint("GestureBackNavigation")
            override fun onBackPressed() {
                requestClose()
            }
        }.apply {
            setContentView(backdrop)
            setCancelable(false)
            setCanceledOnTouchOutside(false)
            window?.apply {
                setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                clearFlags(
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                        WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or
                        WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION
                )
                addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                @Suppress("DEPRECATION")
                statusBarColor = Color.TRANSPARENT
                @Suppress("DEPRECATION")
                navigationBarColor = Color.TRANSPARENT
                isStatusBarContrastEnforced = false
                isNavigationBarContrastEnforced = false
                if (Build.VERSION.SDK_INT >= 30) {
                    setDecorFitsSystemWindows(false)
                    attributes = attributes.apply {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    }
                } else {
                    attributes = attributes.apply {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                        WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                )
            }
            setOnDismissListener {
                confirmDialog?.dismiss()
                confirmDialog = null
                if (panelRoot == null) anchor.alpha = 1f
                else if (dialog === this || dialog == null) motion?.reset()
                if (dialog === this) { dialog = null; snapshot = null }
                host.getSystemService(InputMethodManager::class.java)
                    ?.hideSoftInputFromWindow(input.windowToken, 0)
            }
        }
        dialog = dlg
        snapshot = { Draft(file, input.text.toString(), index) }

        backdrop.setOnClickListener { requestClose() }

        fun addButton(label: String, bold: Boolean, click: () -> Unit): TextView {
            val btn = TextView(host).apply {
                text = label
                textSize = 14.5f
                gravity = Gravity.CENTER
                minimumHeight = px(48)
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
                setPadding(px(8), px(10), px(8), px(10))
                setTextColor(Color.WHITE)
                paint.isFakeBoldText = bold
                background = PillRow.lightRipple(0x36)
                isClickable = true
                isFocusable = true
                PillRow.asButton(this)
                setOnClickListener { click() }
            }
            actionButtons.add(btn)
            buttons.addView(btn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            return btn
        }

        addButton("取消", false) { requestClose() }
        buttons.addView(
            View(host).apply { setBackgroundColor(0x38ffffff) },
            LinearLayout.LayoutParams((0.6f * dp).roundToInt().coerceAtLeast(1), px(18))
        )
        val saveButton = addButton("保存", true) { attemptSave() }

        fun updateSaveState() {
            val canSave = input.text.isNotBlank()
            saveButton.isEnabled = canSave
            saveButton.alpha = if (canSave) 1f else 0.42f
        }
        updateSaveState()
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (input.error != null) input.error = null
                updateSaveState()
            }
        })

        tint()

        var compactMode = false
        var repositionPosted = false

        fun applyCompactMode(compact: Boolean) {
            compactMode = compact
            palette.visibility = if (compact) View.GONE else View.VISIBLE
            divider.visibility = if (compact) View.GONE else View.VISIBLE
            editorRow.orientation = if (compact) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            editorRow.gravity = if (compact) Gravity.CENTER_VERTICAL else Gravity.CENTER_HORIZONTAL
            if (compact) {
                card.setPadding(px(10), px(6), px(6), px(6))
                input.minLines = 1
                input.setPadding(px(10), px(8), px(10), px(8))
                input.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = px(6)
                }
                buttons.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                actionButtons.forEach { btn ->
                    btn.minWidth = px(52)
                    btn.setPadding(px(10), px(10), px(10), px(10))
                    btn.layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
            } else {
                card.setPadding(px(12), px(6), px(12), px(2))
                input.minLines = 2
                input.setPadding(px(12), px(10), px(12), px(10))
                input.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = px(4)
                    bottomMargin = px(10)
                    leftMargin = px(2)
                    rightMargin = px(2)
                }
                buttons.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                actionButtons.forEach { btn ->
                    btn.minWidth = 0
                    btn.setPadding(px(8), px(10), px(8), px(10))
                    btn.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
            }
        }

        fun reposition() {
            if (leaving) return
            val boxW = backdrop.width - backdrop.paddingLeft - backdrop.paddingRight
            val boxH = backdrop.height - backdrop.paddingTop - backdrop.paddingBottom
            if (boxW <= 0 || boxH <= 0) return

            val wantCompact = if (compactMode) boxH < px(204) else boxH < px(188)
            if (wantCompact != compactMode) {
                applyCompactMode(wantCompact)
            }

            if (compactMode) {
                val compactLines = if (boxH >= px(108)) 2 else 1
                val lineH = input.lineHeight.takeIf { it > 0 } ?: px(22)
                val lineCap = lineH * compactLines + input.paddingTop + input.paddingBottom
                val allowedInputH = minOf(lineCap, (boxH - px(24)).coerceAtLeast(px(40)))
                if (input.maxHeight != allowedInputH) input.maxHeight = allowedInputH
            } else {
                val chromeH = (palette.height.takeIf { it > 0 } ?: px(46)) +
                    (buttons.height.takeIf { it > 0 } ?: px(48)) + px(38)
                val fiveLineCap = if (input.lineHeight > 0) {
                    input.lineHeight * 5 + input.paddingTop + input.paddingBottom
                } else {
                    px(152)
                }
                val allowedInputH = minOf(fiveLineCap, (boxH - chromeH - px(24)).coerceAtLeast(px(56)))
                if (input.maxHeight != allowedInputH) input.maxHeight = allowedInputH
            }

            val fitWidth = if (compactMode) {
                minOf(maxOf(cardWidth, px(480)), (boxW - px(16)).coerceAtLeast(px(220)))
            } else {
                minOf(cardWidth, (boxW - px(16)).coerceAtLeast(px(200)))
            }

            val boxScreen = IntArray(2)
            backdrop.getLocationOnScreen(boxScreen)
            if (panelRoot == null && original != null && original.isAttachedToWindow) {
                original.getLocationOnScreen(anchorScreen)
            }
            val boxTop = boxScreen[1] + backdrop.paddingTop
            val boxRightEdge = boxScreen[0] + backdrop.width - backdrop.paddingRight
            val cardH = card.height.takeIf { it > 0 } ?: if (compactMode) px(64) else px(216)
            val edgeMargin = if (compactMode) {
                if (boxH < px(130)) px(4) else px(8)
            } else {
                px(12)
            }
            val minTop = edgeMargin
            val maxTop = (boxH - cardH - edgeMargin).coerceAtLeast(minTop)
            val preferredTop = if (panelRoot != null && original != null && anchorWidth > 0 && !compactMode)
                anchorScreen[1] - boxTop else (boxH - cardH) / 2
            val clampedTop = preferredTop.coerceIn(minTop, maxTop)
            val targetRight = if (compactMode) {
                ((boxW - fitWidth) / 2).coerceAtLeast(px(8))
            } else if (host is PanelActivity) {
                if (original != null && anchorWidth > 0) {
                    (boxRightEdge - (anchorScreen[0] + anchorWidth)).coerceIn(px(8), (boxW - fitWidth).coerceAtLeast(px(8)))
                } else {
                    px(14)
                }
            } else {
                ((boxW - fitWidth) / 2).coerceAtLeast(px(12))
            }
            val lp = card.layoutParams as FrameLayout.LayoutParams
            val margin = if (panelRoot == null) clampedTop else 0
            motion?.targetTop = clampedTop
            if (lp.width != fitWidth || lp.topMargin != margin || lp.rightMargin != targetRight) {
                lp.width = fitWidth
                lp.topMargin = margin
                lp.rightMargin = targetRight
                lp.marginEnd = targetRight
                card.layoutParams = lp
            }
            if (panelRoot == null && original != null) {
                val anchorTop = anchorScreen[1] - boxTop
                val anchorHeight = original.height.takeIf { it > 0 } ?: anchor.height.coerceAtLeast(1)
                val overlaps = anchorTop < clampedTop + cardH && anchorTop + anchorHeight > clampedTop
                anchor.alpha = if (overlaps) 0f else 0.35f
            }
        }

        fun scheduleReposition() {
            if (panelRoot != null) {
                repositionPosted = true
                backdrop.invalidate()
                return
            }
            if (card.isInLayout || backdrop.isInLayout) {
                if (!repositionPosted) {
                    repositionPosted = true
                    backdrop.post {
                        repositionPosted = false
                        if (dlg.isShowing) reposition()
                    }
                }
            } else {
                reposition()
            }
        }

        if (Build.VERSION.SDK_INT >= 30) {
            backdrop.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or
                        WindowInsets.Type.displayCutout() or
                        WindowInsets.Type.ime()
                )
                if (v.paddingLeft != bars.left || v.paddingTop != bars.top ||
                    v.paddingRight != bars.right || v.paddingBottom != bars.bottom
                ) {
                    v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                }
                scheduleReposition()
                WindowInsets.CONSUMED
            }
        }

        backdrop.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> scheduleReposition() }
        card.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> scheduleReposition() }

        if (panelRoot != null) {
            backdrop.viewTreeObserver.addOnPreDrawListener {
                if (repositionPosted && !leaving) {
                    repositionPosted = false
                    reposition()
                }
                !card.isLayoutRequested
            }
        }
        dlg.show()
        if (panelRoot != null) motion = EditorMotion(panelRoot, original, card, restored != null)
        dlg.window?.let { w ->
            val lightBars = host !is PanelActivity
            if (Build.VERSION.SDK_INT >= 30) {
                val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                w.insetsController?.setSystemBarsAppearance(if (lightBars) mask else 0, mask)
            } else {
                @Suppress("DEPRECATION")
                var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                if (lightBars) {
                    @Suppress("DEPRECATION")
                    flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                }
                @Suppress("DEPRECATION")
                w.decorView.systemUiVisibility = flags
            }
        }
        // Newer Android releases can route system back around Dialog.onBackPressed.
        if (Build.VERSION.SDK_INT >= 33) {
            dlg.onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT
            ) { requestClose() }
        }
        if (panelRoot == null) {
            card.alpha = 0f
            card.scaleY = 0.96f
            card.animate().alpha(1f).scaleY(1f).setDuration(140)
                .setInterpolator(DecelerateInterpolator()).start()
        }
        input.requestFocus()
        input.post {
            if (dlg.isShowing) {
                host.getSystemService(InputMethodManager::class.java)
                    ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }
}
