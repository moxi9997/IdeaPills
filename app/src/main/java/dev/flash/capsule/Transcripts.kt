package dev.flash.capsule

import java.io.File
import java.io.FileOutputStream

object Transcripts {
    private fun note(wav: File) = if (wav.extension == "note") wav else File(wav.parentFile, wav.nameWithoutExtension + ".txt")

    fun read(wav: File): String = runCatching {
        if (!wav.exists()) "" else note(wav).readText()
    }.getOrDefault("")

    /** Only the first line fits a collapsed row. Never read a full article on first layout. */
    fun preview(file: File): String = runCatching {
        val source = note(file)
        if (source != file && !source.isFile) return ""
        source.inputStream().use { input ->
            // Allow a full four-byte character to cross the 160-unit preview boundary.
            val bytes = ByteArray(484)
            var used = 0
            while (used < bytes.size) {
                val n = input.read(bytes, used, bytes.size - used)
                if (n <= 0) break
                used += n
            }
            val text = String(bytes, 0, used, Charsets.UTF_8)
            var end = minOf(text.length, 160)
            if (end > 0 && text[end - 1].isHighSurrogate()) end--
            text.substring(0, end).substringBefore('\n').trimEnd()
        }
    }.getOrDefault("")

    @Synchronized fun save(wav: File, text: String, overwrite: Boolean = false): Boolean {
        val target = note(wav)
        if ((wav.extension != "note" && !wav.isFile) || (overwrite && !wav.isFile) || text.isBlank() || (!overwrite && target.exists())) return false
        val tmp = File(target.path + ".tmp")
        return try {
            FileOutputStream(tmp).use {
                it.write(text.trim().toByteArray())
                it.fd.sync()
            }
            tmp.renameTo(target)
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    @Synchronized fun delete(wav: File): Boolean {
        val text = note(wav)
        if (!wav.delete()) return false
        return !text.exists() || text.delete()
    }
}
