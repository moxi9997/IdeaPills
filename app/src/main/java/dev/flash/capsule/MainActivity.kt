package dev.flash.capsule

import android.Manifest
import android.app.*
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.*
import android.widget.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.concurrent.thread
import kotlin.math.roundToInt

open class MainActivity : Activity() {
    companion object {
        private var home = java.lang.ref.WeakReference<View>(null)
        private var foreground = java.lang.ref.WeakReference<MainActivity>(null)
        fun updateCaptureFooter() {
            foreground.get()?.syncCaptureFooter()
        }
        fun showHome(visible: Boolean) {
            home.get()?.visibility = if (visible) View.VISIBLE else View.INVISIBLE
        }
    }
    private var panelMenuVisible = false

    private fun syncCaptureFooter() {
        // Keep list geometry stable when the modal covers the bottom actions.
        val alpha = if (panelMenuVisible || VolumeService.miniVisible) 0f else 1f
        record.alpha = alpha
        status.alpha = alpha
    }

    private val panel get() = this is PanelActivity
    private val density get() = resources.displayMetrics.density
    private fun dp(n: Int) = (n * density).roundToInt()
    private var archived = false
    private var trash = false
    private var filter = ClipFilter()
    private val transfers by lazy { CapsuleFiles(this) { if (resumed) choose(false) } }
    private val tools by lazy { CapsuleTools(this) }
    private val editorDelegate = lazy(LazyThreadSafetyMode.NONE) { CapsuleEditor(this) }
    private val editor by editorDelegate
    private lateinit var scope: TextView
    private var searchTask: Thread? = null
    private var generation = 0
    private fun cancelSearch() {
        generation++
        searchTask?.interrupt()
        searchTask = null
    }

    private val uiHandler = Handler(Looper.getMainLooper())
    private var leftPlainPage = false
    private fun plainPage(allowExpanded: Boolean = false) = !quick && !archived && !trash && !filter.enabled &&
        !showAll && (expanded.isEmpty() || (allowExpanded && expanded.size <= 64)) && !holding && capture == null && player == null && awaitingText == null &&
        !volume.isChecked && !VolumeService.busy &&
        (!editorDelegate.isInitialized() || !editor.active)

