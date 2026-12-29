package dev.flash.capsule

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.*
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.concurrent.thread

internal object VoicePack {
    private const val ROOT = "https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-zh-14M-2023-02-23/resolve/204ad334e2e683fd295359930cc16fc0432a23ac/"
    class State(val installed: Boolean, val bundled: Boolean, val enabled: Boolean,
                val busy: Boolean, val progress: Int, val message: String)
    private val main = Handler(Looper.getMainLooper())
    private var listener: (() -> Unit)? = null
    private var task: Transfer? = null
    private var progress = 0
    private var message = ""
    fun observe(listener: () -> Unit) { this.listener = listener }
    fun detach(callback: () -> Unit) { if (listener === callback) listener = null }
    fun file(c: Context) = File(c.noBackupFilesDir, "zh-v1.zip")
    private fun installed(c: Context) = BuildConfig.OFFLINE_ASR && (!BuildConfig.DOWNLOAD_ASR || file(c).isFile)
    private fun prefs(c: Context) = c.getSharedPreferences("voice", Context.MODE_PRIVATE)
    fun enabled(c: Context) = installed(c) && prefs(c).getBoolean("enabled", true)
    fun snapshot(c: Context) = State(installed(c), !BuildConfig.DOWNLOAD_ASR, enabled(c),
        task != null, progress, message)
    fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("enabled", on).apply()
        message = ""
        listener?.invoke()
    }
    fun remove(c: Context) {
        if (!BuildConfig.DOWNLOAD_ASR || task != null) return
        message = if (file(c).delete()) "语音包已删除，胶囊和原音已保留" else "删除失败，请重试"
        listener?.invoke()
    }
    fun download(c: Context) = start(c.applicationContext, null)
    fun importZip(c: Context, uri: Uri) {
        if (uri.scheme == "content") start(c.applicationContext, uri)
    }
    fun cancel() {
        val job = task ?: return
        if (!job.stop()) return
        message = "正在取消…"
        listener?.invoke()
    }
    private class Transfer {
        @Volatile var stopped = false
        @Volatile var connection: HttpsURLConnection? = null
        private var committed = false
        @Synchronized fun stop(): Boolean {
            if (committed || stopped) return false
            stopped = true
            connection?.let { thread { it.disconnect() } }
            return true
        }
        @Synchronized fun commit(stage: File, target: File) {
            check(!stopped && stage.renameTo(target))
            committed = true
        }
        fun fetch(part: PackStore.Part): InputStream = object : InputStream() {
            private var input: InputStream? = null
            private var offset = 0L
            private var retries = 0
            private fun connect(): InputStream {
                val conn = URL(ROOT + part.name + "?download=true").openConnection() as HttpsURLConnection
                connection = conn
                conn.connectTimeout = 20000
                conn.readTimeout = 45000
                conn.setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0) conn.setRequestProperty("Range", "bytes=$offset-")
                check(!stopped)
                val code = conn.responseCode
                if (code != (if (offset > 0) 206 else 200)) throw IOException("HTTP $code")
                check(conn.url.protocol == "https")
                if (offset > 0) check(conn.getHeaderField("Content-Range")?.startsWith("bytes $offset-") == true)
                return conn.inputStream.also { input = it }
            }
            override fun read(): Int {
                val single = ByteArray(1)
                return if (read(single, 0, 1) < 0) -1 else single[0].toInt() and 255
            }
            override fun read(buffer: ByteArray, start: Int, length: Int): Int {
                while (!stopped) {
                    try {
                        val n = (input ?: connect()).read(buffer, start, length)
                        if (n < 0 && offset < part.size) throw EOFException()
                        if (n > 0) offset += n
                        return n
                    } catch (e: IOException) {
                        android.util.Log.w("VoicePack", "Download interrupted at $offset: " +
                            (if (e.message?.startsWith("HTTP ") == true) e.message?.take(8) else e.javaClass.simpleName))
                        close()
                        if (++retries > 3 || stopped) throw e
                        Thread.sleep(1000L * retries)
                    }
                }
                throw InterruptedIOException()
            }
            override fun close() {
                connection?.disconnect()
                connection = null
                runCatching { input?.close() }
                input = null
            }
        }
    }
    private fun start(c: Context, uri: Uri?) {
        if (!BuildConfig.DOWNLOAD_ASR || installed(c) || task != null) return
        val job = Transfer()
        task = job
        progress = 0
        message = if (uri == null) "正在下载并校验…" else "正在导入并校验…"
        listener?.invoke()
        thread(name = "voice-pack") {
            var last = -1
            val result = runCatching {
                val input = uri?.let { requireNotNull(c.contentResolver.openInputStream(it)) }
                input.use {
                    PackStore.install(file(c), it, job::fetch, { percent ->
                        check(!job.stopped)
                        if (percent != last) {
                            last = percent
                            main.post { if (task === job) { progress = percent; listener?.invoke() } }
                        }
                    }) { stage -> job.commit(stage, file(c)) }
                }
            }
            if (!job.stopped) result.exceptionOrNull()?.let {
                android.util.Log.w("VoicePack", "Install failed: " + it.javaClass.simpleName)
            }
            job.connection?.disconnect()
            main.post {
                task = null
                message = when {
                    job.stopped -> "已取消"
                    result.isSuccess -> {
                        prefs(c).edit().putBoolean("enabled", true).apply()
                        "安装成功，已开启离线转写"
                    }
                    result.exceptionOrNull()?.message == "space" -> "存储空间不足，请留出 26 MiB"
                    uri != null -> "导入失败，请选择完整的 IdeaPills-zh-v1.zip"
                    else -> "下载或校验失败，请检查网络后重试，或导入 ZIP"
                }
                listener?.invoke()
            }
        }
    }
}
