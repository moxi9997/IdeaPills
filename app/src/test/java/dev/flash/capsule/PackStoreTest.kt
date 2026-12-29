package dev.flash.capsule

import java.io.*
import java.util.zip.*
import org.junit.*
import org.junit.rules.TemporaryFolder

class PackStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val assets = File("src/offline/assets/zh")
    private val target get() = File(temp.root, "test.zip")
    private fun install(input: InputStream? = null, progress: (Int) -> Unit = {}) {
        PackStore.install(target, input, { File(assets, it.name).inputStream() }, progress) {
            check(it.renameTo(target))
        }
    }

    @Test fun downloadLayout() {
        Assume.assumeTrue("Run python3 tools/fetch-asr.py for the model integration test", assets.isDirectory)
        var last = 0
        install { check(it >= last); last = it }
        ZipFile(target).use { file ->
            Assert.assertEquals(4, file.size())
            PackStore.parts.forEach {
                Assert.assertEquals(it.size, file.getEntry("assets/zh/" + it.name).size)
            }
        }
    }

    @Test fun cancelLeavesNoPartialFile() {
        var canceled = false
        Assert.assertThrows(IllegalStateException::class.java) {
            PackStore.install(target, null, { ByteArrayInputStream(ByteArray(it.size.toInt())) }, {
                if (it >= 5) {
                    canceled = true
                    error("cancel")
                }
            }) { Assert.fail("Canceled download committed") }
        }
        Assert.assertTrue(canceled)
        Assert.assertEquals(0, temp.root.list()!!.size)
    }

    @Test fun rejectModifiedContent() {
        var committed = false
        Assert.assertThrows(IllegalArgumentException::class.java) {
            PackStore.install(target, null, { ByteArrayInputStream(ByteArray(it.size.toInt())) }, {}) { committed = true }
        }
        Assert.assertFalse(committed)
        Assert.assertEquals(0, temp.root.list()!!.size)
    }

    @Test fun rejectUnknownEntry() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { it.putNextEntry(ZipEntry("../tokens.txt")) }
        Assert.assertThrows(IllegalArgumentException::class.java) { install(bytes.toByteArray().inputStream()) }
        Assert.assertFalse(target.exists())
    }

    @Test fun rejectEmptyZip() {
        Assert.assertThrows(IllegalArgumentException::class.java) { install(byteArrayOf().inputStream()) }
        Assert.assertFalse(target.exists())
    }
}
