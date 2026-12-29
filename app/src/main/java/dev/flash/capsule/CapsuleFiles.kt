package dev.flash.capsule

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.CalendarContract
import android.widget.ImageView
import android.widget.Toast
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Only runs in response to a visible user action. No storage or calendar permissions. */
internal class CapsuleFiles(private val host: Activity, private val changed: () -> Unit) {
    private val marks = host.getSharedPreferences("pill_marks", Context.MODE_PRIVATE)
    private val dir get() = host.filesDir
    private val resolver get() = host.contentResolver
    private companion object {
        const val EXPORT = 501
        const val RESTORE = 502
        const val PICTURE = 503
        val working = AtomicBoolean()
    }

    private fun tell(message: String) {
        Toast.makeText(host.applicationContext, message, Toast.LENGTH_SHORT).show()
    }
    private fun launch(intent: Intent, request: Int = -1) {
        try {
            if (request < 0) host.startActivity(intent) else host.startActivityForResult(intent, request)
        } catch (_: RuntimeException) { tell("未找到可用的应用") }
    }

    private fun task(refresh: Boolean = true, block: () -> String) {
        if (!working.compareAndSet(false, true)) return tell("请等待上一次操作完成")
        thread(name = "capsule-files") {
            var success = true
            val result = try { block() } catch (_: Exception) {
                success = false
                "未完成，请检查文件格式、大小和存储空间"
            } finally { working.set(false) }
            host.runOnUiThread {
                tell(result)
                if (success && refresh && !host.isDestroyed && !host.isFinishing) changed()
            }
        }
    }

    fun calendar(text: String) {
        val now = System.currentTimeMillis()
        launch(Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
            putExtra(CalendarContract.Events.TITLE, text.lineSequence().first().take(100))
            putExtra(CalendarContract.Events.DESCRIPTION, text.take(16000))
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, now + 3600000L)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, now + 5400000L)
        })
    }

    fun share(text: String) {
        if (text.isBlank()) return tell("没有可分享的文字")
        if (text.length > 80000) return tell("文字过多，请分批分享")
        launch(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }, "分享胶囊文字"))
    }

    fun export() {
        AlertDialog.Builder(host).setTitle("导出未加密的备份？")
            .setMessage("包括最近、归档和回收站的文字、原音、图片与颜色。请保存在可信位置，导出期间保持应用运行。")
            .setNegativeButton("取消", null).setPositiveButton("选择位置") { _, _ ->
                launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    type = "application/zip"
                    addCategory(Intent.CATEGORY_OPENABLE)
                    putExtra(Intent.EXTRA_TITLE, "IdeaPills-" + System.currentTimeMillis() + ".zip")
                }, EXPORT)
            }.show()
    }

    fun pick(image: Boolean) {
        launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (image) "image/*" else "application/zip"
        }, if (image) PICTURE else RESTORE)
    }

    fun result(code: Int, uri: Uri) {
        if (uri.scheme != "content") return
        when (code) {
            EXPORT -> task(refresh = false) {
                val files = listOf(false, true).flatMap { archived ->
                    val key = if (archived) "order_archive" else "order_recent"
                    PillOrder.apply(Library.list(dir, archived), marks.getString(key, "").orEmpty())
                } + Library.list(dir, false, true)
                val entries = files.map { CapsuleBackup.Item(it, marks.getInt(it.name, 0),
                    Library.isArchived(it), Library.isRecycled(it)) }
                checkNotNull(resolver.openOutputStream(uri, "wt")).use { CapsuleBackup.write(entries, it) }
                "已备份 ${files.size} 条胶囊"
            }
            RESTORE -> AlertDialog.Builder(host).setTitle("合并本地备份？")
                .setMessage("跳过本机已有的同一条胶囊，不覆盖修改，不删除记录。请保持应用运行。")
                .setNegativeButton("取消", null).setPositiveButton("恢复") { _, _ ->
                    task {
                        val existing = listOf(false, true).associateWith { archive ->
                            val key = if (archive) "order_archive" else "order_recent"
                            PillOrder.apply(Library.list(dir, archive), marks.getString(key, "").orEmpty())
                        }
                        val restored = checkNotNull(resolver.openInputStream(uri)).use {
                            CapsuleBackup.restore(dir, it, ::validImage)
                        }
                        val prefs = marks.edit()
                        restored.added.forEach { prefs.putInt(it.file.name, it.color) }
                        existing.forEach { (archive, current) ->
                            val added = restored.added.filter { it.archive == archive && !it.trash }.map { it.file }
                            if (added.isNotEmpty()) prefs.putString(if (archive) "order_archive" else "order_recent",
                                (current + added).joinToString(",") { it.name })
                        }
                        prefs.apply()
                        "新增 ${restored.added.size} 条，跳过 ${restored.skipped} 条"
                    }
                }.show()
            PICTURE -> addImage(uri, "")
        }
    }

    private fun validImage(file: File): Boolean {
        val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, info)
        return info.outWidth in 1..2048 && info.outHeight in 1..2048 && info.outMimeType == "image/jpeg"
    }

    fun addImage(uri: Uri, caption: String) {
        if (uri.scheme != "content") return tell("无法读取此图片")
        task {
            val output = File(dir, UUID.randomUUID().toString() + ".note")
            val image = Library.image(output)
            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                val size = info.size
                val max = maxOf(size.width, size.height)
                require(max in 1..65535 && size.width.toLong() * size.height <= 128000000L)
                if (max > 2048) decoder.setTargetSize((size.width * 2048 / max).coerceAtLeast(1),
                    (size.height * 2048 / max).coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            try {
                image.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 91, it)) }
                require(image.length() <= CapsuleBackup.IMAGE_LIMIT)
                check(Transcripts.save(output, caption.ifBlank { "图片胶囊" }))
            } finally {
                bitmap.recycle()
                if (!output.exists()) image.delete()
            }
            "图片已保存，可点正文添加说明"
        }
    }

    private var previewPending = false

    fun viewImage(file: File, visible: () -> Boolean) {
        if (previewPending) return
        previewPending = true
        val metrics = host.resources.displayMetrics
        val width = metrics.widthPixels
        val height = (metrics.heightPixels * .72f).toInt()
        thread(name = "capsule-picture") {
            val bitmap = runCatching {
                val image = Library.image(file)
                require(validImage(image))
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(image)) { decoder, info, _ ->
                    val (w, h) = previewSize(info.size.width, info.size.height, width, height)
                    decoder.setTargetSize(w, h)
                }
            }.getOrNull()
            host.runOnUiThread {
                previewPending = false
                if (host.isFinishing || host.isDestroyed || !visible()) {
                    bitmap?.recycle()
                    return@runOnUiThread
                }
                if (bitmap == null) return@runOnUiThread tell("图片无法打开")
                val view = ImageView(host).apply {
                    setImageBitmap(bitmap)
                    adjustViewBounds = true
                    maxHeight = height
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    contentDescription = "胶囊图片"
                }
                AlertDialog.Builder(host).setView(view).setPositiveButton("关闭", null)
                    .setOnDismissListener { view.setImageDrawable(null) }.show()
            }
        }
    }
}
