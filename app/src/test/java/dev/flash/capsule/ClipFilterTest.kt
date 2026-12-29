package dev.flash.capsule

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ClipFilterTest {
    @get:Rule val dir = TemporaryFolder()
    @Test fun searchByColorTextOrBoth() {
        val a = Library.create(dir.root,"Test 明天")!!
        val b = dir.newFile("voice.wav")
        Transcripts.save(b,"明天一起吃饭")
        val files = listOf(a,b)
        fun select(query: String, color: Int?) =
            ClipFilter(query,color).select(files) { if (it == a) 0 else 2 }
        assertEquals(files,select("明天",null))
        assertEquals(listOf(a),select(" test ",null))
        assertEquals(listOf(b),select("明天",2))
        assertEquals(listOf(b),select("",2))
        assertTrue(select("test",2).isEmpty())
    }
    @Test fun restoresToOriginalGroup() {
        for (archived in listOf(true,false)) {
            val note = Library.create(dir.root,"保留文字")!!
            Library.archive(note,archived)
            assertTrue(Library.recycle(note,true))
            assertFalse(Library.list(dir.root,archived).contains(note))
            assertTrue(Library.list(dir.root,false,true).contains(note))
            assertTrue(Library.recycle(note,false))
            assertTrue(Library.list(dir.root,archived).contains(note))
            assertEquals("保留文字",Transcripts.read(note))
        }
    }
    @Test fun lateTranscriptAndPurge() {
        val audio = dir.newFile("clip.wav")
        Library.archive(audio,true)
        Library.recycle(audio,true)
        assertTrue(Transcripts.save(audio,"晚到"))
        assertTrue(Library.isRecycled(audio))
        assertTrue(Library.delete(audio))
        assertTrue(dir.root.listFiles()!!.isEmpty())
        assertFalse(Transcripts.save(audio,"不应重建"))
    }
}
