package dev.flash.capsule

import android.app.Service
import android.content.Intent
import android.os.*
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Isolated process. Receives one read-only descriptor at a time via Binder. */
class RecognitionService : Service() {
    private val queue = Executors.newSingleThreadExecutor()
    private val outstanding = AtomicInteger()
    private var decoder: ChineseDecoder.Session? = null

    // Keep the recognizer isolated. It never receives directory access or network permissions.
    private fun session(pack: ParcelFileDescriptor?): ChineseDecoder.Session {
        decoder?.let { return it }
        val source = if (BuildConfig.DOWNLOAD_ASR && Build.VERSION.SDK_INT >= 30) {
            val loader = android.content.res.loader.ResourcesLoader()
            loader.addProvider(android.content.res.loader.ResourcesProvider.loadFromApk(requireNotNull(pack)))
            val context = createConfigurationContext(android.content.res.Configuration())
            context.resources.addLoaders(loader)
            context.assets
        } else assets
        return ChineseDecoder.Session(source, "zh").also { decoder = it }
    }
    private var closed = false
    @Suppress("DEPRECATION")
    private val inbox = Messenger(Handler(Looper.getMainLooper()) { message ->
        val audio = message.data.getParcelable<ParcelFileDescriptor>("audio")
        val pack = message.data.getParcelable<ParcelFileDescriptor>("model")
        val receiver = message.replyTo
        if (closed) {
            audio?.close()
            pack?.close()
            return@Handler true
        }
        outstanding.incrementAndGet()
        queue.execute {
            val start = SystemClock.elapsedRealtime()
            val result = Bundle()
            var success = false
            try {
                requireNotNull(audio)
                val size = audio.statSize
                val text = ParcelFileDescriptor.AutoCloseInputStream(audio).use {
                    session(pack).decode(it, size)
                }
                success = true
                if (text.isNotBlank()) result.putString("text", text)
            } catch (e: Exception) {
                Log.w("Capsule", "Decode failed: " + e.javaClass.simpleName)
            } catch (e: LinkageError) {
                Log.w("Capsule", "Native decoder unavailable")
            } finally {
                // Reuse only when a second job is already queued. No keep-alive timer.
                pack?.close()
                if (outstanding.decrementAndGet() == 0 || !success) {
                    decoder?.close()
                    decoder = null
                }
                val elapsed = SystemClock.elapsedRealtime() - start
                result.putLong("elapsed", elapsed)
                try { receiver?.send(Message.obtain().apply { data = result }) }
                catch (_: RemoteException) { /* Original WAV remains available for retry. */ }
            }
        }
        true
    })
    override fun onBind(intent: Intent) = inbox.binder
    override fun onDestroy() {
        closed = true
        queue.shutdown()
        super.onDestroy()
    }
}
