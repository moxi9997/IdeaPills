package dev.flash.capsule

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

object Wav {
    const val RATE = 16000
    const val HEADER = 44
    const val MAX_BYTES = RATE * 2 * 300

    fun finalize(out: RandomAccessFile, bytes: Int) {
        require(bytes in 2..MAX_BYTES && bytes % 2 == 0)
        check(out.length() == HEADER.toLong() + bytes)
        val header = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(bytes + 36).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2)
            .putShort(2).putShort(16).put("data".toByteArray()).putInt(bytes)
        out.seek(0)
        out.write(header.array())
        out.fd.sync()
    }

    fun valid(file: File): Boolean {
        val bytes = file.length() - HEADER
        if (bytes !in 2L..MAX_BYTES.toLong() || bytes % 2 != 0L) return false
        val header = ByteArray(HEADER)
        RandomAccessFile(file, "r").use { it.readFully(header) }
        val h = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        return h.int == 0x46464952 && h.int == bytes.toInt() + 36 && h.int == 0x45564157 &&
            h.int == 0x20746d66 && h.int == 16 && h.short.toInt() == 1 && h.short.toInt() == 1 &&
            h.int == RATE && h.int == RATE * 2 && h.short.toInt() == 2 && h.short.toInt() == 16 &&
            h.int == 0x61746164 && h.int == bytes.toInt()
    }

    fun commit(temp: File): File {
        val target = File(temp.parentFile, temp.nameWithoutExtension + ".wav")
        check(!target.exists() && temp.renameTo(target))
        return target
    }
}
