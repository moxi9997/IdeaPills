package dev.flash.capsule

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.*
import android.speech.*
import android.system.Os
import android.system.OsConstants
import java.io.File

internal object SpeechPolicy {
    fun mandarin(languages: List<String>) = languages.any {
        it.replace('_','-').lowercase() in setOf("zh-cn","zh-hans-cn","zh-hans","zh","cmn-hans-cn","cmn-cn")
    }
    fun accept(bytes: Long, offset: Long, result: String) =
        bytes > 44 && offset == bytes && result.isNotBlank()
}

/** Main-thread only. No generic (potentially online) recognizer. */
internal object SystemSpeech {
    private const val KEY = "tested_system_zh"
    private fun prefs(c: Context) = c.getSharedPreferences("voice", Context.MODE_PRIVATE)
    fun enabled(c: Context) = Build.VERSION.SDK_INT >= 33 && prefs(c).getString(KEY, null) == Build.FINGERPRINT
    fun enable(c: Context, on: Boolean) {
        prefs(c).edit().putString(KEY, if (on) Build.FINGERPRINT else null).apply()
    }
    fun available(c: Context) = Build.VERSION.SDK_INT >= 33 &&
        runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(c) }.getOrDefault(false)

    private var active: Session? = null
    enum class Status { READY, MISSING, UNSUPPORTED, ERROR, BUSY }
    fun run(c: Context, wav: File?, complete: (Status, String) -> Unit): () -> Unit {
        if (Build.VERSION.SDK_INT < 33 || !available(c)) {
            complete(Status.UNSUPPORTED, "")
            return {}
        }
        if (active != null) {
            complete(Status.BUSY, "")
            return {}
        }
        val session = Session(c.applicationContext, wav, complete)
        active = session
        session.start()
        return { session.close() }
    }

    @android.annotation.TargetApi(33)
    private class Session(val app: Context, val wav: File?, val complete: (Status, String) -> Unit)
        : RecognitionListener, RecognitionSupportCallback {
        private val main = Handler(Looper.getMainLooper())
        private var recognizer: SpeechRecognizer? = null
        private var descriptor: ParcelFileDescriptor? = null
        private val deadline = Runnable { finish(Status.ERROR) }
        private val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        fun start() {
            main.postDelayed(deadline, 4500)
            runCatching {
                val service = SpeechRecognizer.createOnDeviceSpeechRecognizer(app)
                recognizer = service
                service.setRecognitionListener(this)
                service.checkRecognitionSupport(request, app.mainExecutor, this)
            }.onFailure { finish(Status.ERROR) }
        }

        override fun onSupportResult(support: RecognitionSupport) {
            if (active !== this) return
            if (!SpeechPolicy.mandarin(support.installedOnDeviceLanguages)) return finish(Status.MISSING)
            if (wav == null) return finish(Status.READY)
            runCatching {
                // Recordings use a fixed 44-byte WAV header, followed by mono PCM16.
                val fd = ParcelFileDescriptor.open(wav, ParcelFileDescriptor.MODE_READ_ONLY)
                descriptor = fd
                require(fd.statSize in 46L..9600044L)
                Os.lseek(fd.fileDescriptor, 44L, OsConstants.SEEK_SET)
                request.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, fd)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
                main.removeCallbacks(deadline)
                main.postDelayed(deadline, 6000 + fd.statSize / 32)
                recognizer!!.startListening(request)
            }.onFailure { finish(Status.ERROR) }
        }

        override fun onResults(results: Bundle?) {
            if (active !== this) return
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            // Binder duplicates share a file offset. Reject results from services ignoring the input.
            val consumed = runCatching {
                val fd = requireNotNull(descriptor)
                SpeechPolicy.accept(fd.statSize, Os.lseek(fd.fileDescriptor, 0, OsConstants.SEEK_CUR), text)
            }.getOrDefault(false)
            if (consumed) finish(Status.READY, text) else finish(Status.ERROR)
        }
        override fun onError(error: Int) = finish(Status.ERROR)
        private fun finish(status: Status, result: String = "") {
            if (active !== this) return
            close()
            complete(status, result)
        }
        fun close() {
            if (active !== this) return
            active = null
            main.removeCallbacks(deadline)
            runCatching { recognizer?.cancel() }
            runCatching { recognizer?.destroy() }
            runCatching { descriptor?.close() }
        }
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}
