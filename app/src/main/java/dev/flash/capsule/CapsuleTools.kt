package dev.flash.capsule

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

class CapsuleTools(private val host: Activity) {

    private var activeDialog: AlertDialog? = null

    fun button(): Button {
        val stroke = (0.8f * density).roundToInt().coerceAtLeast(1)
        return Button(host, null, android.R.attr.borderlessButtonStyle).apply {
            text = "设置"
            isAllCaps = false
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(host.getColor(R.color.text_secondary))
            gravity = Gravity.CENTER
            minWidth = dp(52)
            minimumWidth = dp(52)
            minHeight = dp(44)
            minimumHeight = dp(44)
            setPadding(dp(13), dp(8), dp(13), dp(8))
            background = pillDrawable(
                fillColor = host.getColor(R.color.surface_chip),
                strokeColor = host.getColor(R.color.surface_chip_stroke),
                strokeWidth = stroke,
                rippleColor = host.getColor(R.color.ripple_neutral)
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(8)
            }
        }
    }

    fun menu(select: (Int) -> Unit) {
        if (!canShowDialog()) return
        val builder = AlertDialog.Builder(host)
        val dialogContext = builder.context
        val palette = resolvePalette(dialogContext)

        val adapter = object : BaseAdapter() {
            override fun getCount(): Int = MENU_ITEMS.size
            override fun getItem(position: Int): MenuEntry = MENU_ITEMS[position]
            override fun getItemId(position: Int): Long = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val holder: MenuHolder
                val row: LinearLayout
                if (convertView is LinearLayout && convertView.tag is MenuHolder) {
                    row = convertView
                    holder = convertView.tag as MenuHolder
                } else {
                    row = LinearLayout(dialogContext).apply {
                        orientation = LinearLayout.VERTICAL
                    }
                    val divider = hairline(dialogContext, palette.divider)
                    val content = LinearLayout(dialogContext).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = dp(56)
                        setPadding(dp(24), dp(12), dp(24), dp(12))
                    }
                    val title = TextView(dialogContext).apply {
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                        setTextColor(palette.primaryText)
                    }
                    val summary = TextView(dialogContext).apply {
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        setTextColor(palette.secondaryText)
                        setLineSpacing(0f, 1.15f)
                    }
                    content.addView(
                        title,
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    )
                    content.addView(
                        summary,
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply {
                            topMargin = dp(2)
                        }
                    )
                    row.addView(
                        divider,
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            (0.75f * density).roundToInt().coerceAtLeast(1)
                        ).apply {
                            marginStart = dp(24)
                            marginEnd = dp(24)
                        }
                    )
                    row.addView(
                        content,
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    )
                    holder = MenuHolder(divider, title, summary)
                    row.tag = holder
                }
                val item = MENU_ITEMS[position]
                holder.divider.visibility = if (position == 0) View.GONE else View.VISIBLE
                holder.title.text = item.title
                holder.summary.text = item.summary
                return row
            }
        }

        val dialog = builder
            .setTitle("设置与管理")
            .setAdapter(adapter) { dialogInterface, which ->
                dialogInterface.dismiss()
                if (which in MENU_ITEMS.indices) {
                    select(which)
                }
            }
            .setNegativeButton("取消", null)
            .create()
        showDialog(dialog)
    }

    fun batch(labels: List<String>, archived: Boolean, apply: (Int, List<Int>) -> Unit) {
        if (!canShowDialog()) return
        if (labels.isEmpty()) {
            val emptyDialog = AlertDialog.Builder(host)
                .setTitle("批量整理")
                .setMessage("当前列表没有可整理的胶囊。")
                .setPositiveButton("知道了", null)
                .create()
            showDialog(emptyDialog)
            return
        }

        val builder = AlertDialog.Builder(host)
        val dialogContext = builder.context
        val palette = resolvePalette(dialogContext)
        val checked = BooleanArray(labels.size)
        var selectedCount = 0

        val formatted = Array(labels.size) { index ->
            formatLabel(labels[index], index)
        }

        val titleView = TextView(dialogContext).apply {
            text = "批量整理"
            typeface = Typeface.DEFAULT_BOLD
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(palette.primaryText)
        }
        val countView = TextView(dialogContext).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(palette.secondaryText)
        }
        val titleColumn = LinearLayout(dialogContext).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                titleView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            addView(
                countView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(2)
                }
            )
        }

        val toggleAllButton = actionPillButton(
            context = dialogContext,
            label = "全选",
            fillColor = palette.neutralFill,
            strokeColor = palette.neutralStroke,
            textColor = palette.neutralText,
            rippleColor = palette.ripple,
            bold = false
        )

        val headerRow = LinearLayout(dialogContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(16), dp(16), dp(12))
            addView(
                titleColumn,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            addView(
                toggleAllButton,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(12)
                }
            )
        }

        val header = LinearLayout(dialogContext).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                headerRow,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            addView(
                hairline(dialogContext, palette.divider),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
            )
        }

        val checkTint = ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_checked),
                intArrayOf()
            ),
            intArrayOf(palette.checkActive, palette.secondaryText)
        )

        val adapter = object : BaseAdapter() {
            override fun getCount(): Int = formatted.size
            override fun getItem(position: Int): String = formatted[position]
            override fun getItemId(position: Int): Long = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val holder: BatchRowHolder
                val container: LinearLayout
                if (convertView is LinearLayout && convertView.tag is BatchRowHolder) {
                    container = convertView
                    holder = convertView.tag as BatchRowHolder
                } else {
                    container = LinearLayout(dialogContext).apply {
                        orientation = LinearLayout.HORIZONTAL
                        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        setPadding(dp(12), dp(2), dp(12), dp(2))
                    }
                    val cardFill = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(Color.TRANSPARENT)
                    }
                    val rippleMask = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(Color.WHITE)
                    }
                    val card = LinearLayout(dialogContext).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        isDuplicateParentStateEnabled = true
                        minimumHeight = dp(52)
                        setPadding(dp(12), dp(10), dp(14), dp(10))
                        background = RippleDrawable(
                            ColorStateList.valueOf(palette.ripple),
                            cardFill,
                            rippleMask
                        )
                    }
                    val box = CheckBox(dialogContext).apply {
                        isClickable = false
                        isFocusable = false
                        isFocusableInTouchMode = false
                        isDuplicateParentStateEnabled = false
                        background = null
                        minWidth = 0
                        minimumWidth = 0
                        minHeight = 0
                        minimumHeight = 0
                        setPadding(0, 0, 0, 0)
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        buttonTintList = checkTint
                    }
                    val labelView = TextView(dialogContext).apply {
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                        setTextColor(palette.primaryText)
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setLineSpacing(0f, 1.15f)
                    }
                    card.addView(
                        box,
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    )
                    card.addView(
                        labelView,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginStart = dp(10)
                        }
                    )
                    container.addView(
                        card,
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    )
                    holder = BatchRowHolder(cardFill, box, labelView)
                    container.tag = holder
                    container.accessibilityDelegate = object : View.AccessibilityDelegate() {
                        override fun onInitializeAccessibilityNodeInfo(
                            hostView: View,
                            info: AccessibilityNodeInfo
                        ) {
                            super.onInitializeAccessibilityNodeInfo(hostView, info)
                            info.isCheckable = true
                            info.isChecked = holder.checked
                        }
                    }
                }
                bindBatchRow(holder, formatted[position], checked[position], palette)
                return container
            }
        }

        val listView = ListView(dialogContext).apply {
            this.adapter = adapter
            divider = null
            dividerHeight = 0
            clipToPadding = false
            isFocusableInTouchMode = false
            setPadding(0, dp(6), 0, dp(6))
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            selector = GradientDrawable().apply { setColor(Color.TRANSPARENT) }
        }

        val archiveStyle = PillStyle(palette.accentBar, palette.accentBar, Color.WHITE)
        val shareStyle = PillStyle(palette.neutralFill, palette.neutralStroke, palette.neutralText)
        val trashStyle = PillStyle(palette.dangerFill, palette.dangerStroke, palette.dangerText)

        val archiveButton = actionPillButton(
            context = dialogContext,
            label = if (archived) "恢复" else "归档",
            fillColor = archiveStyle.fill,
            strokeColor = archiveStyle.stroke,
            textColor = archiveStyle.text,
            rippleColor = palette.ripple,
            bold = true
        )
        val shareButton = actionPillButton(
            context = dialogContext,
            label = "分享文字",
            fillColor = shareStyle.fill,
            strokeColor = shareStyle.stroke,
            textColor = shareStyle.text,
            rippleColor = palette.ripple,
            bold = false
        )
        val trashButton = actionPillButton(
            context = dialogContext,
            label = "移入回收站",
            fillColor = trashStyle.fill,
            strokeColor = trashStyle.stroke,
            textColor = trashStyle.text,
            rippleColor = palette.ripple,
            bold = false
        )

        val actionBar = FlowRow(dialogContext, hGap = dp(8), vGap = dp(8)).apply {
            setPadding(dp(16), dp(12), dp(16), dp(8))
            addView(archiveButton)
            addView(shareButton)
            addView(trashButton)
        }

        val footer = LinearLayout(dialogContext).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                hairline(dialogContext, palette.divider),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
            )
            addView(
                actionBar,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        fun syncState() {
            val allSelected = selectedCount == labels.size
            countView.text = host.getString(R.string.selection_count, selectedCount, labels.size)
            val hasSelection = selectedCount > 0
            countView.setTextColor(if (hasSelection) palette.accentText else palette.secondaryText)
            countView.typeface = if (hasSelection) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            toggleAllButton.text = if (allSelected) "取消全选" else "全选"
            setButtonActive(archiveButton, hasSelection, archiveStyle, palette)
            setButtonActive(shareButton, hasSelection, shareStyle, palette)
            setButtonActive(trashButton, hasSelection, trashStyle, palette)
        }

        listView.setOnItemClickListener { _, view, position, _ ->
            if (position !in checked.indices) return@setOnItemClickListener
            val nowChecked = !checked[position]
            checked[position] = nowChecked
            selectedCount += if (nowChecked) 1 else -1
            val holder = view?.tag as? BatchRowHolder
            if (holder != null) {
                bindBatchRow(holder, formatted[position], nowChecked, palette)
            } else {
                adapter.notifyDataSetChanged()
            }
            syncState()
        }

        toggleAllButton.setOnClickListener {
            val target = selectedCount != labels.size
            checked.fill(target)
            selectedCount = if (target) labels.size else 0
            adapter.notifyDataSetChanged()
            syncState()
        }

        val fallbackMaxHeight = (host.resources.displayMetrics.heightPixels * 0.48f)
            .roundToInt()
            .coerceAtLeast(dp(140))
        val root = BatchContainer(dialogContext, header, listView, footer, fallbackMaxHeight)

        var dialogRef: AlertDialog? = null
        fun dispatch(action: Int) {
            if (selectedCount <= 0) return
            val selected = ArrayList<Int>(selectedCount)
            for (i in checked.indices) {
                if (checked[i]) selected.add(i)
            }
            if (selected.isEmpty()) return
            dialogRef?.dismiss()
            apply(action, selected)
        }

        archiveButton.setOnClickListener { dispatch(0) }
        shareButton.setOnClickListener { dispatch(1) }
        trashButton.setOnClickListener { dispatch(2) }

        syncState()

        val dialog = builder
            .setView(root)
            .setNegativeButton("取消", null)
            .create()
        dialogRef = dialog
        showDialog(dialog)
    }

    fun help() {
        if (!canShowDialog()) return
        val builder = AlertDialog.Builder(host)
        val dialogContext = builder.context
        val palette = resolvePalette(dialogContext)

        val content = LinearLayout(dialogContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(8))
        }

        content.addView(
            helpSectionCard(dialogContext, "快捷手势与编辑", HELP_GESTURES, palette),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        content.addView(
            helpSectionCard(dialogContext, "隐私与本机数据", HELP_PRIVACY, palette),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        )

        val scroll = ScrollView(dialogContext).apply {
            setPadding(0, dp(8), 0, dp(8))
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(10))
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(
                content,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val dialog = builder
            .setTitle("使用帮助")
            .setView(scroll)
            .setPositiveButton("知道了", null)
            .create()
        showDialog(dialog)
    }

    private fun helpSectionCard(
        context: Context,
        heading: String,
        entries: Array<HelpEntry>,
        palette: Palette
    ): LinearLayout {
        val stroke = (0.8f * density).roundToInt().coerceAtLeast(1)
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(palette.cardFill)
                setStroke(stroke, palette.cardStroke)
            }
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val bar = View(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(4).toFloat()
                setColor(palette.accentBar)
            }
        }
        val headingView = TextView(context).apply {
            text = heading
            typeface = Typeface.DEFAULT_BOLD
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(palette.primaryText)
        }
        header.addView(bar, LinearLayout.LayoutParams(dp(3), dp(14)))
        header.addView(
            headingView,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8)
            }
        )
        card.addView(
            header,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        )

        for (i in entries.indices) {
            if (i > 0) {
                card.addView(
                    hairline(context, palette.divider),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                        topMargin = dp(8)
                        bottomMargin = dp(8)
                    }
                )
            }
            val entry = entries[i]
            val title = TextView(context).apply {
                text = entry.title
                typeface = Typeface.DEFAULT_BOLD
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(palette.primaryText)
            }
            val body = TextView(context).apply {
                text = entry.body
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(palette.secondaryText)
                setLineSpacing(0f, 1.25f)
            }
            card.addView(
                title,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            card.addView(
                body,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(2)
                }
            )
        }
        return card
    }

    private fun bindBatchRow(
        holder: BatchRowHolder,
        text: String,
        isChecked: Boolean,
        palette: Palette
    ) {
        holder.checked = isChecked
        holder.box.isChecked = isChecked
        holder.label.text = text
        holder.cardFill.setColor(if (isChecked) palette.checkedRowBg else Color.TRANSPARENT)
    }

    private fun actionPillButton(
        context: Context,
        label: String,
        fillColor: Int,
        strokeColor: Int,
        textColor: Int,
        rippleColor: Int,
        bold: Boolean
    ): Button {
        val stroke = (0.8f * density).roundToInt().coerceAtLeast(1)
        return Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            text = label
            isAllCaps = false
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(textColor)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minWidth = dp(52)
            minimumWidth = dp(52)
            minHeight = dp(44)
            minimumHeight = dp(44)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = pillDrawable(fillColor, strokeColor, stroke, rippleColor)
        }
    }

    private fun setButtonActive(button: Button, active: Boolean, activeStyle: PillStyle, palette: Palette) {
        val stroke = (0.8f * density).roundToInt().coerceAtLeast(1)
        button.isEnabled = active
        button.alpha = 1f
        if (active) {
            button.setTextColor(activeStyle.text)
            button.background = pillDrawable(activeStyle.fill, activeStyle.stroke, stroke, palette.ripple)
        } else {
            button.setTextColor(palette.disabledText)
            button.background = pillDrawable(palette.disabledFill, palette.disabledStroke, stroke, 0)
        }
    }

    private fun hairline(context: Context, color: Int): View =
        View(context).apply { setBackgroundColor(color) }

    private fun pillDrawable(
        fillColor: Int,
        strokeColor: Int,
        strokeWidth: Int,
        rippleColor: Int
    ): RippleDrawable {
        val shape = GradientDrawable().apply {
            cornerRadius = dp(100).toFloat()
            setColor(fillColor)
            if (strokeColor != 0) setStroke(strokeWidth, strokeColor)
        }
        return RippleDrawable(ColorStateList.valueOf(rippleColor), shape, null)
    }

    private fun canShowDialog(): Boolean = !host.isFinishing && !host.isDestroyed

    private fun showDialog(dialog: AlertDialog) {
        activeDialog?.let { previous ->
            if (previous.isShowing) {
                runCatching { previous.dismiss() }
            }
        }
        activeDialog = dialog
        dialog.setOnDismissListener {
            if (activeDialog === dialog) activeDialog = null
        }
        dialog.show()
    }

    private fun resolvePalette(context: Context) = with(context) {
        Palette(
            primaryText = getColor(R.color.text_primary),
            secondaryText = getColor(R.color.text_secondary),
            divider = getColor(R.color.surface_chip_stroke),
            cardFill = getColor(R.color.bg_canvas),
            cardStroke = getColor(R.color.surface_chip_stroke),
            accentBar = getColor(R.color.accent_blue),
            accentText = getColor(R.color.accent_blue_dark),
            neutralFill = getColor(R.color.surface_chip),
            neutralStroke = getColor(R.color.surface_chip_stroke),
            neutralText = getColor(R.color.text_primary),
            dangerFill = 0xFFFDEEEC.toInt(),
            dangerStroke = 0xFFF2D0CB.toInt(),
            dangerText = getColor(R.color.record_cancel),
            disabledFill = getColor(R.color.bg_canvas),
            disabledStroke = getColor(R.color.surface_chip_stroke),
            disabledText = 0xFF738198.toInt(),
            checkedRowBg = getColor(R.color.accent_blue_soft),
            checkActive = getColor(R.color.accent_blue_dark),
            ripple = getColor(R.color.accent_blue_ripple)
        )
    }

    private fun formatLabel(raw: String, index: Int): String {
        val sb = StringBuilder(raw.length)
        var lastSpace = true
        for (ch in raw) {
            if (ch.isWhitespace()) {
                if (!lastSpace) {
                    sb.append(' ')
                    lastSpace = true
                }
            } else {
                sb.append(ch)
                lastSpace = false
            }
        }
        val clean = sb.toString().trim()
        return clean.ifEmpty { "第 ${index + 1} 条胶囊" }
    }

    private val density: Float
        get() = host.resources.displayMetrics.density

    private fun dp(value: Int): Int = (value * density).roundToInt()

    private class MenuEntry(val title: String, val summary: String)
    private class HelpEntry(val title: String, val body: String)
    private class MenuHolder(val divider: View, val title: TextView, val summary: TextView)
    private class PillStyle(val fill: Int, val stroke: Int, val text: Int)
    private class BatchRowHolder(
        val cardFill: GradientDrawable,
        val box: CheckBox,
        val label: TextView,
        var checked: Boolean = false
    )

    private class Palette(
        val primaryText: Int,
        val secondaryText: Int,
        val divider: Int,
        val cardFill: Int,
        val cardStroke: Int,
        val accentBar: Int,
        val accentText: Int,
        val neutralFill: Int,
        val neutralStroke: Int,
        val neutralText: Int,
        val dangerFill: Int,
        val dangerStroke: Int,
        val dangerText: Int,
        val disabledFill: Int,
        val disabledStroke: Int,
        val disabledText: Int,
        val checkedRowBg: Int,
        val checkActive: Int,
        val ripple: Int
    )

    private class BatchContainer(
        context: Context,
        private val header: View,
        private val listView: ListView,
        private val footer: View,
        private val fallbackListMaxHeight: Int
    ) : ViewGroup(context) {

        init {
            addView(header)
            addView(listView)
            addView(footer)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val widthMode = MeasureSpec.getMode(widthMeasureSpec)
            val widthSize = MeasureSpec.getSize(widthMeasureSpec)
            val heightMode = MeasureSpec.getMode(heightMeasureSpec)
            val heightSize = MeasureSpec.getSize(heightMeasureSpec)

            val childWidthSpec = if (widthMode == MeasureSpec.UNSPECIFIED) {
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            } else {
                MeasureSpec.makeMeasureSpec(widthSize, MeasureSpec.EXACTLY)
            }
            val unspecHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)

            header.measure(childWidthSpec, unspecHeight)
            footer.measure(childWidthSpec, unspecHeight)

            val fixedHeight = header.measuredHeight + footer.measuredHeight
            val maxListHeight = if (heightMode == MeasureSpec.UNSPECIFIED) {
                fallbackListMaxHeight
            } else {
                (heightSize - fixedHeight).coerceAtLeast(0)
            }
            listView.measure(
                childWidthSpec,
                MeasureSpec.makeMeasureSpec(maxListHeight, MeasureSpec.AT_MOST)
            )

            val measuredW = if (widthMode == MeasureSpec.UNSPECIFIED) {
                maxOf(header.measuredWidth, listView.measuredWidth, footer.measuredWidth)
            } else {
                widthSize
            }
            val desiredH = fixedHeight + listView.measuredHeight
            val measuredH = when (heightMode) {
                MeasureSpec.EXACTLY -> heightSize
                MeasureSpec.AT_MOST -> desiredH.coerceAtMost(heightSize)
                else -> desiredH
            }
            setMeasuredDimension(measuredW, measuredH)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val width = r - l
            var top = 0
            header.layout(0, top, width, top + header.measuredHeight)
            top += header.measuredHeight
            val footerH = footer.measuredHeight
            val listBottom = (b - t - footerH).coerceAtLeast(top)
            listView.layout(0, top, width, listBottom)
            footer.layout(0, listBottom, width, listBottom + footerH)
        }
    }

    private class FlowRow(
        context: Context,
        private val hGap: Int,
        private val vGap: Int
    ) : ViewGroup(context) {

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val maxWidth = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
                Int.MAX_VALUE
            } else {
                (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight).coerceAtLeast(0)
            }
            val childWidthSpec = if (maxWidth == Int.MAX_VALUE) {
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            } else {
                MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST)
            }
            val childHeightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)

            var lineWidth = 0
            var lineHeight = 0
            var totalWidth = 0
            var totalHeight = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == View.GONE) continue
                child.measure(childWidthSpec, childHeightSpec)
                val cw = child.measuredWidth
                val ch = child.measuredHeight
                val nextWidth = if (lineWidth == 0) cw else lineWidth + hGap + cw
                if (lineWidth > 0 && nextWidth > maxWidth) {
                    totalWidth = maxOf(totalWidth, lineWidth)
                    totalHeight += lineHeight + vGap
                    lineWidth = cw
                    lineHeight = ch
                } else {
                    lineWidth = nextWidth
                    lineHeight = maxOf(lineHeight, ch)
                }
            }
            totalWidth = maxOf(totalWidth, lineWidth)
            totalHeight += lineHeight

            setMeasuredDimension(
                resolveSize(totalWidth + paddingLeft + paddingRight, widthMeasureSpec),
                resolveSize(totalHeight + paddingTop + paddingBottom, heightMeasureSpec)
            )
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val availWidth = (r - l - paddingLeft - paddingRight).coerceAtLeast(0)
            var x = paddingLeft
            var y = paddingTop
            var lineHeight = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == View.GONE) continue
                val cw = child.measuredWidth
                val ch = child.measuredHeight
                if (x > paddingLeft && x - paddingLeft + cw > availWidth) {
                    x = paddingLeft
                    y += lineHeight + vGap
                    lineHeight = 0
                }
                child.layout(x, y, x + cw, y + ch)
                x += cw + hGap
                lineHeight = maxOf(lineHeight, ch)
            }
        }
    }

    private companion object {
        private val MENU_ITEMS = arrayOf(
            MenuEntry("批量整理", "多选归档、恢复、分享或移入回收站"),
            MenuEntry("添加图片", "选取本机图片保存为胶囊"),
            MenuEntry("导出本地备份", "将胶囊内容导出到本机文件"),
            MenuEntry("从备份恢复", "从本机备份文件还原胶囊"),
            MenuEntry("回收站", "查看或恢复已移入回收站的胶囊"),
            MenuEntry("使用帮助", "按键、手势与本机保存上手指南")
        ) + (if (BuildConfig.OFFLINE_ASR) arrayOf(
            MenuEntry("离线语音包", if (BuildConfig.DOWNLOAD_ASR) "下载、导入或管理普通话转写" else "管理内置的普通话转写")
        ) else arrayOf(MenuEntry("系统离线转写", "检查本机普通话识别能力")))

        private val HELP_GESTURES = arrayOf(
            HelpEntry("长按音量＋速记", "全局长按音量＋录音需由用户手动在系统无障碍设置中开启。"),
            HelpEntry("侧边左拉与右滑收起", "开启侧边入口后，从屏幕右侧短条向左拉即可呼出胶囊，向右滑动或轻点空白处收起。"),
            HelpEntry("左滑归档", "在列表中向左滑动单条胶囊即可快速归档；在归档或回收站中左滑可恢复。"),
            HelpEntry("长按菜单与拖动排序", "长按胶囊可打开更多操作菜单，也可按住拖动上下调整排列顺序。"),
            HelpEntry("编辑正文", "展开胶囊或从长按菜单进入即可随时补充、修改正文内容。")
        )

        private val HELP_PRIVACY = arrayOf(
            HelpEntry("仅本机保存", "所有语音、图片与文字均只保存在当前设备本地，不上传云端。"),
            HelpEntry("导出文件不加密", "导出的本地备份文件未加密，包含个人记录，请自行妥善保管。"),
            HelpEntry("日历手动确认", "添加到系统日历时仅跳转预填，须由用户手动确认保存，不会静默写入。")
        )
    }
}
