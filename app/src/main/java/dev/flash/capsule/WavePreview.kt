package dev.flash.capsule

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.*
import kotlin.math.abs
import kotlin.math.sqrt

/** Samples only the expanded, visible rows. The worker retires when the queue empties. */
class WavePreview(context: Context, private val file: File) : View(context) {
    companion object {
        private val reader = ThreadPoolExecutor(0, 1, 2, TimeUnit.SECONDS,
            LinkedBlockingQueue<Runnable>()) { task -> Thread(task, "capsule-wave") }
    }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x78ffffff
        strokeCap = Paint.Cap.ROUND
    }
    private var peaks: FloatArray? = null
    private var work: Future<*>? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (peaks != null) return
        work = reader.submit {
            val values = runCatching {
                RandomAccessFile(file, "r").use { input ->
                    val size = (input.length() - Wav.HEADER).coerceAtLeast(0L)
                    val buf = ByteArray(384)
                    FloatArray(96) { i ->
                        if (Thread.currentThread().isInterrupted) return@submit
                        input.seek(Wav.HEADER + size * i / 192 * 2)
                        val n = input.read(buf)
                        var peak = 0
                        for (b in 1 until n step 2) {
                            val sample = (buf[b].toInt() shl 8) or (buf[b - 1].toInt() and 255)
                            peak = maxOf(peak, abs(sample))
                        }
                        sqrt(peak / 16384f).coerceAtMost(1f)
                    }
                }
            }.getOrNull() ?: return@submit
            if (!Thread.currentThread().isInterrupted) post { peaks = values; invalidate() }
        }
    }

    override fun onDetachedFromWindow() {
        work?.cancel(true)
        work = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val y = height / 2f
        val values = peaks ?: return
        val step = width.toFloat() / values.size
        ink.strokeWidth = (step * .62f).coerceAtLeast(1.2f)
        values.forEachIndexed { index, v ->
            val x = (index + .5f) * step
            val amplitude = maxOf(1.2f, (y - ink.strokeWidth) * v)
            canvas.drawLine(x, y - amplitude, x, y + amplitude, ink)
        }
    }
}
