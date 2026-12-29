package dev.flash.capsule

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID

object Library {
    fun image(file: File) = File(file.parent, file.nameWithoutExtension + ".image")
    fun isArchived(file: File) = marker(file).exists()

    private fun marker(file: File) = File(file.path + ".archived")

    private fun trash(file: File) = File(file.path + ".trash")

    fun isRecycled(file: File) = trash(file).exists()

    // Keep the archive marker and file names unchanged so restoration is lossless.
    fun recycle(file: File, remove: Boolean): Boolean = runCatching {
        if (!file.isFile) return false
        val mark = trash(file)
        if (remove) mark.createNewFile() else mark.delete()
    }.getOrDefault(false)

    fun list(dir: File, archived: Boolean, recycled: Boolean = false,
             modified: (File) -> Long? = ::regularFileTime): List<File> {
        val entries = dir.list() ?: return emptyList()
        // Most directories have far fewer markers than recordings or transcripts.
        val removed = HashSet<String>()
        val stored = HashSet<String>()
        for (name in entries) {
            when {
                name.endsWith(".trash") -> removed.add(name.removeSuffix(".trash"))
                !recycled && name.endsWith(".archived") -> stored.add(name.removeSuffix(".archived"))
            }
        }
        val visible = ArrayList<Entry>()
        for (name in entries) {
            if (Thread.currentThread().isInterrupted) return emptyList()
            if (!name.endsWith(".wav") && !name.endsWith(".note")) continue
            if ((name in removed) != recycled) continue
            if (!recycled && (name in stored) != archived) continue
            // Avoid stat calls for hidden files and File allocations for marker names.
            val file = File(dir, name)
            val time = modified(file) ?: continue
            visible.add(Entry(file, time))
        }
        visible.sortWith { a, b -> b.time.compareTo(a.time) }
        return visible.map { it.file }
    }

    private fun regularFileTime(file: File): Long? = try {
        val info = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
        if (info.isRegularFile) info.lastModifiedTime().toMillis() else null
    } catch (_: IOException) {
        null // Deleted between list and stat.
    }

    private class Entry(val file: File, val time: Long)

    fun archive(file: File, archived: Boolean): Boolean = runCatching {
        if (!file.isFile) return false
        val mark = marker(file)
        when {
            mark.exists() == archived -> true
            archived -> mark.createNewFile()
            else -> mark.delete()
        }
    }.getOrDefault(false)

    fun create(dir: File, text: String): File? {
        val file = File(dir, UUID.randomUUID().toString() + ".note")
        return file.takeIf { Transcripts.save(it, text) }
    }

    fun delete(file: File): Boolean {
        val attachment = image(file)
        if (attachment.exists() && !attachment.delete()) return false
        if (!Transcripts.delete(file)) return false
        return listOf(marker(file), trash(file)).all { !it.exists() || it.delete() }
    }
}
