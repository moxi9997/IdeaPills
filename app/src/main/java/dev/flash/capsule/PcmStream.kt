package dev.flash.capsule

import java.io.RandomAccessFile

/** Single-use PCM pump. Only complete samples successfully written count toward the WAV. */
internal class PcmStream {
    @Volatile private var stopped = false
    @Volatile var discarded = false
        private set
    var interrupted = false
        private set
    var bytes = 0
        private set

    fun finish(cancel: Boolean) {
        if (cancel) discarded = true
        stopped = true
    }

    val active get() = !stopped

    fun seal(out: RandomAccessFile): Boolean {
        if (discarded || bytes == 0) return false
        Wav.finalize(out, bytes)
        return true
    }

    fun write(
        out: RandomAccessFile,
        read: (ByteArray, Int) -> Int,
        ready: () -> Unit,
        onLevel: ((Float) -> Unit)?
    ) {
        val frame = ByteArray(640)
        var nextLevel = 0
        while (!stopped && bytes < Wav.MAX_BYTES) {
            // Request 10 ms for the first read, then 20 ms to keep steady-state wakeups low.
            val request = if (bytes == 0) 320 else minOf(frame.size, Wav.MAX_BYTES - bytes)
            val count = try {
                read(frame, request)
            } catch (_: IllegalStateException) {
                -1
            } catch (_: SecurityException) {
                -1
            }
            if (count !in 2..request || count % 2 != 0) {
                interrupted = true
                break
            }
            out.write(frame, 0, count)
            bytes += count
            if (bytes == count && !stopped) ready()
            if (onLevel != null && !stopped && bytes >= nextLevel) {
                var peak = 0
                for (i in 1 until count step 2) {
                    val sample = (frame[i].toInt() shl 8) or (frame[i - 1].toInt() and 255)
                    peak = maxOf(peak, kotlin.math.abs(sample))
                }
                onLevel(kotlin.math.sqrt(peak / 16384f).coerceAtMost(1f))
                nextLevel = bytes + 1920
            }
        }
    }
}
