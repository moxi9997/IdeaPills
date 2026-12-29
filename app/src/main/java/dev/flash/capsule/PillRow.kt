package dev.flash.capsule

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import android.widget.*
import java.io.File
import kotlin.math.roundToInt

enum class PillAction { TOGGLE, PLAY, EDIT, COPY, MORE, ARCHIVE, COLOR, DRAG }

class PillRow(context: Context) : FrameLayout(context) {
    companion object {
        // Refined 2017 Smartisan 5-color jewel palette, tuned for luminous depth and higher white-text contrast.
        // A narrow top highlight leaves the body dark enough for white text.
        private val tones = arrayOf(
            intArrayOf(0xff6e9af8.toInt(), 0xff426fdd.toInt(), 0xff3b66d6.toInt(), 0xff3157be.toInt(), 0xff294aa8.toInt()),
            intArrayOf(0xfff0747d.toInt(), 0xffca414f.toInt(), 0xffc43b48.toInt(), 0xffae303d.toInt(), 0xff982733.toInt()),
            intArrayOf(0xfff2a038.toInt(), 0xffbc580d.toInt(), 0xffb6510a.toInt(), 0xffa7480a.toInt(), 0xff923d08.toInt()),
            intArrayOf(0xff45b57e.toInt(), 0xff1f8055.toInt(), 0xff1a7b4f.toInt(), 0xff146842.toInt(), 0xff105837.toInt()),
            intArrayOf(0xffa875e8.toInt(), 0xff814dcf.toInt(), 0xff723ec1.toInt(), 0xff6132ab.toInt(), 0xff522896.toInt())
        )
        internal val colors = IntArray(tones.size) { tones[it][2] }
        private val compactStops = floatArrayOf(0f, .08f, .58f, .90f, 1f)
        private val expandedStops = floatArrayOf(0f, .045f, .58f, .90f, 1f)
        internal fun tintCard(surface: GradientDrawable, stops: IntArray, compact: Boolean = false) {
            surface.setColors(stops, if (compact) compactStops else expandedStops)
        }
        internal val names = arrayOf("普通", "紧急", "待办", "消息", "灵感")

        private val easeOut = PathInterpolator(0.2f, 0f, 0f, 1f)
        internal fun shade(color: Int, fraction: Float): Int {
            fun part(c: Int) = (c + ((if (fraction > 0) 255 else 0) - c) * kotlin.math.abs(fraction)).roundToInt()
            return Color.rgb(part(Color.red(color)), part(Color.green(color)), part(Color.blue(color)))
        }

        internal fun cardStops(colorIndex: Int) = tones[colorIndex.coerceIn(tones.indices)]

        internal fun cardSurface(context: Context, colorIndex: Int, radiusDp: Int): GradientDrawable {
            val d = context.resources.displayMetrics.density
            return GradientDrawable().apply {
                orientation = GradientDrawable.Orientation.TOP_BOTTOM
                tintCard(this, cardStops(colorIndex), radiusDp == 40)
                cornerRadius = radiusDp * d
                setStroke((1.45f * d).roundToInt().coerceAtLeast(1), 0xf5ffffff.toInt())
            }
        }

        private fun dotSurface(context: Context, colorIndex: Int, selected: Boolean): GradientDrawable {
            val d = context.resources.displayMetrics.density
            return GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                if (selected) intArrayOf(shade(colors[colorIndex], -.12f), shade(colors[colorIndex], -.28f)) else cardStops(colorIndex)
            ).apply {
                shape = GradientDrawable.OVAL
                val strokeW = if (selected) (2.0f * d).roundToInt().coerceAtLeast(2) else (1.1f * d).roundToInt().coerceAtLeast(1)
                setStroke(strokeW, if (selected) 0xffffffff.toInt() else 0xd2ffffff.toInt())
            }
        }

        const val CARD_RADIUS = 18

