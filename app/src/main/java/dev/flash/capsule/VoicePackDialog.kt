package dev.flash.capsule

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

internal class VoicePackDialog(
    private val host: Activity,
    private val importZip: () -> Unit,
) {
    private val system = SystemVoiceSettings(host)
    private val colorBg = host.getColor(R.color.bg_canvas)
    private val colorCard = host.getColor(R.color.surface_chip)
    private val colorBorder = host.getColor(R.color.surface_chip_stroke)
    private val colorTextPrimary = host.getColor(R.color.text_primary)
    private val colorTextSecondary = host.getColor(R.color.text_secondary)
    private val colorTextMuted = host.getColor(R.color.text_muted)
    private val colorAccent = host.getColor(R.color.accent_blue_dark)
    private val colorAccentSoft = host.getColor(R.color.accent_blue_soft)
    private val colorAccentRipple = Color.parseColor("#33FFFFFF")
    private val colorSoftRipple = host.getColor(R.color.accent_blue_ripple)
    private val colorDanger = host.getColor(R.color.record_cancel)
    private val colorDangerSoft = Color.parseColor("#FBEAE6")
    private val colorDangerRipple = Color.parseColor("#1AB8432E")
    private val colorTrackOff = host.getColor(R.color.divider_subtle)

    private var dialog: AlertDialog? = null
    private var confirmDialog: AlertDialog? = null
    private var updatingUi = false

    private lateinit var tipsText: TextView
    private lateinit var badgeView: TextView
    private lateinit var messageBox: TextView
    private lateinit var progressSection: LinearLayout
    private lateinit var progressPercentView: TextView
    private lateinit var progressFillView: View
    private lateinit var progressRestView: View
    private lateinit var cancelButton: TextView
    private lateinit var installSection: LinearLayout
    private lateinit var downloadButton: TextView
    private lateinit var importButton: TextView
    private lateinit var installedSection: LinearLayout
    private lateinit var enableSubtitleView: TextView
    private lateinit var enableSwitch: Switch
    private lateinit var switchTrackDrawable: GradientDrawable
    private lateinit var switchThumbDrawable: GradientDrawable
    private lateinit var bundledHintView: TextView
    private lateinit var removeButton: TextView

    fun dismiss() { dialog?.dismiss() }

    fun show() {
        if (isHostUnavailable()) return
        val existing = dialog
        if (existing != null && existing.isShowing) {
            render()
            return
        }

        val root = buildContentView()
        val created = AlertDialog.Builder(host)
            .setView(root)
            .create()

        val update = {
            if (dialog === created && created.isShowing && !isHostUnavailable()) render()
        }
        created.setOnDismissListener {
            system.close()
            VoicePack.detach(update)
            confirmDialog?.dismiss()
            confirmDialog = null
            if (dialog === created) {
                dialog = null
            }
        }

        dialog = created
        created.show()
        applyWindowStyle(created, maxWidthDp = 380)

        system.check()
        if (BuildConfig.OFFLINE_ASR) {
            render()
            VoicePack.observe(update)
        }
    }

    private fun buildContentView(): View {
        val compact = isCompactScreen()
        val outerPad = dp(if (compact) 16 else 20)
        val sectionGap = dp(if (compact) 12 else 14)

        val container = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedRect(colorBg, dp(20), colorBorder, dp(1))
            clipToPadding = false
        }

        val scrollView = ScrollView(host).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        val body = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(outerPad, outerPad, outerPad, outerPad)
        }

        // Header
        val header = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleWrap = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val titleView = TextView(host).apply {
            text = if (BuildConfig.OFFLINE_ASR) "离线语音包" else "系统离线转写"
            setTextColor(colorTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 17f else 18f)
            typeface = Typeface.DEFAULT_BOLD
        }

        val badgeRow = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(6)
            }
        }

        badgeView = TextView(host).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(9), dp(3), dp(9), dp(3))
        }
        badgeRow.addView(badgeView)

        titleWrap.addView(titleView)
        titleWrap.addView(badgeRow)

        val closeButton = TextView(host).apply {
            text = "关闭"
            setTextColor(colorTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minHeight = dp(48)
            minWidth = dp(48)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = rippleDrawable(roundedRect(colorCard, dp(24)), colorSoftRipple)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = Gravity.END
                topMargin = dp(12)
            }
            setOnClickListener { dialog?.dismiss() }
        }

        header.addView(titleWrap)
        body.addView(header)
        body.addView(system.card)
        if (!BuildConfig.OFFLINE_ASR) {
            badgeView.visibility = View.GONE
            body.addView(closeButton)
            scrollView.addView(body)
            container.addView(scrollView)
            return container
        }

        // Info Card
        val infoCard = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedRect(colorCard, dp(14), colorBorder, dp(1))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = sectionGap
            }
        }

        val specText = TextView(host).apply {
            text = if (BuildConfig.DOWNLOAD_ASR) "普通话 · 24.18 MiB · Hugging Face" else "普通话 · 24.18 MiB"
            setTextColor(colorTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(dp(2).toFloat(), 1f)
        }

        tipsText = TextView(host).apply {
            setTextColor(colorTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setLineSpacing(dp(3).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(6)
            }
        }

        infoCard.addView(specText)
        infoCard.addView(tipsText)
        body.addView(infoCard)

        // Status Message
        messageBox = TextView(host).apply {
            setTextColor(colorTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setLineSpacing(dp(2).toFloat(), 1f)
            background = roundedRect(colorAccentSoft, dp(10))
            setPadding(dp(12), dp(9), dp(12), dp(9))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = sectionGap
            }
        }
        body.addView(messageBox)

        // Busy Progress Section
        progressSection = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = sectionGap
            }
        }

        val progressHeader = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val progressLabel = TextView(host).apply {
            text = "下载与准备进度"
            setTextColor(colorTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        progressPercentView = TextView(host).apply {
            text = "0%"
            setTextColor(colorAccent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
        }

        progressHeader.addView(progressLabel)
        progressHeader.addView(progressPercentView)

        val progressTrack = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 100f
            background = roundedRect(colorCard, dp(5), colorBorder, dp(1))
            setPadding(dp(1), dp(1), dp(1), dp(1))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(10),
            ).apply {
                topMargin = dp(8)
            }
        }

        progressFillView = View(host).apply {
            background = roundedRect(colorAccent, dp(4))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0f)
        }

        progressRestView = View(host).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 100f)
        }

        progressTrack.addView(progressFillView)
        progressTrack.addView(progressRestView)

        cancelButton = createSecondaryButton("取消操作", colorTextPrimary, colorCard, colorBorder, colorSoftRipple).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(12)
            }
            setOnClickListener {
                VoicePack.cancel()
                render()
            }
        }

        progressSection.addView(progressHeader)
        progressSection.addView(progressTrack)
        progressSection.addView(cancelButton)
        body.addView(progressSection)

        // Not Installed Section
        installSection = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = sectionGap
            }
        }

        downloadButton = createPrimaryButton("下载离线语音包 (24.18 MiB)").apply {
            setOnClickListener {
                VoicePack.download(host)
                render()
            }
        }

        importButton = createSecondaryButton("导入本地 ZIP", colorAccent, colorBg, colorAccent, colorSoftRipple).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(10)
            }
            setOnClickListener {
                dismiss()
                importZip()
            }
        }

        installSection.addView(downloadButton)
        installSection.addView(importButton)
        body.addView(installSection)

        // Installed Section
        installedSection = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = sectionGap
            }
        }

        val toggleRow = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedRect(colorCard, dp(14), colorBorder, dp(1))
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        val toggleTextWrap = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(12)
            }
        }

        val toggleTitle = TextView(host).apply {
            text = "启用应用语音包"
            setTextColor(colorTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = Typeface.DEFAULT_BOLD
        }

        enableSubtitleView = TextView(host).apply {
            setTextColor(colorTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(2)
            }
        }

        toggleTextWrap.addView(toggleTitle)
        toggleTextWrap.addView(enableSubtitleView)

        switchTrackDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(13).toFloat()
            setSize(dp(46), dp(26))
            setColor(colorTrackOff)
        }
        switchThumbDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(dp(22), dp(22))
            setColor(colorBg)
            setStroke(dp(2), colorTrackOff)
        }

        enableSwitch = Switch(host).apply {
            text = ""
            showText = false
            minWidth = 0
            minimumWidth = 0
            contentDescription = "启用离线语音转写"
            minimumHeight = dp(48)
            switchMinWidth = dp(48)
            trackDrawable = switchTrackDrawable
            thumbDrawable = switchThumbDrawable
            setOnCheckedChangeListener { _, isChecked ->
                if (updatingUi) return@setOnCheckedChangeListener
                updateSwitchAppearance(isChecked)
                VoicePack.setEnabled(host, isChecked)
            }
        }

        toggleRow.setOnClickListener { enableSwitch.toggle() }
        toggleRow.addView(toggleTextWrap)
        toggleRow.addView(enableSwitch)

        bundledHintView = TextView(host).apply {
            text = "当前为应用内置语音包，支持随时启用或停用，不支持删除。"
            setTextColor(colorTextMuted)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setLineSpacing(dp(2).toFloat(), 1f)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(10)
            }
        }

        removeButton = createSecondaryButton("删除语音包", colorDanger, colorDangerSoft, colorDanger, colorDangerRipple).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(12)
            }
            setOnClickListener {
                showRemoveConfirmDialog()
            }
        }

        installedSection.addView(toggleRow)
        installedSection.addView(bundledHintView)
        installedSection.addView(removeButton)
        body.addView(installedSection)
        body.addView(closeButton)

        scrollView.addView(body)
        container.addView(scrollView)
        return container
    }

    private fun render() {
        val state = VoicePack.snapshot(host)
        val trimmedMessage = state.message.trim()
        val tip = if (state.installed) "使用应用语音包时，语音在本机转写，不上传录音。"
            else "建议连接 Wi-Fi，下载时请保持应用在前台。转写在本机完成，不上传录音。"
        if (tipsText.text != tip) tipsText.text = tip

        when {
            state.busy -> {
                setBadge("处理中", colorAccent, colorAccentSoft)
                progressSection.visibility = View.VISIBLE
                installSection.visibility = View.GONE
                installedSection.visibility = View.GONE

                val p = state.progress.coerceIn(0, 100)
                progressPercentView.text = "$p%"
                progressFillView.visibility = if (p > 0) View.VISIBLE else View.GONE
                (progressFillView.layoutParams as LinearLayout.LayoutParams).weight = p.toFloat()
                (progressRestView.layoutParams as LinearLayout.LayoutParams).weight = (100 - p).toFloat()
                progressFillView.requestLayout()

                val busyMsg = if (trimmedMessage.isNotEmpty()) trimmedMessage else "正在处理离线语音包…"
                showMessage(busyMsg, colorTextSecondary, colorAccentSoft)
            }

            state.installed -> {
                if (state.bundled) {
                    setBadge(if (state.enabled) "内置 · 已启用" else "内置 · 已停用", colorTextPrimary, colorCard)
                } else {
                    setBadge(if (state.enabled) "已安装 · 已启用" else "已安装 · 已停用", colorAccent, colorAccentSoft)
                }

                progressSection.visibility = View.GONE
                installSection.visibility = View.GONE
                installedSection.visibility = View.VISIBLE

                updatingUi = true
                try {
                    if (enableSwitch.isChecked != state.enabled) {
                        enableSwitch.isChecked = state.enabled
                    }
                    updateSwitchAppearance(state.enabled)
                } finally {
                    updatingUi = false
                }

                enableSubtitleView.text = if (state.enabled) {
                    "可用于本机转写"
                } else {
                    "停用此包，不影响系统转写"
                }

                if (state.bundled) {
                    bundledHintView.visibility = View.VISIBLE
                    removeButton.visibility = View.GONE
                } else {
                    bundledHintView.visibility = View.GONE
                    removeButton.visibility = View.VISIBLE
                }

                if (trimmedMessage.isNotEmpty()) {
                    showMessage(trimmedMessage, colorTextSecondary, colorCard)
                } else {
                    messageBox.visibility = View.GONE
                }
            }

            else -> {
                setBadge("未安装", colorTextSecondary, colorCard)
                progressSection.visibility = View.GONE
                installSection.visibility = View.VISIBLE
                installedSection.visibility = View.GONE

                if (trimmedMessage.startsWith("下载") || trimmedMessage.startsWith("导入") || trimmedMessage.startsWith("存储") || trimmedMessage.startsWith("删除失败")) {
                    downloadButton.text = "重试下载 (24.18 MiB)"
                    showMessage(trimmedMessage, colorDanger, colorDangerSoft)
                } else {
                    downloadButton.text = "下载离线语音包 (24.18 MiB)"
                    if (trimmedMessage.isBlank()) messageBox.visibility = View.GONE
                    else showMessage(trimmedMessage, colorTextSecondary, colorCard)
                }
            }
        }
    }

    private fun showRemoveConfirmDialog() {
        if (isHostUnavailable()) return
        confirmDialog?.dismiss()

        val compact = isCompactScreen()
        val pad = dp(if (compact) 16 else 20)

        val container = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedRect(colorBg, dp(18), colorBorder, dp(1))
        }

        val scroll = ScrollView(host).apply {
            isVerticalScrollBarEnabled = false
        }

        val content = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        val title = TextView(host).apply {
            text = "确认删除离线语音包？"
            setTextColor(colorTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f)
            typeface = Typeface.DEFAULT_BOLD
        }

        val desc = TextView(host).apply {
            text = "已有胶囊和原音会保留。需要时可重新下载或导入 ZIP。"
            setTextColor(colorTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setLineSpacing(dp(3).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(10)
            }
        }

        val actions = LinearLayout(host).apply {
            orientation = if (compact) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(16)
            }
        }

        val cancelBtn = createSecondaryButton("取消", colorTextPrimary, colorCard, colorBorder, colorSoftRipple)
        val confirmBtn = createPrimaryButton("确认删除", colorDanger)

        if (compact) {
            confirmBtn.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            cancelBtn.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(8)
            }
            actions.addView(confirmBtn)
            actions.addView(cancelBtn)
        } else {
            cancelBtn.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
            confirmBtn.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8)
            }
            actions.addView(cancelBtn)
            actions.addView(confirmBtn)
        }

        content.addView(title)
        content.addView(desc)
        content.addView(actions)
        scroll.addView(content)
        container.addView(scroll)

        val created = AlertDialog.Builder(host)
            .setView(container)
            .create()

        cancelBtn.setOnClickListener { created.dismiss() }
        confirmBtn.setOnClickListener {
            created.dismiss()
            VoicePack.remove(host)
            if (dialog?.isShowing == true && !isHostUnavailable()) {
                render()
            }
        }

        created.setOnDismissListener {
            if (confirmDialog === created) {
                confirmDialog = null
            }
        }

        confirmDialog = created
        created.show()
        applyWindowStyle(created, maxWidthDp = 340)
    }

    private fun setBadge(label: String, textColor: Int, bgColor: Int) {
        if (badgeView.text == label) return
        badgeView.text = label
        badgeView.setTextColor(textColor)
        badgeView.background = roundedRect(bgColor, dp(999))
    }

    private fun showMessage(text: String, textColor: Int, bgColor: Int) {
        if (messageBox.visibility == View.VISIBLE && messageBox.text == text) return
        messageBox.text = text
        messageBox.setTextColor(textColor)
        messageBox.background = roundedRect(bgColor, dp(10))
        messageBox.visibility = View.VISIBLE
    }

    private fun updateSwitchAppearance(checked: Boolean) {
        val activeColor = if (checked) colorAccent else colorTrackOff
        switchTrackDrawable.setColor(activeColor)
        switchThumbDrawable.setStroke(dp(2), activeColor)
        enableSwitch.invalidate()
    }

    private fun createPrimaryButton(label: String, fillColor: Int = colorAccent): TextView {
        return TextView(host).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minHeight = dp(44)
            setPadding(dp(16), dp(11), dp(16), dp(11))
            background = rippleDrawable(roundedRect(fillColor, dp(12)), colorAccentRipple)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
    }

    private fun createSecondaryButton(
        label: String,
        textColor: Int,
        fillColor: Int,
        strokeColor: Int,
        rippleColor: Int,
    ): TextView {
        return TextView(host).apply {
            text = label
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minHeight = dp(44)
            setPadding(dp(16), dp(11), dp(16), dp(11))
            background = rippleDrawable(roundedRect(fillColor, dp(12), strokeColor, dp(1)), rippleColor)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
    }

    private fun roundedRect(
        fillColor: Int,
        radiusPx: Int,
        strokeColor: Int = Color.TRANSPARENT,
        strokeWidthPx: Int = 0,
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx.toFloat()
            setColor(fillColor)
            if (strokeWidthPx > 0 && strokeColor != Color.TRANSPARENT) {
                setStroke(strokeWidthPx, strokeColor)
            }
        }
    }

    private fun rippleDrawable(content: GradientDrawable, rippleColor: Int): Drawable {
        return RippleDrawable(ColorStateList.valueOf(rippleColor), content, null)
    }

    private fun applyWindowStyle(target: AlertDialog, maxWidthDp: Int) {
        val window = target.window ?: return
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.decorView.setPadding(0, 0, 0, 0)
        val dm = host.resources.displayMetrics
        val margin = dp(if (dm.widthPixels < dp(340)) 12 else 24)
        val available = (dm.widthPixels - margin * 2).coerceAtLeast(dp(220))
        val targetWidth = minOf(available, dp(maxWidthDp))
        window.setLayout(targetWidth, WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun isCompactScreen(): Boolean {
        val cfg = host.resources.configuration
        val dm = host.resources.displayMetrics
        val widthDp = dm.widthPixels / dm.density
        val heightDp = dm.heightPixels / dm.density
        return widthDp < 360f || heightDp < 520f || cfg.fontScale > 1.15f
    }

    private fun isHostUnavailable(): Boolean {
        return host.isFinishing || host.isDestroyed
    }

    private fun dp(value: Int): Int {
        return (value * host.resources.displayMetrics.density + 0.5f).toInt()
    }
}

