package dev.flash.capsule

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NightTwoTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun utf8PreviewAtEveryBoundary() {
        for (prefix in listOf("a","é","甲")) {
            for (count in 156..163) {
                val text = prefix.repeat(count) + "🌟中文📝".repeat(90)
                val file = Library.create(temp.root, text)!!
                val short = text.take(160).dropLastWhile { it.isHighSurrogate() }
                assertEquals(short, Transcripts.preview(file))
            }
        }
    }
    @Test fun firstLineOnlyAndNoTextSidecar() {
        val file = temp.newFile("item.wav")
        assertEquals("", Transcripts.preview(file))
        assertTrue(Transcripts.save(file,"小记\r\n" + "a".repeat(32000)))
        assertEquals("小记", Transcripts.preview(file))
    }
    @Test fun mixedMarkerNamesRemainDistinct() {
        val a = temp.newFile("same.note")
        val b = temp.newFile("same.wav")
        temp.newFile("same.wav.archived.tmp")
        temp.newFile("same.txt.trash")
        assertTrue(Library.archive(a,true))
        assertEquals(listOf(b), Library.list(temp.root,false))
        assertEquals(listOf(a), Library.list(temp.root,true))
        assertTrue(Library.recycle(a,true))
        assertEquals(listOf(a),Library.list(temp.root,false,true))
        assertTrue(Library.list(temp.root,true).isEmpty())
    }
    @Test fun quarterHoursRequireExplicitContext() {
        assertEquals("明天上午9点15分",SpeechText.format("明天上午九点一刻"))
        assertEquals("下午2点45分见",SpeechText.format("下午两点三刻见"))
        for (s in listOf("一刻钟","明天九点一刻","下午三点半径","下午两点一刻钟","上午零十点半","凌晨两点三分之一"))
            assertEquals(s, SpeechText.format(s))
    }
    @Test fun punctuationWithListsAndQuestions() {
        assertEquals("明天去行不行？", SpeechText.format("明天去行不行"))
        assertEquals("时间好不好？", SpeechText.format("时间好不好？"))
        assertEquals("第一件事修UI。第二件事备份", SpeechText.format("第一件事修UI第二件事备份"))
    }
}