        // The queue, text editor and voice review use the same hit targets and selected state.
        fun addSwatches(strip: LinearLayout, available: Int, choose: (Int) -> Unit) {
            val d = strip.resources.displayMetrics.density
            fun px(n: Int) = (n * d).roundToInt()
            val slot = (available / colors.size).coerceIn(px(36), px(46))
            for (i in colors.indices) {
                val target = FrameLayout(strip.context).apply {
                    isFocusable = true
                    asButton(this)
                    val mask = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.WHITE)
                    }
                    background = RippleDrawable(ColorStateList.valueOf(0x2affffff), null, mask)
                    addView(TextView(context).apply {
                        gravity = Gravity.CENTER
                        setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 13f) // Fixed-size check icon
                        setTextColor(Color.WHITE)
                        applyTextShadow(this, i)
                    }, FrameLayout.LayoutParams(px(26), px(26), Gravity.CENTER))
                    setOnClickListener {
                        if (!isSelected) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        choose(i)
                    }
                }
                strip.addView(target, slot, px(44))
            }
        }

        fun selectSwatch(strip: LinearLayout, index: Int, animate: Boolean = false, lightSurface: Boolean = false) {
            for (i in colors.indices) {
                val target = strip.getChildAt(i) as FrameLayout
                val dot = target.getChildAt(0) as TextView
                val selected = i == index
                target.isSelected = selected
                if (lightSurface) {
                    // Keep the white inner ring legible on the white search dialog.
                    target.foregroundGravity = Gravity.CENTER
                    target.foreground = if (!selected) null else GradientDrawable().apply {
                        val d = strip.resources.displayMetrics.density
                        val size = (29 * d).roundToInt()
                        shape = GradientDrawable.OVAL
                        setSize(size, size)
                        setStroke((1.5f * d).roundToInt().coerceAtLeast(1), PillRow.colors[i])
                    }
                }
                target.contentDescription = if (selected) "${names[i]}，已选中" else names[i]
                dot.text = if (selected) "✓" else ""
                dot.background = dotSurface(strip.context, i, selected)
                val size = if (selected) 1f else 0.88f
                if (animate && ValueAnimator.areAnimatorsEnabled()) {
                    dot.animate().scaleX(size).scaleY(size).setDuration(155L).setInterpolator(easeOut).start()
                } else {
                    dot.scaleX = size
                    dot.scaleY = size
                }
            }
        }

        internal fun applyTextShadow(view: TextView, colorIndex: Int) {
            val d = view.resources.displayMetrics.density
            val shadowColor = if (colorIndex == 2) 0x78000000 else 0x52000000
            view.setShadowLayer(1.5f * d, 0f, 0.7f * d, shadowColor)
        }

        internal fun lightRipple(alpha: Int = 0x36): RippleDrawable =
            RippleDrawable(ColorStateList.valueOf((alpha shl 24) or 0x00ffffff), null, ColorDrawable(Color.WHITE))

        internal fun asButton(view: View) {
            view.accessibilityDelegate = buttonDelegate
        }

        private val buttonDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
            }
        }
    }

    internal var cardView: View? = null
        private set

    private val density = resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).roundToInt()

    private enum class Glyph { PLAY, PAUSE, EDIT, EXPAND, COLLAPSE, CHECK }

    private inner class GlyphView(private val kind: Glyph, tint: Int, button: Boolean = false) : View(context) {
        // Draw the small raised disc inside the full-size accessible touch target.
        private val disk = if (!button) null else GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xffffffff.toInt(), 0xfff5f8fc.toInt(), 0xffe6ecf4.toInt())
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke((0.75f * density).roundToInt().coerceAtLeast(1), 0x20000000)
        }

        init {
            if (button) {
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) {
                        outline.setOval(disk!!.bounds)
                    }
                }
                elevation = 1.2f * density
            }
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val disc = disk ?: return
            val size = dp(26)
            val left = if (layoutDirection == LAYOUT_DIRECTION_RTL) dp(7) else w - dp(7) - size
            val top = (h - size) / 2
            disc.setBounds(left, top, left + size, top + size)
            invalidateOutline()
        }

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tint
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val path = Path()

        override fun onDraw(canvas: Canvas) {
            disk?.draw(canvas)
            val cx = disk?.bounds?.exactCenterX() ?: (width / 2f)
            val cy = disk?.bounds?.exactCenterY() ?: (height / 2f)
            val d = density
            when (kind) {
                Glyph.PLAY -> {
                    paint.style = Paint.Style.FILL
                    val ox = cx + 0.8f * d
                    val rx = 3.5f * d
                    val ry = 4.3f * d
                    path.reset()
                    path.moveTo(ox - rx, cy - ry)
                    path.lineTo(ox + rx + 0.6f * d, cy)
                    path.lineTo(ox - rx, cy + ry)
                    path.close()
                    canvas.drawPath(path, paint)
                }
                Glyph.PAUSE -> {
                    paint.style = Paint.Style.FILL
                    val barW = 2.3f * d
                    val barH = 8.6f * d
                    val gap = 1.5f * d
                    val r = 1.0f * d
                    canvas.drawRoundRect(cx - gap - barW, cy - barH / 2f, cx - gap, cy + barH / 2f, r, r, paint)
                    canvas.drawRoundRect(cx + gap, cy - barH / 2f, cx + gap + barW, cy + barH / 2f, r, r, paint)
                }
                Glyph.EDIT -> {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 1.55f * d
                    canvas.save()
                    canvas.translate(cx, cy)
                    canvas.rotate(-42f)
                    canvas.drawRoundRect(-4.2f * d, -1.55f * d, 2.0f * d, 1.55f * d, 0.75f * d, 0.75f * d, paint)
                    path.reset()
                    path.moveTo(2.2f * d, -1.4f * d)
                    path.lineTo(4.7f * d, 0f)
                    path.lineTo(2.2f * d, 1.4f * d)
                    canvas.drawPath(path, paint)
                    canvas.restore()
                }
                Glyph.EXPAND -> {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 1.8f * d
                    path.reset()
                    path.moveTo(cx - 3.8f * d, cy - 1.6f * d)
                    path.lineTo(cx, cy + 2.1f * d)
                    path.lineTo(cx + 3.8f * d, cy - 1.6f * d)
                    canvas.drawPath(path, paint)
                }
                Glyph.COLLAPSE -> {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 1.8f * d
                    path.reset()
                    path.moveTo(cx - 4.2f * d, cy + 1.8f * d)
                    path.lineTo(cx, cy - 2.2f * d)
                    path.lineTo(cx + 4.2f * d, cy + 1.8f * d)
                    canvas.drawPath(path, paint)
                }
                Glyph.CHECK -> {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 1.5f * d
                    val half = 5.6f * d
                    canvas.drawRoundRect(cx - half, cy - half, cx + half, cy + half, 2.4f * d, 2.4f * d, paint)
                }
            }
        }
    }

    private fun ovalRipple(alpha: Int): RippleDrawable {
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf((alpha shl 24) or 0x00ffffff), null, mask)
    }

    private fun roundRipple(alpha: Int, radiusDp: Int): RippleDrawable {
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = radiusDp * density
        }
        return RippleDrawable(ColorStateList.valueOf((alpha shl 24) or 0x00ffffff), null, mask)
    }

    private fun earSurface(panel: Boolean): GradientDrawable {
        val r = dp(5).toFloat()
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xfffceca8.toInt(), 0xfff3d57a.toInt(), 0xffe6c35c.toInt())
        ).apply {
            cornerRadii = floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
            val strokeColor = if (panel) 0xf0fffaf0.toInt() else 0xffc9982c.toInt()
            setStroke((1.1f * density).roundToInt().coerceAtLeast(1), strokeColor)
        }
    }

    private fun label(value: String, sp: Float, colorIndex: Int) = TextView(context).apply {
        text = value
        textSize = sp
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        applyTextShadow(this, colorIndex)
    }

    override fun onDetachedFromWindow() {
        animate().cancel()
        cardView?.animate()?.cancel()
        super.onDetachedFromWindow()
    }

    fun bind(
        file: File, caption: String, date: String, colorIndex: Int, expanded: Boolean,
        playing: Boolean, archived: Boolean, panel: Boolean, recycled: Boolean, action: (PillAction, Int) -> Unit
    ) {
        if (childCount > 0) {
            animate().cancel()
            cardView?.animate()?.cancel()
            removeAllViews()
        }
        translationX = 0f
        translationY = 0f
        translationZ = 0f
        scaleX = 1f
        scaleY = 1f
        alpha = 1f
        clipChildren = false
        clipToPadding = false

        val index = colorIndex.coerceIn(colors.indices)
        val color = colors[index]
        val voice = file.extension == "wav"
        val duration = if (voice && (expanded || caption.isBlank())) "%.1f 秒".format(((file.length() - 44L).coerceAtLeast(0L)) / 32000.0) else ""

        val body = MotionCard(context).apply {
            orientation = if (expanded) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(40)
            background = cardSurface(context, index, if (expanded) CARD_RADIUS else 40)
            foreground = if (expanded) null else lightRipple(0x28)
            clipToOutline = true
            elevation = (if (expanded) 6.0f else 4.5f) * density
            if (expanded) setPadding(dp(14), dp(6), dp(14), dp(2))
            else setPadding(dp(16), 0, 0, 0)
            setOnClickListener { action(PillAction.TOGGLE, 0) }
            setOnLongClickListener { action(PillAction.DRAG, 0); true }
        }
        cardView = body

        val bodyLp = LayoutParams(
            if (expanded) LayoutParams.MATCH_PARENT else LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            Gravity.END
        ).apply {
            val gap = dp(4)
            setMargins(dp(4), gap, dp(if (panel) 14 else 3), gap)
        }

        if (!expanded) {
            val hasTodoEar = index == 2 && !archived
            if (hasTodoEar) {
                bodyLp.leftMargin += dp(36)
                val earVisual = FrameLayout(context).apply {
                    background = earSurface(panel)
                    foreground = lightRipple(0x24)
                    clipToOutline = true
                    addView(
                        GlyphView(Glyph.CHECK, 0xff6e4200.toInt()),
                        LayoutParams(dp(15), dp(15), Gravity.START or Gravity.CENTER_VERTICAL).apply {
                            marginStart = dp(6)
                        }
                    )
                }
                val checkHit = FrameLayout(context).apply {
                    contentDescription = "完成待办并归档"
                    isClickable = true
                    isFocusable = true
                    elevation = 2.0f * density
                    asButton(this)
                    addView(earVisual, LayoutParams(dp(36), dp(30), Gravity.END or Gravity.CENTER_VERTICAL))
                    setOnClickListener {
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        action(PillAction.ARCHIVE, 0)
                    }
                }
                addView(checkHit, 0, LayoutParams(dp(44), dp(42), Gravity.START or Gravity.CENTER_VERTICAL))
                body.addOnLayoutChangeListener { _, left, _, _, _, _, _, _, _ ->
                    checkHit.translationX = (left - dp(32)).coerceAtLeast(0).toFloat()
                }
            }

            addView(body, bodyLp)

            val screenW = resources.displayMetrics.widthPixels
            val containerW = if (panel) minOf((screenW * 0.84f).toInt(), dp(420)) else screenW - dp(36)
            val reserve = dp(if (hasTodoEar) 118 else 92)
            // The 2017 Smartisan queue caps long pills at about 56% of the display width.
            val captionLimit = if (panel) (screenW * 0.56f).roundToInt() - dp(56) else dp(228)
            val availCaption = (containerW - reserve).coerceAtLeast(dp(80))
            val maxCaptionW = minOf(availCaption, captionLimit, dp(228)).coerceAtLeast(dp(80))

            val text = label(if (voice && caption.isBlank()) "语音  $duration" else caption, 15.5f, index).apply {
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL
                minWidth = dp(46)
                maxWidth = maxCaptionW
                setPadding(0, dp(8), dp(4), dp(8))
            }

            val glyphKind = when {
                voice -> if (playing) Glyph.PAUSE else Glyph.PLAY
                recycled -> Glyph.EXPAND
                else -> Glyph.EDIT
            }
            val symbolHit = GlyphView(glyphKind, shade(color, -0.08f), button = true).apply {
                minimumHeight = dp(40)
                background = ovalRipple(0x28)
                isClickable = true
                isFocusable = true
                contentDescription = when {
                    !voice && recycled -> "展开"
                    !voice -> "编辑文字"
                    playing -> "停止播放"
                    else -> "播放原音"
                }
                asButton(this)
                setOnClickListener {
                    if (voice) {
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        action(PillAction.PLAY, 0)
                    } else if (recycled) {
                        action(PillAction.TOGGLE, 0)
                    } else {
                        action(PillAction.EDIT, 0)
                    }
                }
            }

            body.addView(text, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, 1f))
            body.addView(symbolHit, LinearLayout.LayoutParams(dp(42), LayoutParams.MATCH_PARENT))
            return
        }

        addView(body, bodyLp)

        // Expanded top bar: date + duration on left, circular collapse button on right.
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(32)
        }
        val meta = label(date + if (voice) "  ·  $duration" else "", 12f, index).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(Color.WHITE)
            letterSpacing = 0.02f
            setPadding(0, dp(4), dp(4), dp(4))
        }
        val collapse = FrameLayout(context).apply {
            background = ovalRipple(0x2e)
            isClickable = true
            isFocusable = true
            contentDescription = "收起"
            asButton(this)
            addView(GlyphView(Glyph.COLLAPSE, 0xf2ffffff.toInt()), LayoutParams(dp(18), dp(18), Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = dp(4)
            })
            setOnClickListener { action(PillAction.TOGGLE, 0) }
        }
        header.addView(meta, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(collapse, LinearLayout.LayoutParams(dp(44), dp(44)))
        body.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Caption content (tap directly to edit unless recycled).
        val content = label(caption.ifBlank { "语音胶囊" }, 16f, index).apply {
            maxLines = 6
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.START
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(0, dp(2), 0, dp(10))
            if (!recycled) {
                background = roundRipple(0x22, 8)
                contentDescription = "${text}，点按编辑"
                setOnClickListener { action(PillAction.EDIT, 0) }
            }
        }
        body.addView(content, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        if (voice) {
            val waveWell = FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    setColor(0x1b000000)
                    cornerRadius = 10f * density
                }
                clipToOutline = true
                setPadding(dp(8), dp(4), dp(8), dp(4))
                addView(WavePreview(context, file), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            }
            body.addView(waveWell, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(32)).apply {
                bottomMargin = dp(6)
            })
        }

        if (!recycled) {
            // Absorb edge taps on the palette strip so grazing between dots never collapses the card.
            val palette = LinearLayout(context).apply {
                gravity = Gravity.CENTER
                isClickable = true
            }
            val approxCardInnerW = (resources.displayMetrics.widthPixels - dp(if (panel) 52 else 72)).coerceAtLeast(dp(180))
            addSwatches(palette, approxCardInnerW) { i ->
                if (index != i) action(PillAction.COLOR, i)
            }
            selectSwatch(palette, index)
            body.addView(palette, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(1)
                bottomMargin = dp(4)
            })
        }

        body.addView(
            View(context).apply { setBackgroundColor(0x38ffffff) },
            LayoutParams(LayoutParams.MATCH_PARENT, (0.75f * density).roundToInt().coerceAtLeast(1))
        )

        val tools = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
        }
        fun addTool(title: String, type: PillAction, emphasize: Boolean = false) {
            if (tools.childCount > 0) {
                tools.addView(
                    View(context).apply { setBackgroundColor(0x2cffffff) },
                    LinearLayout.LayoutParams((0.75f * density).roundToInt().coerceAtLeast(1), dp(16))
                )
            }
            tools.addView(label(title, 14.5f, index).apply {
                minimumHeight = dp(48)
                setPadding(dp(4), dp(10), dp(4), dp(10))
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
                paint.isFakeBoldText = emphasize
                background = lightRipple(0x32)
                isClickable = true
                isFocusable = true
                asButton(this)
                setOnClickListener { action(type, 0) }
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        if (voice) addTool(if (playing) "停止" else "播放", PillAction.PLAY, emphasize = playing)
        else if (!recycled) addTool("编辑", PillAction.EDIT)
        if (caption.isNotBlank()) addTool("复制", PillAction.COPY)
        addTool(if (archived) "恢复" else if (index == 2) "完成" else "归档", PillAction.ARCHIVE)
        addTool("更多", PillAction.MORE)
        body.addView(tools, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
}
