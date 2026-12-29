package dev.flash.capsule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TranscriptsTest {
    @get:Rule val folder = TemporaryFolder()
    @Test fun editsWinOverLateRecognition() {
        val clip = folder.newFile("memo.wav")
        assertTrue(Transcripts.save(clip, "手写", true))
        assertFalse(Transcripts.save(clip, "识别"))
        assertEquals("手写", Transcripts.read(clip))
        assertTrue(Transcripts.save(clip, "再次修改", true))
        assertEquals("再次修改", Transcripts.read(clip))
    }
    @Test fun emptyOrDeletedClipsCannotGainText() {
        val clip = folder.newFile("short.wav")
        assertFalse(Transcripts.save(clip, "  "))
        assertTrue(Transcripts.save(clip, "记得"))
        assertTrue(Transcripts.delete(clip))
        assertFalse(Transcripts.save(clip, "迟到的结果"))
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }
}
