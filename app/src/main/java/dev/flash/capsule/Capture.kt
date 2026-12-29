package dev.flash.capsule

import android.annotation.SuppressLint
import android.media.*
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

class Capture(private val dir: File, private val onLevel: ((Float) -> Unit)? = null) {
    private val stream = PcmStream()
    val interrupted get() = stream.interrupted
    var saved: File? = null
        private set
    private val started = SystemClock.elapsedRealtime()
    fun finish(cancel: Boolean) = stream.finish(cancel)

    @SuppressLint("MissingPermission")
    fun run(ready: () -> Unit): String {
        if (!stream.active) return if (stream.discarded) "已取消" else "未录到声音，请再按久一点"
        var temp: File? = null
        val rate = Wav.RATE
        val mono = AudioFormat.CHANNEL_IN_MONO
        val pcm = AudioFormat.ENCODING_PCM_16BIT
        try {
            val minimum = AudioRecord.getMinBufferSize(rate, mono, pcm)
            check(minimum > 0)
            val mic = AudioRecord(MediaRecorder.AudioSource.MIC, rate, mono, pcm, maxOf(minimum * 2, 4096))
            var released = false
            try {
                if (!stream.active) return if (stream.discarded) "已取消" else "未录到声音，请再按久一点"
                // Buffer the onset while the private output file is being created.
                mic.startRecording()
                check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                temp = File(dir, "${UUID.randomUUID()}.part")
                RandomAccessFile(temp, "rw").use { out ->
                    out.seek(Wav.HEADER.toLong())
                    stream.write(out, { frame, count -> mic.read(frame, 0, count) }, {
                        Log.i("Capsule", "firstFrameMs=" + (SystemClock.elapsedRealtime() - started))
                        ready()
                    }, onLevel)
                    mic.release()
                    released = true
                    if (!stream.seal(out)) return when {
                        stream.discarded -> "已取消"
                        interrupted -> "录音中断，未录到声音"
                        else -> "未录到声音，请再按久一点"
                    }
                }
            } finally {
                if (!released) mic.release()
            }
            if (stream.discarded) return "已取消"
            saved = Wav.commit(temp)
            Log.i("Capsule", "savedMs=" + stream.bytes / 32)
            return if (interrupted) "录音中断，已保留中断前的原音" else "已保存"
        } catch (e: Exception) {
            Log.e("Capsule", "capture failed", e)
            return "录音或保存失败，请检查麦克风和存储空间"
        } finally {
            if (saved == null) temp?.delete()
        }
    }
}
