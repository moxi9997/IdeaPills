package dev.flash.capsule

import java.io.File

data class ClipFilter(val query: String = "", val color: Int? = null) {
    val enabled get() = query.isNotBlank() || color != null

    fun select(files: List<File>, mark: (File) -> Int): List<File> {
        val key = query.trim()
        return files.filter {
            !Thread.currentThread().isInterrupted &&
                (color == null || mark(it) == color) &&
                (key.isEmpty() || Transcripts.read(it).contains(key, ignoreCase = true))
        }
    }
}
