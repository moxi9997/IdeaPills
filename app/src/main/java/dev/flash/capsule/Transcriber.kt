package dev.flash.capsule

import android.content.*
import android.os.*
import android.util.Log
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Access pending only on the main thread. No activity is retained by a job. */
object Transcriber {
    private val main = Handler(Looper.getMainLooper())
    private val writes = ThreadPoolExecutor(0, 1, 5L, TimeUnit.SECONDS,
        LinkedBlockingQueue<Runnable>()) { task -> Thread(task, "capsule-write") }
    // Android accepts one system recognition session at a time.
    private val systemQueue = java.util.ArrayDeque<Job>()
    private val pending = mutableSetOf<File>()
    private var current = WeakReference<MainActivity>(null)
    fun attach(activity: MainActivity) { current = WeakReference(activity) }
    fun detach(activity: MainActivity) {
        if (current.get() === activity) current.clear()
    }
    private var preview = WeakReference<MiniActivity>(null)
    fun preview(activity: MiniActivity) { preview = WeakReference(activity) }
    fun clearPreview(activity: MiniActivity) {
        if (preview.get() === activity) preview.clear()
    }
    fun busy(wav: File) = wav in pending

    fun enabled(context: Context) = SystemSpeech.enabled(context) || VoicePack.enabled(context)

    fun submit(context: Context, wav: File) {
        if (!enabled(context) || !pending.add(wav)) return
        Job(context.applicationContext, wav).start()
    }

    private class Job(val context: Context, val wav: File) : ServiceConnection {
        private var bound = false
        private var done = false
        private val timeout = Runnable { finish("") }
        private val receiver = Messenger(Handler(Looper.getMainLooper()) { message ->
            Log.i("Capsule", "decodeMs=" + message.data.getLong("elapsed"))
            finish(message.data.getString("text").orEmpty())
            true
        })
        fun start() {
            if (!SystemSpeech.enabled(context)) return local()
            systemQueue.addLast(this)
            if (systemQueue.size == 1) runSystem()
        }
        private fun runSystem() {
            fun next(text: String) {
                systemQueue.removeFirst()
                if (text.isNotBlank()) finish(text) else local()
                // Give Android time to release the previous recognition service binding.
                systemQueue.peekFirst()?.let { next -> main.postDelayed({ next.runSystem() }, 350) }
            }
            if (!SystemSpeech.enabled(context) || !wav.isFile || Library.isRecycled(wav)) return next("")
            SystemSpeech.run(context, wav) { _, text -> next(text) }
        }
        private fun local() {
            if (!BuildConfig.OFFLINE_ASR || !VoicePack.enabled(context)) return finish("")
            val intent = Intent().setClassName(context, "dev.flash.capsule.RecognitionService")
            bound = runCatching { context.bindService(intent, this, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
            if (bound) main.postDelayed(timeout, 120_000L) else finish("")
        }
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (done) return
            runCatching {
                ParcelFileDescriptor.open(wav, ParcelFileDescriptor.MODE_READ_ONLY).use { audio ->
                    val message = Message.obtain()
                    message.replyTo = receiver
                    message.data = Bundle().apply {
                        putParcelable("audio", audio)
                    }
                    val model = if (BuildConfig.DOWNLOAD_ASR)
                        ParcelFileDescriptor.open(VoicePack.file(context), ParcelFileDescriptor.MODE_READ_ONLY)
                        else null
                    model.use {
                        if (it != null) message.data.putParcelable("model", it)
                        Messenger(binder).send(message)
                    }
                }
            }.onFailure { finish("") }
        }
        override fun onNullBinding(name: ComponentName) = finish("")
        override fun onBindingDied(name: ComponentName) = finish("")
        override fun onServiceDisconnected(name: ComponentName) = finish("")
        private fun finish(text: String) {
            if (done) return
            done = true
            main.removeCallbacks(timeout)
            if (bound) context.unbindService(this)
            writes.execute {
                val ok = runCatching { Transcripts.save(wav, SpeechText.format(text)) }.getOrDefault(false)
                main.post {
                    pending.remove(wav)
                    preview.get()?.transcribed(wav)
                    current.get()?.completed(wav, ok)
                }
            }
        }
    }
}
