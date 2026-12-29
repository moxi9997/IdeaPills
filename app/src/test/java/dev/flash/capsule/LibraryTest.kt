package dev.flash.capsule

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryTest {
    @get:Rule val dir = TemporaryFolder()
    @Test fun readsVisibleMetadataOnceAndSkipsVanishedFiles() {
        val older = dir.newFile("a.note")
        val newer = dir.newFile("b.wav")
        val gone = dir.newFile("gone.note")
        assertTrue(Library.archive(dir.newFile("hidden.note"), true))
        assertTrue(Library.recycle(dir.newFile("trash.wav"), true))
        val times = mapOf(older to 1001L, newer to 1002L)
        val reads = mutableListOf<java.io.File>()
        val result = Library.list(dir.root, false) { reads.add(it); times[it] }
        assertEquals(listOf(newer, older), result)
        assertEquals(3, reads.size)
        assertEquals(setOf(older, newer, gone), reads.toSet())
    }

    @Test fun ignoresDirectoriesWithClipSuffixes() {
        dir.newFolder("invalid.wav")
        dir.newFolder("invalid.note")
        assertTrue(Library.list(dir.root, false).isEmpty())
    }

    @Test fun existingAudioSurvivesArchiveAndLateTranscription() {
        val audio = dir.newFile("old.wav")
        audio.writeText("original")
        assertTrue(Library.archive(audio, true))
        assertTrue(Transcripts.save(audio, "晚到的转写"))
        assertEquals(listOf(audio), Library.list(dir.root, true))
        assertTrue(Library.list(dir.root, false).isEmpty())
        assertTrue(Library.archive(audio, false))
        assertEquals("original", audio.readText())
        assertEquals("晚到的转写", Transcripts.read(audio))
        assertTrue(Library.delete(audio))
        assertTrue(dir.root.listFiles()!!.isEmpty())
    }

    @Test fun blankNotesAndPartialFilesAreHidden() {
        assertNull(Library.create(dir.root, "  "))
        listOf("bad.part", "test.note.tmp", "lost.txt", "orphan.wav.archived").forEach { dir.newFile(it) }
        assertTrue(Library.list(dir.root, false).isEmpty())
        assertTrue(Library.list(dir.root, true).isEmpty())
    }

    @Test fun newestVisibleFilesFirstEvenWithMarkers() {
        val newest = dir.newFile("a.note")
        val oldest = dir.newFile("b.wav")
        val middle = dir.newFile("c.note")
        val archived = dir.newFile("d.wav")
        val trashed = dir.newFile("e.note")
        listOf(oldest, middle, newest, archived, trashed).forEachIndexed { i, file ->
            assertTrue(file.setLastModified(1700000000000L + 5000L * i))
        }
        assertTrue(Library.archive(archived, true))
        assertTrue(Library.recycle(trashed, true))
        assertEquals(listOf(newest, middle, oldest), Library.list(dir.root, false))
        assertEquals(listOf(archived), Library.list(dir.root, true))
        assertEquals(listOf(trashed), Library.list(dir.root, false, true))
    }

    @Test fun textEditsAndRemoval() {
        val note = Library.create(dir.root, "测试")!!
        assertEquals("测试", Transcripts.read(note))
        assertTrue(Transcripts.save(note, "编辑", true))
        assertEquals("编辑", Transcripts.read(note))
        assertTrue(Library.archive(note, true))
        assertTrue(Library.archive(note, true))
        assertTrue(Library.delete(note))
        assertFalse(Transcripts.save(note, "意外恢复", true))
        assertTrue(dir.root.listFiles()!!.isEmpty())
    }
}
