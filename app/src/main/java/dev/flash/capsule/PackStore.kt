package dev.flash.capsule

import java.io.*
import java.security.MessageDigest
import java.util.zip.*

/** Only verified model assets enter the archive handed to the isolated recognizer. */
internal object PackStore {
    class Part(val name: String, val size: Long, val crc: Long, val sha: String)
    val parts = listOf(
        Part("decoder-epoch-99-avg-1.int8.onnx", 1888682L, 3704641514L, "22f123bb8cba9b38974b3df18a3f45e7081f4985ebb2e075d9f21f618c468bbf"),
        Part("encoder-epoch-99-avg-1.int8.onnx", 21621684L, 3961645917L, "1c556ea57cec304e55ec4b72e52c1cc098bb01476ed7d90f3de939fe126487b1"),
        Part("joiner-epoch-99-avg-1.int8.onnx", 1795562L, 3684379567L, "a7cf9d82757bdcf786059454495a9ca95e4bd7347f72473fc08d794475c36169"),
        Part("tokens.txt", 48697L, 3271948051L, "8b294db9045d6e5f94647f4c1eec1af4da143a75053c399611444b378ff966ac"),
    )
    private val total = parts.sumOf { it.size }
    fun install(target: File, source: InputStream?, fetch: (Part) -> InputStream,
                progress: (Int) -> Unit, commit: (File) -> Unit) {
        val stage = File(target.parentFile, target.name + ".part")
        try {
            stage.delete()
            if (stage.parentFile!!.usableSpace < total + 1048576) throw IOException("space")
            var written = 0L
            val buf = ByteArray(65536)
            ZipOutputStream(stage.outputStream().buffered()).use { out ->
                fun copy(part: Part, input: InputStream) {
                    val hash = MessageDigest.getInstance("SHA-256")
                    out.putNextEntry(ZipEntry("assets/zh/" + part.name).apply {
                        method = ZipEntry.STORED
                        size = part.size
                        crc = part.crc
                    })
                    var count = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        count += n
                        require(count <= part.size)
                        hash.update(buf, 0, n)
                        out.write(buf, 0, n)
                        written += n
                        progress((written * 99 / total).toInt())
                    }
                    require(count == part.size && hash.digest().joinToString("") { "%02x".format(it) } == part.sha)
                    out.closeEntry()
                }
                if (source == null) parts.forEach { part -> fetch(part).use { copy(part, it) } }
                else ZipInputStream(source.buffered()).use { zip ->
                    val remaining = parts.associateBy { it.name }.toMutableMap()
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        copy(requireNotNull(remaining.remove(entry.name)), zip)
                    }
                    require(remaining.isEmpty())
                }
            }
            commit(stage)
        } finally {
            stage.delete()
        }
    }
}