    // Only a focused default queue may be discarded without losing transient UI.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        leftPlainPage = hasWindowFocus() && plainPage()
    }

    private val releasePage = Runnable {
        if (resumed || isFinishing || isDestroyed || isChangingConfigurations || VolumeService.panelVisible) return@Runnable
        if (!plainPage(allowExpanded = true) || panelMenuVisible) return@Runnable
        // Search, sharing and confirmation dialogs can contain transient input.
        if (android.view.inspector.WindowInspector.getGlobalWindowViews().any {
                (it.layoutParams as? WindowManager.LayoutParams)?.type == WindowManager.LayoutParams.TYPE_APPLICATION
            }) return@Runnable
        // Retain task state for an expanded queue, a covered home or a locked screen.
        if (panel && leftPlainPage && expanded.isEmpty()) super.finish() else releaseInstance()
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        if (expanded.isNotEmpty() && plainPage(allowExpanded = true)) {
            state.putStringArrayList("expandedNames", ArrayList(expanded.map { it.name }))
        }
    }

    override fun onStart() {
        uiHandler.removeCallbacks(releasePage)
        leftPlainPage = false
        super.onStart()
    }
    private var undoAction: (() -> Unit)? = null
    private val clearUndoTask = Runnable { clearUndo(resetHint = true) }

    private val expanded = mutableSetOf<File>()
    private val marks by lazy { getSharedPreferences("pill_marks", MODE_PRIVATE) }
    private val orderKey get() = if (archived) "order_archive" else "order_recent"
    private var showAll = false
    private fun redraw() { (list.adapter as? BaseAdapter)?.notifyDataSetChanged() }

    private var currentPlayer: File? = null
    private lateinit var tabs: View
    private lateinit var active: Button
    private lateinit var archive: Button
    private var searchButton: Button? = null
    private lateinit var record: RecordButton
    private lateinit var volume: CheckBox
    private val holdKey = HoldKey()
    private lateinit var empty: TextView
    private var quick = false
    private lateinit var status: TextView
    private lateinit var list: SlideList
    private var clips = emptyList<File>()
    private var player: MediaPlayer? = null
    private var capture: Capture? = null
    private var awaitingText: File? = null
    private var holding = false
    private var cancel = false
    private var ready = false

    private fun defaultHint(): String = when {
        ::volume.isInitialized && volume.isChecked -> "按住音量＋说话，松开保存"
        quick -> "点按开始，再点保存"
        filter.enabled && clips.isEmpty() -> "点筛选标签清除条件"
        trash && clips.isEmpty() -> "点上方标签返回最近"
        archived && clips.isEmpty() -> "可从最近列表左滑归档"
        trash -> "左滑恢复 · 长按更多操作"
        archived -> "左滑恢复到最近 · 长按更多操作"
        else -> getString(R.string.hint)
    }

    private fun isPassiveHint(text: String): Boolean =
        text.isBlank() ||
            text == getString(R.string.hint) ||
            text == "左滑归档 · 长按更多操作" ||
            text == "左滑恢复到最近 · 长按更多操作" ||
            text == "左滑恢复 · 长按更多操作"

    private fun clearUndo(resetHint: Boolean = false) {
        uiHandler.removeCallbacks(clearUndoTask)
        val hadUndo = undoAction != null
        undoAction = null
        if (::status.isInitialized) {
            status.isClickable = false
            status.contentDescription = null
            status.setTextColor(if (panel) Color.WHITE else getColor(R.color.text_secondary))
            status.paint.isFakeBoldText = false
            if (resetHint && hadUndo && !holding && player == null) {
                status.text = defaultHint()
            }
        }
    }

    private fun showUndo(message: String, revert: () -> Unit) {
        uiHandler.removeCallbacks(clearUndoTask)
        undoAction = revert
        val label = android.text.SpannableString(getString(R.string.undo_message, message))
        var start = (label.lastIndexOf('·') + 1).coerceAtLeast(message.length)
        while (start < label.length && label[start].isWhitespace()) start++
        val color = if (panel) 0xffb8d4ff.toInt() else getColor(R.color.accent_blue_dark)
        label.setSpan(android.text.style.ForegroundColorSpan(color), start, label.length, 0)
        label.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, label.length, 0)
        label.setSpan(android.text.style.UnderlineSpan(), start, label.length, 0)
        status.text = label
        status.contentDescription = "$message，点按撤销"
        status.setTextColor(if (panel) Color.WHITE else getColor(R.color.text_secondary))
        status.isClickable = true
        uiHandler.postDelayed(clearUndoTask, 5200L)
    }

    private fun setStatus(text: String) {
        clearUndo()
        status.text = text
    }

    private fun pillChipBg(fillColor: Int, strokeColor: Int = 0, rippleColor: Int = getColor(R.color.ripple_neutral)): RippleDrawable {
        val shape = GradientDrawable().apply {
            cornerRadius = dp(100).toFloat()
            setColor(fillColor)
            if (strokeColor != 0) setStroke((0.8f * density).roundToInt().coerceAtLeast(1), strokeColor)
        }
        return RippleDrawable(ColorStateList.valueOf(rippleColor), shape, null)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(if (panel) R.layout.panel else R.layout.main)
        val root = findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        if (!panel) home = java.lang.ref.WeakReference(root)
        // Leave room above the queue on tall phones, but preserve landscape space.
        val panelTop = if (panel) ((resources.displayMetrics.heightPixels - dp(420)) * .21f)
            .roundToInt().coerceIn(dp(12), dp(84)) else 0
        if (panel) root.setPadding(0, panelTop, 0, dp(12))
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                if (panel) v.setPadding(bars.left, bars.top + panelTop, bars.right, bars.bottom + dp(12))
                else v.setPadding(bars.left + dp(18), bars.top + dp(16), bars.right + dp(18), bars.bottom + dp(18))
                insets
            }
        }
        record = findViewById(R.id.record)
        volume = findViewById(R.id.volume)
        status = findViewById(R.id.status)
        list = findViewById(R.id.list)
        empty = findViewById(R.id.empty)
        tabs = findViewById(R.id.tabs)
        active = findViewById(R.id.active)
        archive = findViewById(R.id.archive)

        status.setOnClickListener {
            val revert = undoAction
            if (revert != null && !holding && capture == null) {
                clearUndo()
                revert()
            }
        }

        if (!panel) {
            findViewById<Button>(R.id.keys).apply {
                visibility = View.VISIBLE
                setOnClickListener { if (capture == null) keySettings() }
            }
            findViewById<Button>(R.id.edge).apply {
                visibility = View.VISIBLE
                setOnClickListener { if (capture == null) edgeSettings() }
            }
            val settingsRow = findViewById<Button>(R.id.edge).parent as LinearLayout
            settingsRow.addView(tools.button().apply {
                setOnClickListener { if (capture == null) manage() }
            })
            // Keep the settings entry visible with enlarged text on small screens.
            val config = resources.configuration
            if (config.screenWidthDp / config.fontScale < 280f) {
                for (i in 0 until settingsRow.childCount) {
                    val chip = settingsRow.getChildAt(i)
                    chip.setPadding(dp(6), chip.paddingTop, dp(6), chip.paddingBottom)
                }
            }
            findViewById<Button>(R.id.panel).background = pillChipBg(getColor(R.color.surface_chip), getColor(R.color.surface_chip_stroke))
        }
        if (panel) {
            tabs.clipToOutline = true
            status.background = pillChipBg(0xe63e485a.toInt(), 0x44ffffff, 0x33ffffff)
            active.setOnClickListener { if (!holding) panelMenu() }
            archive.setOnClickListener {
                showAll = !showAll
                expanded.clear()
                syncExpandButton()
                redraw()
            }
            root.setOnClickListener { if (!holding) finish() }
            list.onBlank = { if (!holding) finish() }
            empty.setOnClickListener { if (!holding) finish() }
            status.addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(s: android.text.Editable?) {
                    val value = s?.toString().orEmpty()
                    status.visibility = if (undoAction == null && isPassiveHint(value)) View.GONE else View.VISIBLE
                }
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            })
        } else {
            searchButton = findViewById<Button>(R.id.search).apply {
                setOnClickListener { if (!holding) findClips() }
            }
            active.setOnClickListener { choose(false) }
            archive.setOnClickListener { choose(true) }
        }
        findViewById<Button>(R.id.write).setOnClickListener {
            if (capture == null) { stopPlayer(); edit(null) }
        }
        findViewById<Button>(R.id.panel).apply {
            setOnClickListener {
                if (panel) finish()
                else if (quick && capture == null) {
                    setIntent(Intent(this@MainActivity, MainActivity::class.java))
                    showMode(false)
                    choose(false)
                }
                else if (capture == null) startActivity(android.content.Intent(this@MainActivity,
                    PanelActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        list.canDrag = { capture == null && !filter.enabled && !trash }
        list.onSlide = { i -> clips.getOrNull(i)?.let { moveClip(it) } }
        list.onLongPress = { i -> if (capture == null && i in clips.indices) actions(clips[i]) }
        list.onDrop = { from, to ->
            if (capture == null && from in clips.indices && to in clips.indices && from != to) {
                if (filter.enabled || trash) setStatus("退出筛选或回收站后可排序")
                else {
                    marks.edit().putString(orderKey, PillOrder.move(clips, from, to)).apply()
                    refresh()
                }
            }
        }
        record.setOnClickListener {
            if (!holdKey.pressed) {
                if (holding) end(false) else start()
            }
        }
        volume.setOnCheckedChangeListener { _, checked ->
            VolumeService.localOverride = checked
            if (!holding) setStatus(defaultHint())
        }
        record.begin = { if (holding) end(false) else start() }
        record.move = { if (holding && cancel != it) { cancel = it; paint() } }
        record.finish = { end(it) }
        showMode(intent.action == QUICK)
        state?.getStringArrayList("expandedNames")?.forEach { name ->
            if (name == File(name).name && (name.endsWith(".note") || name.endsWith(".wav"))) {
                expanded.add(File(filesDir, name))
            }
        }
        val pending = lastNonConfigurationInstance as? CapsuleEditor.Draft
        if (pending != null) {
            tabs.post {
                if (!isFinishing && !isDestroyed && !editor.active) edit(pending.file, restored = pending)
            }
        } else if (!panel && state == null) receiveShare(intent)
    }

    override fun onNewIntent(newIntent: android.content.Intent) {
        super.onNewIntent(newIntent)
        setIntent(newIntent)
        showMode(newIntent.action == QUICK)
        if (!panel) receiveShare(newIntent)
    }

    @Suppress("DEPRECATION")
    private fun receiveShare(source: Intent) {
        if (source.action != Intent.ACTION_SEND) return
        setIntent(Intent(this, MainActivity::class.java))
        val value = runCatching { source.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() }.getOrNull().orEmpty()
        val image = if (source.type?.startsWith("image/") == true)
            runCatching { source.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) }.getOrNull() else null
        tabs.post {
            if (isFinishing || isDestroyed) return@post
            when {
                capture != null || editor.active -> setStatus("请结束当前操作后再分享")
                value.length > 80000 -> setStatus("文字过长，请分段分享")
                image != null -> AlertDialog.Builder(this).setTitle("保存分享的图片？")
                    .setMessage("将在本机创建图片胶囊，最长边缩放至 2048 像素以内。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("保存") { _, _ -> transfers.addImage(image, value) }.show()
                value.isNotBlank() -> edit(null, value)
                else -> setStatus("未收到可用的文字或图片")
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (BuildConfig.DOWNLOAD_ASR && requestCode == 3081) {
            if (resultCode == RESULT_OK) data?.data?.let { VoicePack.importZip(this, it) }
            voiceSettings()
            return
        }
        if (resultCode == RESULT_OK) data?.data?.let { transfers.result(requestCode, it) }
    }

    private var voiceDialog: VoicePackDialog? = null
    private fun voiceSettings() {
        voiceDialog = VoicePackDialog(this) {
            runCatching {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    type = "*/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                }, 3081)
            }.onFailure { setStatus("无法打开文件选择器") }
        }.also { it.show() }
    }

    private fun manage() {
        stopPlayer()
        tools.menu { which ->
            when (which) {
                0 -> batch()
                1 -> transfers.pick(true)
                2 -> transfers.export()
                3 -> transfers.pick(false)
                4 -> choose(false, true)
                5 -> tools.help()
                6 -> voiceSettings()
            }
        }
    }

    private fun batch() {
        if (trash || clips.isEmpty()) {
            setStatus(if (trash) "请先恢复需要整理的胶囊" else "当前没有可整理的胶囊")
            return
        }
        val files = clips
        val fromArchive = archived
        thread(name = "capsule-labels") {
            val labels = files.map { file ->
                Transcripts.preview(file).ifBlank { "语音胶囊" }
            }
            runOnUiThread {
                if (!resumed || isFinishing || capture != null) return@runOnUiThread
                tools.batch(labels, fromArchive) { operation, positions ->
                    val chosen = positions.distinct().mapNotNull { files.getOrNull(it) }
                    if (chosen.isNotEmpty()) {
                        when (operation) {
                            1 -> shareBatch(chosen)
                            2 -> AlertDialog.Builder(this).setTitle("将选中的 ${chosen.size} 条移入回收站？")
                                .setMessage("可从回收站恢复，原音仍保留。")
                                .setNegativeButton("取消", null)
                                .setPositiveButton("移入回收站") { _, _ -> changeBatch(chosen, true, fromArchive) }.showDestructive()
                            0 -> changeBatch(chosen, false, fromArchive)
                        }
                    }
                }
            }
        }
    }

    private fun changeBatch(chosen: List<File>, remove: Boolean, fromArchive: Boolean) {
        thread(name = "capsule-batch") {
            val n = chosen.count { file ->
                !Library.isRecycled(file) && Library.isArchived(file) == fromArchive &&
                    if (remove) Library.recycle(file, true) else Library.archive(file, !fromArchive)
            }
            runOnUiThread {
                if (!resumed) return@runOnUiThread
                refresh()
                setStatus("已处理 $n / ${chosen.size} 条")
            }
        }
    }

    private fun shareBatch(chosen: List<File>) {
        thread(name = "capsule-share") {
            val value = StringBuilder()
            for (file in chosen) {
                val text = Transcripts.read(file)
                if (text.isNotBlank()) {
                    if (value.isNotEmpty()) value.append("\n\n")
                    value.append(text)
                    if (value.length > 80000) break
                }
            }
            runOnUiThread { if (resumed) transfers.share(value.toString()) }
        }
    }

    private fun showMode(isQuick: Boolean) {
        stopPlayer()
        resetKey()
        quick = isQuick && !panel
        if (quick) {
            archived = false
            trash = false
            filter = ClipFilter()
        }
        if (!panel) findViewById<Button>(R.id.panel).setText(if (quick) R.string.back_home else R.string.open_panel)
        tabs.visibility = if (quick) View.GONE else View.VISIBLE
        volume.visibility = if (quick) View.VISIBLE else View.GONE
        record.toggleMode = quick
        paint()
        setStatus(defaultHint())
        if (hasWindowFocus() && resumed) refresh()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_VOLUME_UP || !::volume.isInitialized)
            return super.dispatchKeyEvent(event)
        val action = when (event.action) {
            KeyEvent.ACTION_DOWN -> holdKey.down(
                !trash && (quick || panel) && volume.isChecked && hasWindowFocus(),
                event.repeatCount != 0, capture != null)
            KeyEvent.ACTION_UP -> holdKey.up(event.isCanceled)
            else -> HoldKey.Action.PASS
        }
        when (action) {
            HoldKey.Action.PASS -> return super.dispatchKeyEvent(event)
            HoldKey.Action.START -> start()
            HoldKey.Action.SAVE -> end(false)
            HoldKey.Action.CANCEL -> end(true)
            HoldKey.Action.CONSUME -> Unit
        }
        return true
    }

    private fun resetKey() {
        if (holdKey.up(false) == HoldKey.Action.SAVE) end(false)
        volume.isChecked = false
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus && ::volume.isInitialized && holdKey.pressed) resetKey()
    }

    private fun syncExpandButton() {
        archive.isSelected = showAll
        archive.contentDescription = if (showAll) "折叠全部" else "展开全部"
        archive.invalidate()
    }

    private fun showPanelRecord() = marks.getBoolean("panel_record",
        VolumeService.connected?.keysEnabled != true ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)

    private fun panelMenu() {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        fun item(label: String, action: () -> Unit) { items.add(label to action) }
        item(if (archived || trash) "返回最近" else "查看归档") { choose(!archived && !trash) }
        if (!trash) {
            val state = getString(if (volume.isChecked) R.string.state_on else R.string.state_off)
            item(getString(R.string.page_volume_state, state)) { volume.toggle() }
            item("按时间重新排列") { marks.edit().remove(orderKey).apply(); refresh() }
        }
        item("侧边入口设置") { edgeSettings() }
        item("查找与颜色筛选") { findClips() }
        if (!trash) {
            item("回收站") { choose(false, true) }
            item(if (showPanelRecord()) "隐藏底部录音按钮" else "显示底部录音按钮") {
                marks.edit().putBoolean("panel_record", !showPanelRecord()).apply()
                updateKeys()
                if (clips.isEmpty() && !filter.enabled && !archived) {
                    empty.setText(if (showPanelRecord()) R.string.pill_empty else R.string.pill_empty_keys)
                }
            }
        }
        item(if (BuildConfig.OFFLINE_ASR) "离线语音包" else "系统离线转写") { voiceSettings() }
        AlertDialog.Builder(this).setTitle("胶囊选项")
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
            .setNegativeButton("取消", null)
            .setOnDismissListener {
                panelMenuVisible = false
                syncCaptureFooter()
            }.show()
        panelMenuVisible = true
        syncCaptureFooter()
    }

    private fun findClips() {
        stopPlayer()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(20)
            setPadding(pad, dp(8), pad, 0)
        }
        val query = EditText(this).apply {
            hint = "搜索文字与语音转写"
            setSingleLine()
            setText(filter.query)
            setSelection(length())
            textSize = 15f
            setTextColor(getColor(R.color.text_primary))
            setHintTextColor(getColor(R.color.text_secondary))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(getColor(R.color.bg_canvas))
                setStroke(dp(1), getColor(R.color.surface_chip_stroke))
            }
            setPadding(dp(14), dp(10), dp(14), dp(10))
            minHeight = dp(48)
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
        }
        val clear = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = "×"
            textSize = 20f
            contentDescription = "清空关键词"
            setTextColor(getColor(R.color.accent_blue_dark))
            setPadding(0, 0, 0, 0)
            visibility = if (query.text.isEmpty()) View.GONE else View.VISIBLE
            setOnClickListener { query.text.clear(); query.requestFocus() }
        }
        query.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                clear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        box.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(query, LinearLayout.LayoutParams(0, -2, 1f))
            addView(clear, dp(48), dp(48))
        }, -1, -2)
        var color = filter.color
        val swatches = LinearLayout(this).apply { gravity = Gravity.CENTER }
        var scope = if (trash) 2 else if (archived) 1 else 0
        val scopeRow = LinearLayout(this).apply { gravity = Gravity.CENTER }
        fun chip(label: String) = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = label
            textSize = 14f
            minHeight = dp(44)
            minWidth = 0
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        fun highlight(button: Button, selected: Boolean) {
            button.isSelected = selected
            button.setTextColor(getColor(if (selected) R.color.accent_blue_dark else R.color.text_secondary))
            button.background = pillChipBg(getColor(if (selected) R.color.accent_blue_soft else R.color.surface_chip))
            button.paint.isFakeBoldText = selected
        }
        fun refreshScope() {
            for (i in 0 until scopeRow.childCount) highlight(scopeRow.getChildAt(i) as Button, scope == i)
        }
        listOf("最近", "归档", "回收站").forEachIndexed { i, label ->
            scopeRow.addView(chip(label).apply { setOnClickListener { scope = i; refreshScope() } },
                LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(6) })
        }
        refreshScope()
        box.addView(scopeRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        val all = chip("全部")
        fun renderColors() {
            highlight(all, color == null)
            PillRow.selectSwatch(swatches, color ?: -1, lightSurface = true)
        }
        all.setOnClickListener { color = null; renderColors() }
        PillRow.addSwatches(swatches, dp(210)) { i ->
            color = i.takeUnless { it == color }
            renderColors()
        }
        for (i in 0 until swatches.childCount) {
            swatches.getChildAt(i).layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
        }
        renderColors()
        val palette = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(all, LinearLayout.LayoutParams(0, -2, 1.5f))
            addView(swatches, LinearLayout.LayoutParams(0, -2, 5f))
        }
        box.addView(palette, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        AlertDialog.Builder(this).setTitle("查找胶囊").setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("取消", null)
            .setPositiveButton("查看") { _, _ ->
                choose(scope == 1, scope == 2, ClipFilter(query.text.toString().trim(), color))
            }.show()
    }

    private fun choose(showArchive: Boolean, recycled: Boolean = false, criteria: ClipFilter = ClipFilter()) {
        if (holding) return
        clearUndo()
        stopPlayer()
        expanded.clear()
        if (recycled) resetKey()
        trash = recycled
        filter = criteria
        clips = emptyList()
        archived = showArchive
        setStatus(when {
            trash -> "左滑恢复 · 长按更多操作"
            archived -> "左滑恢复到最近 · 长按更多操作"
            else -> "左滑归档 · 长按更多操作"
        })
        refresh()
    }

    private fun moveClip(file: File) {
        if (capture != null) return
        stopPlayer()
        when {
            trash -> if (Library.recycle(file, false)) {
                showUndo("已恢复到原位置") {
                    if (Library.recycle(file, true)) {
                        setStatus("已撤销恢复")
                        refresh()
                    }
                }
            } else setStatus("恢复失败")
            !Library.archive(file, !archived) -> setStatus("未能移动，请重试")
            archived -> showUndo("已恢复到最近") {
                if (Library.archive(file, true)) {
                    setStatus("已撤销恢复")
                    refresh()
                }
            }
            else -> showUndo("已归档") {
                if (Library.archive(file, false)) {
                    setStatus("已撤销归档")
                    refresh()
                }
            }
        }
        refresh()
    }

    override fun onRetainNonConfigurationInstance(): Any? =
        if (editorDelegate.isInitialized()) editor.retain() else null

    private fun edit(file: File?, draft: String = "", restored: CapsuleEditor.Draft? = null) {
        if (file != null && trash) { actions(file); return }
        clearUndo()
        val pos = clips.indexOf(file) - list.firstVisiblePosition
        val anchor = if (file == null) tabs else list.getChildAt(pos) ?: tabs
        editor.show(anchor, file, file?.let { marks.getInt(it.name, 0) } ?: 0, draft, restored) { value, color ->
            val target = runCatching {
                if (file == null) Library.create(filesDir, value)
                else file.takeIf { Transcripts.save(it, value, true) }
            }.getOrNull()
            if (target == null) false else {
                marks.edit().putInt(target.name, color).apply()
                if (file == null) choose(false) else refresh()
                setStatus("已保存文字")
                true
            }
        }
    }

    private fun dangerLabel(label: String): CharSequence = android.text.SpannableString(label).apply {
        setSpan(android.text.style.ForegroundColorSpan(getColor(R.color.record_cancel)), 0, length, 0)
    }

    private fun AlertDialog.Builder.showDestructive() {
        show().getButton(AlertDialog.BUTTON_POSITIVE).apply {
            background = pillChipBg(getColor(R.color.record_cancel), rippleColor = 0x33ffffff)
            setTextColor(Color.WHITE)
        }
    }

    private fun trashActions(clip: File) {
        AlertDialog.Builder(this).setTitle("回收站").setNegativeButton("取消", null).setItems(arrayOf("恢复到原位置", dangerLabel("永久删除"))) { _, i ->
            if (i == 0) moveClip(clip)
            else AlertDialog.Builder(this).setTitle("永久删除这条胶囊？")
                .setMessage("原音和文字将一并删除，无法恢复。")
                .setNegativeButton("保留", null).setPositiveButton("永久删除") { _, _ ->
                    setStatus(if (Library.isRecycled(clip) && Library.delete(clip)) {
                        marks.edit().remove(clip.name).apply()
                        expanded.remove(clip)
                        "已永久删除"
                    } else "删除失败")
                    refresh()
                }.showDestructive()
        }.show()
    }

    private fun actions(clip: File) {
        if (trash) return trashActions(clip)
        val text = Transcripts.read(clip)
        val choices = mutableListOf<String>()
        if (Library.image(clip).isFile) choices.add("查看图片")
        if (text.isNotEmpty()) {
            choices.add("复制文字")
            choices.add("分享文字")
            choices.add("添加日历提醒")
        }
        if (clip.extension == "wav" && Transcriber.enabled(this) && text.isEmpty() && !Transcriber.busy(clip))
            choices.add("离线转写")
        choices.add(if (text.isEmpty()) "添加文字" else "编辑文字")
        choices.add(if (archived) "恢复" else "归档")
        choices.add("移入回收站")
        AlertDialog.Builder(this).setTitle("胶囊操作")
            .setNegativeButton("取消", null)
            .setItems(choices.map { if (it == "移入回收站") dangerLabel(it) else it }.toTypedArray()) { _, i ->
                when (choices[i]) {
                    "查看图片" -> transfers.viewImage(clip) { resumed }
                    "分享文字" -> transfers.share(text)
                    "添加日历提醒" -> transfers.calendar(text)
                    "复制文字" -> {
                        getSystemService(android.content.ClipboardManager::class.java)
                            .setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.app_name), text))
                        setStatus("文字已复制")
                    }
                    "离线转写" -> {
                        setStatus("正在离线转写…")
                        awaitingText = clip
                        Transcriber.submit(applicationContext, clip)
                        refresh()
                    }
                    "归档", "恢复" -> moveClip(clip)
                    "移入回收站" -> {
                        if (Library.recycle(clip, true)) {
                            showUndo("已移入回收站") {
                                if (Library.recycle(clip, false)) {
                                    setStatus("已撤销移入回收站")
                                    refresh()
                                }
                            }
                        } else setStatus("移动失败")
                        refresh()
                    }
                    else -> edit(clip)
                }
            }.show()
    }

    fun completed(wav: File, ok: Boolean) {
        if (awaitingText == wav) awaitingText = null
        if (isDestroyed || !wav.exists()) return
        val text = Transcripts.read(wav)
        if (!holding && player == null && undoAction == null) setStatus(when {
            text.isNotEmpty() && quick -> text.take(36)
            ok || text.isNotEmpty() -> "已保存 · 长按胶囊可编辑或复制"
            else -> "原音已保存 · 长按胶囊可重试转写"
        })
        refresh()
    }

    private fun createScope() {
        scope = TextView(this).apply {
            textSize = 13f
            gravity = Gravity.CENTER
            minHeight = dp(44)
            setTextColor(if (panel) Color.WHITE else getColor(R.color.accent_blue_dark))
            background = if (panel) {
                pillChipBg(0xe6354054.toInt(), 0x55ffffff, 0x33ffffff)
            } else {
                pillChipBg(getColor(R.color.accent_blue_soft), getColor(R.color.accent_blue_stroke))
            }
            setPadding(dp(14), dp(8), dp(14), dp(8))
            maxLines = 2
            visibility = View.GONE
            PillRow.asButton(this)
            setOnClickListener {
                if (holding) return@setOnClickListener
                if (filter.enabled) choose(archived, trash) else choose(false)
            }
        }
        (list.parent as LinearLayout).apply {
            val scopeLp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = if (panel) Gravity.END else Gravity.START
                topMargin = dp(if (panel) 6 else 4)
                bottomMargin = dp(4)
                if (panel) marginEnd = dp(14)
            }
            addView(scope, indexOfChild(list), scopeLp)
        }
    }

    private fun updateScopeBar() {
        val showScope = !quick && (trash || filter.enabled || (panel && archived))
        if (!::scope.isInitialized) {
            if (!showScope) return
            createScope()
        }
        scope.visibility = if (showScope) View.VISIBLE else View.GONE
        if (!showScope) return
        val criteriaText = listOfNotNull(
            filter.color?.let { PillRow.names[it] },
            filter.query.take(12).ifEmpty { null }
        ).joinToString(" · ")
        scope.text = when {
            trash && filter.enabled -> "回收站 · $criteriaText  ×"
            trash -> "回收站 · 返回最近  ×"
            filter.enabled && archived -> "归档筛选：$criteriaText  ×"
            filter.enabled -> "筛选：$criteriaText  ×"
            else -> "归档 · 返回最近  ×"
        }
        scope.contentDescription = when {
            filter.enabled -> "清除筛选"
            trash -> "退出回收站"
            else -> "返回最近"
        }
    }

    // One stat per visible entry. Avoid constructing a Path and FileTime for every pill.
    private fun fileTime(file: File): Long? = try {
        val info = android.system.Os.stat(file.path)
        if (android.system.OsConstants.S_ISREG(info.st_mode))
            info.st_mtim.tv_sec * 1000L + info.st_mtim.tv_nsec / 1_000_000L
        else null
    } catch (_: android.system.ErrnoException) {
        null
    }

    private fun refresh() {
        cancelSearch()
        updateScopeBar()
        findViewById<View>(R.id.write).visibility = if (trash) View.GONE else View.VISIBLE
        record.visibility = if (trash || (panel && !holding && !showPanelRecord())) View.GONE else View.VISIBLE
        if (quick) {
            list.emptyView = null
            list.adapter = null
            clips = emptyList()
            list.visibility = View.GONE
            empty.visibility = View.VISIBLE
            empty.setText(R.string.quick_hint)
            return
        }
        empty.setText(if (archived) R.string.archived_empty else R.string.empty)
        if (!panel) {
            val isRecent = !archived && !trash && !filter.enabled
            val isArch = archived && !trash && !filter.enabled
            val isQuery = filter.enabled || trash
            active.setTextColor(if (isRecent) getColor(R.color.accent_blue_dark) else getColor(R.color.text_secondary))
            archive.setTextColor(if (isArch) getColor(R.color.accent_blue_dark) else getColor(R.color.text_secondary))
            active.paint.isFakeBoldText = isRecent
            archive.paint.isFakeBoldText = isArch
            active.isSelected = isRecent
            archive.isSelected = isArch
            searchButton?.apply {
                setTextColor(if (isQuery) getColor(R.color.accent_blue_dark) else getColor(R.color.text_secondary))
                paint.isFakeBoldText = isQuery
                isSelected = isQuery
            }
        } else {
            syncExpandButton()
            if (!archived) empty.setText(if (showPanelRecord()) R.string.pill_empty else R.string.pill_empty_keys)
        }
        if (filter.enabled) empty.text = "没有匹配的胶囊"
        else if (trash) empty.text = "回收站是空的"
        list.emptyView = empty
        val all = PillOrder.apply(Library.list(filesDir, archived, trash, ::fileTime), marks.getString(orderKey, "").orEmpty())
        val selected = filter
        if (selected.query.isBlank()) {
            showClips(if (selected.enabled) selected.select(all) { marks.getInt(it.name, 0) } else all)
        } else {
            val serial = generation
            list.adapter = null
            empty.text = "正在查找…"
            searchTask = thread(name = "capsule-find") {
                val results = selected.select(all) { marks.getInt(it.name, 0) }
                runOnUiThread {
                    if (serial == generation && !isDestroyed && resumed) {
                        searchTask = null
                        empty.text = "没有匹配的胶囊"
                        showClips(results)
                    }
                }
            }
        }
    }

    private fun showClips(results: List<File>) {
        val anchor = if (clips.isNotEmpty()) list.firstVisiblePosition else 0
        val top = list.getChildAt(0)?.top ?: 0
        clips = results
        if (undoAction == null && player == null && capture == null && !holding) {
            val hint = status.text.toString()
            val emptyHint = hint == "点筛选标签清除条件" || hint == "点上方标签返回最近" ||
                hint == "可从最近列表左滑归档"
            if (emptyHint || (results.isEmpty() && (filter.enabled || trash || archived) && isPassiveHint(hint))) {
                setStatus(defaultHint())
            }
        }
        val fmt by lazy(LazyThreadSafetyMode.NONE) { SimpleDateFormat("MM月dd日  HH:mm", Locale.CHINA) }
        list.adapter = object : BaseAdapter() {
            override fun getCount() = results.size
            override fun getItem(i: Int) = results[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, recycled: View?, parent: ViewGroup): View {
                val row = recycled as? PillRow ?: PillRow(this@MainActivity)
                val file = getItem(i)
                val open = showAll != expanded.contains(file)
                val text = if (open) Transcripts.read(file) else Transcripts.preview(file)
                val caption = if (text.isBlank() && Transcriber.busy(file))
                    "正在离线转写…" else text
                val date = if (open) fmt.format(Date(file.lastModified())) else ""
                val shown = if (open && Library.image(file).isFile) "图片 · 更多可查看\n$caption" else caption
                row.bind(file, shown, date, marks.getInt(file.name, 0),
                    open, currentPlayer == file, archived || trash, panel, trash) { type, color ->
                    if (capture == null) when (type) {
                        PillAction.TOGGLE -> {
                            list.prepareToggle(i, !open)
                            if (!expanded.add(file)) expanded.remove(file)
                            redraw()
                        }
                        PillAction.DRAG -> list.startDrag()
                        PillAction.EDIT -> { stopPlayer(); edit(file) }
                        PillAction.PLAY -> {
                            val same = currentPlayer == file
                            stopPlayer()
                            if (!same) play(file)
                            redraw()
                        }
                        PillAction.COPY -> if (text.isNotBlank()) {
                            getSystemService(android.content.ClipboardManager::class.java)
                                .setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.app_name), text))
                            setStatus("文字已复制")
                        }
                        PillAction.MORE -> { stopPlayer(); actions(file) }
                        PillAction.ARCHIVE -> moveClip(file)
                        PillAction.COLOR -> {
                            if (!trash) {
                                marks.edit().putInt(file.name, color).apply()
                                if (filter.enabled) refresh() else redraw()
                            }
                        }
                    }
                }
                return row
            }
        }
        if (anchor in 1 until clips.size) list.setSelectionFromTop(anchor, top)
    }

    private fun updateKeys() {
        if (panel) {
            record.visibility = if (!trash && (holding || showPanelRecord())) View.VISIBLE else View.GONE
            return
        }
        val service = VolumeService.connected
        val keysOn = service?.keysEnabled == true
        val show = getSharedPreferences(VolumeService.PREFS, MODE_PRIVATE)
            .getBoolean(VolumeService.EDGE, false)
        val edgeOn = service != null && show
        findViewById<Button>(R.id.keys).apply {
            setText(if (keysOn) R.string.key_on else R.string.key_label)
            setTextColor(if (keysOn) getColor(R.color.accent_blue_dark) else getColor(R.color.text_secondary))
            paint.isFakeBoldText = keysOn
            background = if (keysOn) pillChipBg(getColor(R.color.accent_blue_soft), getColor(R.color.accent_blue_stroke))
            else pillChipBg(getColor(R.color.surface_chip), getColor(R.color.surface_chip_stroke))
        }
        findViewById<Button>(R.id.edge).apply {
            setText(if (edgeOn) R.string.edge_on else R.string.edge_off)
            setTextColor(if (edgeOn) getColor(R.color.accent_blue_dark) else getColor(R.color.text_secondary))
            paint.isFakeBoldText = edgeOn
            background = if (edgeOn) pillChipBg(getColor(R.color.accent_blue_soft), getColor(R.color.accent_blue_stroke))
            else pillChipBg(getColor(R.color.surface_chip), getColor(R.color.surface_chip_stroke))
        }
    }

    private fun setShortcut(name: String, on: Boolean) {
        val prefs = getSharedPreferences(VolumeService.PREFS, MODE_PRIVATE)
        val service = VolumeService.connected
        prefs.edit().apply {
            // When starting from a disabled service, only activate the requested shortcut.
            if (service == null) {
                putBoolean(VolumeService.KEYS, false)
                putBoolean(VolumeService.EDGE, false)
            }
            putBoolean(name, on)
        }.apply()
        if (service == null && on) {
            try {
                startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (_: android.content.ActivityNotFoundException) {
                setStatus("请在系统无障碍设置中选择${getString(R.string.global_service)}")
            }
        } else service?.applySettings()
        updateKeys()
    }

    private fun edgeSettings() {
        val service = VolumeService.connected
        val enabled = service != null && getSharedPreferences(VolumeService.PREFS, MODE_PRIVATE)
            .getBoolean(VolumeService.EDGE, false)
        val message = "从屏幕右侧的黄色短条向左滑，或轻点短条打开胶囊。上下拖动可以改变位置。向右滑、点外侧或返回即可收起。" +
            "\n\n解锁后可在其他应用中使用。入口只接收短条区域的触摸，不读取屏幕，不自动录音。" +
            if (service == null) "\n\n请在无障碍设置中开启「${getString(R.string.global_service)}」。只开启侧边入口时，不接管音量键。" else ""
        AlertDialog.Builder(this).setTitle("屏幕右侧入口").setMessage(message)
            .setNegativeButton("返回", null)
            .setPositiveButton(when {
                enabled -> "关闭入口"
                service == null -> "去设置"
                else -> "开启入口"
            }) { _, _ -> setShortcut(VolumeService.EDGE, !enabled) }
            .show()
    }

    private fun keySettings() {
        val prefs = getSharedPreferences(VolumeService.PREFS, MODE_PRIVATE)
        val options = VolumeService.choices
        val selected = prefs.getInt(VolumeService.DELAY, 400)
        val service = VolumeService.connected
        val enabled = service?.keysEnabled == true
        val timing = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = getString(R.string.hold_duration, selected)
            textSize = 15f
            minHeight = dp(48)
            setTextColor(getColor(R.color.accent_blue_dark))
            background = pillChipBg(getColor(R.color.accent_blue_soft))
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(10), dp(24), dp(12))
            addView(timing, -1, -2)
            addView(TextView(context).apply {
                textSize = 15f
                setTextColor(getColor(R.color.text_primary))
                setLineSpacing(dp(3).toFloat(), 1f)
                setPadding(0, dp(12), 0, 0)
                text = getString(R.string.hold_explanation, getString(R.string.global_explanation))
            }, -1, -2)
        }
        val builder = AlertDialog.Builder(this)
            .setTitle(if (!enabled) "全局音量＋速记" else "全局音量＋速记已开启")
            .setView(ScrollView(this).apply {
                isVerticalScrollBarEnabled = true
                isScrollbarFadingEnabled = false
                addView(body)
            })
            .setNegativeButton("返回", null)
        timing.setOnClickListener {
            val current = prefs.getInt(VolumeService.DELAY, 400)
            AlertDialog.Builder(this).setTitle("选择长按阈值")
                .setNegativeButton("取消", null)
                .setSingleChoiceItems(options.map { "$it 毫秒" }.toTypedArray(),
                    options.indexOf(current)) { dialog, i ->
                    prefs.edit().putInt(VolumeService.DELAY, options[i]).apply()
                    timing.text = getString(R.string.hold_duration, options[i])
                    dialog.dismiss()
                }.show()
        }
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        builder.setPositiveButton(when {
            enabled -> "关闭全局按键"
            !mic -> "允许麦克风"
            service == null -> "去设置"
            else -> "开启全局按键"
        }) { _, _ ->
            if (!enabled && !mic) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2)
            else setShortcut(VolumeService.KEYS, !enabled)
        }
        builder.show()
    }

    private var resumed = false

    override fun onResume() {
        super.onResume()
        leftPlainPage = false
        resumed = true
        foreground = java.lang.ref.WeakReference(this)
        syncCaptureFooter()
        if (!panel) showHome(true)
        updateKeys()
        run {
            Transcriber.attach(this)
            val wav = awaitingText
            if (wav != null && !Transcriber.busy(wav)) {
                awaitingText = null
                if (wav.exists()) {
                    completed(wav, false) // Re-read the persisted result after a background job.
                    return
                }
                setStatus(defaultHint())
            }
        }
        refresh()
    }

    private fun start() {
        if (capture != null || VolumeService.busy) return
        if (getSystemService(android.media.AudioManager::class.java).mode != android.media.AudioManager.MODE_NORMAL) {
            setStatus("通话或其他应用正在使用音频，请稍后再试")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            setStatus(if (quick) "授权后请再次点按" else "授权后，请重新按住说话")
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        clearUndo()
        stopPlayer()
        holding = true
        cancel = false
        ready = false
        paint()
        val session = Capture(filesDir)
        capture = session
        VolumeService.busy = true
        thread(name = "capsule-audio") {
            val result = session.run {
                runOnUiThread {
                    if (holding && session === capture) {
                        ready = true
                        paint()
                        record.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
            }
            runOnUiThread {
                VolumeService.busy = false
                val saved = session.saved
                if (Transcriber.enabled(this@MainActivity) && saved != null) {
                    awaitingText = saved
                    Transcriber.submit(applicationContext, saved)
                }
                if (!isDestroyed && session === capture) {
                    if (saved != null) { archived = false; trash = false; filter = ClipFilter() }
                    capture = null
                    holding = false
                    paint()
                    setStatus(when {
                        saved == null || session.interrupted -> result
                        Transcriber.busy(saved) -> "原音已保存 · 正在离线转写…"
                        Transcriber.enabled(this@MainActivity) -> "已保存 · 长按胶囊可转写"
                        !quick -> "已保存 · 点胶囊展开"
                        else -> result
                    })
                    if (resumed) refresh()
                }
            }
        }
    }

    private fun paint() {
        if (panel) record.visibility = if (!trash && (holding || showPanelRecord())) View.VISIBLE else View.GONE
        volume.isEnabled = !holding
        record.text = when {
            !holding -> if (quick) "开始录音" else getString(R.string.hold)
            holdKey.pressed -> "松开音量＋保存"
            quick -> "停止并保存"
            cancel -> "松开取消"
            ready -> "松开保存"
            else -> "正在启动…"
        }
        setStatus(when {
            !holding -> "正在处理…"
            cancel -> "移回按钮继续录音"
            ready && holdKey.pressed -> "录音中 · 松开保存"
            ready -> if (quick) "录音中 · 点按保存" else "录音中 · 上滑取消"
            else -> "正在打开麦克风"
        })
        record.isPressed = holding && !quick
        val fill = getColor(when {
            !holding -> R.color.accent_blue
            cancel -> R.color.record_cancel
            else -> R.color.record_active
        })
        record.setTextColor(Color.WHITE)
        if (panel) {
            record.backgroundTintList = null
            record.background = pillChipBg(fill, 0xd8ffffff.toInt(), 0x33ffffff)
        } else record.backgroundTintList = ColorStateList.valueOf(fill)
    }

    private fun end(discard: Boolean) {
        if (!holding) return
        holding = false
        capture?.finish(discard)
        paint()
    }

    private fun play(file: File) {
        clearUndo()
        val p = MediaPlayer()
        currentPlayer = file
        player = p
        try {
            p.setDataSource(file.path)
            p.setOnCompletionListener { stopPlayer() }
            p.setOnErrorListener { _, _, _ -> stopPlayer(); setStatus("无法播放"); true }
            p.setOnPreparedListener { if (player === it) it.start() }
            p.prepareAsync()
            setStatus("正在回放 · 点按停止")
        } catch (_: Exception) {
            stopPlayer()
            setStatus("无法播放")
        }
    }

    private fun stopPlayer() {
        val hadPlayer = player != null
        player?.apply {
            setOnPreparedListener(null)
            setOnCompletionListener(null)
            setOnErrorListener(null)
            release()
        }
        currentPlayer = null
        player = null
        if (hadPlayer) {
            if (resumed) redraw()
            if (!holding && undoAction == null) setStatus(defaultHint())
        }
    }

    override fun onStop() {
        super.onStop()
        // The adapter closures hold a snapshot of files and the visible row trees.
        // onResume rebuilds them from disk. Keep the editor anchor while a draft is open.
        if (!editorDelegate.isInitialized() || !editor.active) {
            list.adapter = null
            list.emptyView = null
            clips = emptyList()
        }
        if (!isFinishing && !isChangingConfigurations && plainPage(allowExpanded = true)) {
            uiHandler.postDelayed(releasePage, 5000L)
        }
    }

    override fun onDestroy() {
        voiceDialog?.dismiss()
        uiHandler.removeCallbacks(releasePage)
        clearUndo()
        if (editorDelegate.isInitialized()) editor.dismiss()
        super.onDestroy()
    }

    override fun onPause() {
        clearUndo()
        cancelSearch()
        resumed = false
        Transcriber.detach(this)
        end(cancel)
        resetKey()
        if (player != null) stopPlayer()
        super.onPause()
    }
}
