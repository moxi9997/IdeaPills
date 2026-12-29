package dev.flash.capsule

import java.io.*
import java.util.UUID
import java.util.zip.*

/** Local, versioned archive. Entry names are matched, never resolved as output paths. */
object CapsuleBackup {
    const val IMAGE_LIMIT = 12 * 1024 * 1024
    private const val MAX_TOTAL = 512L * 1024 * 1024
    private const val MAX_COUNT = 10000
    private const val TEXT = 1024 * 1024
    private const val MAGIC = "FlashCapsule/1"
    data class Item(val file: File, val color: Int, val archive: Boolean, val trash: Boolean)
    class Result(val added: List<Item>, val skipped: Int)
    private val validName = Regex("[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}\\.(note|wav)")

    private fun parts(file: File) = listOf(file, File(file.parent, file.nameWithoutExtension + ".txt"),
        Library.image(file))

    private fun limit(part: Int, file: File): Int = when {
        part == 2 -> IMAGE_LIMIT
        part == 0 && file.extension == "wav" -> Wav.MAX_BYTES + Wav.HEADER
        else -> TEXT
    }

    private fun copy(input: InputStream, output: OutputStream, bytes: Int, buffer: ByteArray) {
        var left = bytes
        while (left > 0) {
            val n = input.read(buffer, 0, minOf(buffer.size, left))
            require(n > 0)
            output.write(buffer, 0, n)
            left -= n
        }
    }

    fun write(items: List<Item>, output: OutputStream) {
        require(items.size <= MAX_COUNT)
        val buffer = ByteArray(32768)
        var total = 0L
        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            zip.setLevel(1)
            zip.putNextEntry(ZipEntry("capsules.bin"))
            val data = DataOutputStream(zip)
            data.writeUTF(MAGIC)
            data.writeInt(items.size)
            items.forEach { (file, color, archived, trashed) ->
                require(validName.matches(file.name) && file.isFile && color in 0..4)
                data.writeUTF(file.name)
                data.writeLong(file.lastModified())
                data.writeByte(color)
                data.writeBoolean(archived)
                data.writeBoolean(trashed)
                parts(file).forEachIndexed { index, part ->
                    val length = when {
                        index == 1 && file.extension != "wav" -> 0L
                        !part.isFile -> 0L
                        else -> part.length()
                    }
                    require(length in 0..limit(index, file).toLong() && (index != 0 || length > 0))
                    total += length
                    require(total <= MAX_TOTAL)
                    data.writeInt(length.toInt())
                    if (length > 0) part.inputStream().use {
                        copy(it, data, length.toInt(), buffer)
                        require(it.read() == -1)
                    }
                }
            }
            data.writeUTF("end")
            zip.closeEntry()
        }
    }

    /** Validate in private staging storage, then merge without replacing existing records. */
    @Synchronized fun restore(dir: File, input: InputStream, validateImage: (File) -> Boolean): Result {
        val stage = File(dir, ".restore-" + UUID.randomUUID())
        check(stage.mkdir())
        val items = mutableListOf<Item>()
        val ids = HashSet<String>()
        val buffer = ByteArray(32768)
        var total = 0L
        try {
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                require(zip.nextEntry?.name == "capsules.bin")
                val data = DataInputStream(zip)
                require(data.readUTF() == MAGIC)
                val count = data.readInt()
                require(count in 0..MAX_COUNT)
                repeat(count) {
                    val name = data.readUTF()
                    require(validName.matches(name) && ids.add(name.substringBefore('.')))
                    val time = data.readLong()
                    val color = data.readUnsignedByte()
                    require(time >= 0 && color <= 4)
                    val file = File(stage, name)
                    val item = Item(file, color, data.readBoolean(), data.readBoolean())
                    parts(file).forEachIndexed { index, part ->
                        val n = data.readInt()
                        require(n in 0..limit(index, file) && (index != 0 || n > 0))
                        if (n == 0) return@forEachIndexed
                        require(index != 1 || file.extension == "wav")
                        total += n
                        require(total <= MAX_TOTAL)
                        part.outputStream().use { copy(data, it, n, buffer) }
                        when {
                            index == 2 -> require(validateImage(part))
                            part.extension == "wav" -> require(Wav.valid(part))
                            else -> require(part.readBytes().decodeToString(throwOnInvalidSequence = true).isNotBlank())
                        }
                    }
                    check(file.setLastModified(time))
                    if (item.archive) check(Library.archive(file, true))
                    if (item.trash) check(Library.recycle(file, true))
                    items += item
                }
                require(data.readUTF() == "end" && data.read() == -1 && zip.nextEntry == null)
            }
            val occupied = dir.list()?.mapTo(HashSet()) { it.substringBefore('.') } ?: error("storage")
            val added = items.filterNot { it.file.nameWithoutExtension in occupied }
            val moved = mutableListOf<File>()
            try {
                for (item in added) {
                    val file = item.file
                    // Publish the primary file only after its metadata is in place.
                    for (source in parts(file).drop(1) + listOf(File(file.path+".archived"), File(file.path+".trash"), file)) {
                        if (!source.exists()) continue
                        val target = File(dir, source.name)
                        check(!target.exists() && source.renameTo(target))
                        moved.add(target)
                    }
                }
            } catch (failure: Exception) {
                moved.asReversed().forEach { it.delete() }
                throw failure
            }
            return Result(added.map { Item(File(dir, it.file.name), it.color, it.archive, it.trash) }, items.size - added.size)
        } finally {
            stage.deleteRecursively()
        }
    }
}
