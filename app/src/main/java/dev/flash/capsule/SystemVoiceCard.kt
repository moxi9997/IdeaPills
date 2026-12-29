package dev.flash.capsule

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

internal class SystemVoiceCard(host: Activity) : LinearLayout(host) {
    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()
    private val titleView = TextView(host).apply {
        textSize = 15f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(host.getColor(R.color.text_primary))
    }
    private val detailView = TextView(host).apply {
        textSize = 13.5f; setTextColor(host.getColor(R.color.text_secondary))
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) }
    }
    private val actionBtn = Button(host).apply {
        val tv = TypedValue().also { host.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }
        if (tv.resourceId != 0) setBackgroundResource(tv.resourceId) else background = null
        setAllCaps(false); setSingleLine(false); textSize = 14f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(host.getColor(R.color.accent_blue_dark))
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        minHeight = dp(48); minimumHeight = dp(48); minWidth = dp(48)
        setPadding(0, dp(8), dp(12), dp(8))
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) }
    }

    init {
        orientation = VERTICAL
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(12), 0, dp(12)) }
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(host.getColor(R.color.surface_chip)) }
        addView(titleView); addView(detailView); addView(actionBtn)
        render("系统离线识别", "检查中", null) {}
    }

    fun render(title: String, detail: String, action: String?, click: () -> Unit) {
        titleView.text = title; detailView.text = detail
        val show = !action.isNullOrBlank()
        actionBtn.visibility = if (show) View.VISIBLE else View.GONE
        actionBtn.text = action.orEmpty()
        actionBtn.setOnClickListener(if (show) View.OnClickListener { click() } else null)
    }
}
