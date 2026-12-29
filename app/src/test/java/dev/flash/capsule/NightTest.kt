package dev.flash.capsule

import org.junit.Test
import org.junit.Assert.*
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.*
import java.util.UUID

class NightTest {
    @get:Rule val temp = TemporaryFolder()
    private val dir get() = temp.root
    private fun pack(items: List<CapsuleBackup.Item>) = ByteArrayOutputStream().apply {
        CapsuleBackup.write(items, this)
    }.toByteArray()

    @Test fun archiveRoundTripAndRepeatedImport() {
        val a = Library.create(dir, "工作日")!!
        val b = File(dir, UUID.randomUUID().toString()+".wav")
        RandomAccessFile(b, "rw").use {
            it.setLength(364)
            Wav.finalize(it,320)
        }
        Transcripts.save(b,"明天上午开会")
        Library.image(a).writeText("image")
        val data = pack(listOf(CapsuleBackup.Item(a,2,false,false), CapsuleBackup.Item(b,4,true,true)))
        val target = temp.newFolder()
        val first = CapsuleBackup.restore(target, data.inputStream()) { it.readText() == "image" }
        assertEquals(listOf(2,4), first.added.map { it.color })
        val a2 = File(target,a.name)
        val b2 = File(target,b.name)
        assertEquals("image", Library.image(a2).readText())
        assertEquals("明天上午开会",Transcripts.read(b2))
        assertArrayEquals(b.readBytes(),b2.readBytes())
        assertTrue(Library.isArchived(b2) && Library.isRecycled(b2))
        assertTrue(Transcripts.save(a2, "手改", true))
        assertEquals(2,CapsuleBackup.restore(target,data.inputStream()){ true }.skipped)
        assertEquals("手改", Transcripts.read(a2))
        assertTrue(Library.delete(a2))
        assertFalse(Library.image(a2).exists())
    }

    @Test fun invalidImageNeverPublishesPartialBatch() {
        val a = Library.create(dir,"A")!!
        val b = Library.create(dir,"B")!!
        Library.image(b).writeText("wrong")
        val data = pack(listOf(a,b).map { CapsuleBackup.Item(it,0,false,false) })
        val target = temp.newFolder()
        assertTrue(runCatching { CapsuleBackup.restore(target,data.inputStream()){false} }.isFailure)
        assertTrue(target.list()!!.isEmpty())
    }

    @Test fun corruptRecordingRejected() {
        val file = File(dir, UUID.randomUUID().toString()+".wav")
        file.writeBytes(ByteArray(64))
        val data = pack(listOf(CapsuleBackup.Item(file,3,false,false)))
        val target = temp.newFolder()
        assertTrue(runCatching { CapsuleBackup.restore(target,data.inputStream()){true} }.isFailure)
        assertTrue(target.list()!!.isEmpty())
    }

    @Test fun truncatedBackupRejected() {
        val a = Library.create(dir,"文字")!!
        val data = pack(listOf(CapsuleBackup.Item(a,1,false,false)))
        val target = temp.newFolder()
        assertTrue(runCatching { CapsuleBackup.restore(target,data.copyOf(data.size/3).inputStream()){true} }.isFailure)
        assertTrue(target.list()!!.isEmpty())
    }

    @Test fun previewDoesNotChangeSavedBody() {
        val value = "很长的段落".repeat(5000) + "\n第二段"
        val a = Library.create(dir,value)!!
        assertEquals(value.take(160),Transcripts.preview(a))
        assertEquals(value,Transcripts.read(a))
    }

    @Test fun previewNeverSplitsSupplementaryCharacters() {
        val text = "甲".repeat(159) + "🌟提醒"
        val file = Library.create(dir, text)!!
        assertEquals(text.take(159), Transcripts.preview(file))
    }

    @Test fun swipeRequiresUnambiguousRightwardMotion() {
        val swipe = PanelSwipe()
        swipe.begin()
        assertFalse(swipe.move(3f,14f,false))
        assertFalse(swipe.move(100f,14f,false))
        swipe.begin()
        assertFalse(swipe.move(-11f,0f,false))
        assertFalse(swipe.move(100f,0f,false))
        swipe.begin()
        assertFalse(swipe.move(150f,0f,true))
    }

    @Test fun swipeCanReverseOrCancel() {
        val swipe = PanelSwipe()
        swipe.begin()
        assertTrue(swipe.move(80f,0f,false))
        assertFalse(swipe.release(21f))
        swipe.begin()
        assertTrue(swipe.move(80f,0f,false))
        swipe.cancel()
        assertFalse(swipe.release(90f))
        swipe.begin()
        assertTrue(swipe.move(80f,0f,false))
        assertTrue(swipe.release(90f))
    }

    @Test fun lightFormattingDoesNotRewriteIdentifiers() {
        assertEquals("周末一起去吗？",SpeechText.format(" 周末 一起去吗 "))
        assertEquals("明天上午9点05分开会",SpeechText.format("明天上午九点零五分开会"))
        assertEquals("这个数是三点一分",SpeechText.format("这个数是三点一分"))
        assertEquals("OnePlus 8T",SpeechText.format("OnePlus  8T"))
        assertEquals("",SpeechText.format("  "))
    }
}
