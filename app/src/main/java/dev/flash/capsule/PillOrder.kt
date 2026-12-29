package dev.flash.capsule

import java.io.File

object PillOrder {
    // Files recorded after a manual reorder always appear above the ordered group.
    fun apply(files: List<File>, saved: String): List<File> {
        if (saved.isBlank()) return files
        val ranks = saved.split(',').withIndex().associate { it.value to it.index }
        return files.sortedBy { ranks[it.name] ?: -1 }
    }

    fun move(files: List<File>, from: Int, to: Int): String {
        require(from in files.indices && to in files.indices)
        val names = files.map { it.name }.toMutableList()
        names.add(to, names.removeAt(from))
        return names.joinToString(",")
    }
}
