package dev.flash.capsule

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Rc5Test {
    @get:Rule val temp = TemporaryFolder()

    @Test fun repeatedMovesAtEndStillDeliverRelease() {
        val pull = PanelPull(210f)
        var frames = 0
        pull.listener = { frames++ }
        repeat(120) { pull.move(220f + it, false) }
        assertEquals(1, frames)
        pull.move(350f, true)
        assertEquals(2, frames)
        assertEquals(true, pull.result)
    }

    @Test fun zeroTimestampAndFolderWithClipSuffix() {
        temp.newFolder("not-a-file.note")
        val f = temp.newFile("old.note")
        assertTrue(f.setLastModified(0L))
        assertEquals(listOf(f), Library.list(temp.root, false))
    }

    @Test fun archiveAndTrashAcrossMixedFileTypes() {
        val files = List(201) { i ->
            temp.newFile(if (i % 2 == 0) "$i.wav" else "$i.note").also {
                assertTrue(it.setLastModified(1700000000000 + i * 1000L))
                if (i % 3 == 0) assertTrue(Library.archive(it, true))
                if (i % 5 == 0) assertTrue(Library.recycle(it, true))
            }
        }
        val groups = files.reversed().groupBy {
            when { Library.isRecycled(it) -> 2; Library.isArchived(it) -> 1; else -> 0 }
        }
        assertEquals(groups[0], Library.list(temp.root, false))
        assertEquals(groups[1], Library.list(temp.root, true))
        assertEquals(groups[2], Library.list(temp.root, false, true))
    }

    @Test fun normalizeExplicitClocksOnly() {
        assertEquals("下午2点半提醒我", SpeechText.format("下午 两点半提醒我"))
        assertEquals("凌晨0点05分", SpeechText.format("凌晨零点5分"))
        assertEquals("下午25点半", SpeechText.format("下午25点半"))
        assertEquals("二点半径", SpeechText.format("二点半径"))
        assertEquals("下午三点一分贝", SpeechText.format("下午三点一分贝"))
        assertEquals("上午八点六十分", SpeechText.format("上午八点六十分"))
    }

    @Test fun splitExplicitDictationOnlyOnce() {
        val raw = "第一件事联系设计师第二件事取快递第三件事去开会"
        val expected = "第一件事联系设计师。第二件事取快递。第三件事去开会。"
        assertEquals(expected, SpeechText.format(raw))
        assertEquals(expected, SpeechText.format(expected))
        assertEquals("讨论一下第二件事", SpeechText.format("讨论一下第二件事"))
    }
}
