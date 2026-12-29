package dev.flash.capsule

import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WavTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun shortClipPreservesSamples() {
        val part = folder.newFile("short.part")
        val pcm = byteArrayOf(3, 0, 5, 0)
        RandomAccessFile(part, "rw").use {
            it.seek(44)
            it.write(pcm)
            Wav.finalize(it, pcm.size)
        }
        val file = Wav.commit(part)
        assertEquals("short.wav", file.name)
        assertFalse(part.exists())
        val raw = file.readBytes()
        val h = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(raw, 0, 4))
        assertEquals(40, h.getInt(4))
        assertEquals("WAVE", String(raw, 8, 4))
        assertEquals(1, h.getShort(22).toInt())
        assertEquals(16000, h.getInt(24))
        assertEquals(32000, h.getInt(28))
        assertEquals(16, h.getShort(34).toInt())
        assertEquals(4, h.getInt(40))
        assertArrayEquals(pcm, raw.copyOfRange(44, raw.size))
    }

    @Test fun rejectsBrokenOrEmptyAudio() {
        RandomAccessFile(folder.newFile(), "rw").use { out ->
            for (n in listOf(0, 3, Wav.MAX_BYTES + 2)) {
                assertThrows(IllegalArgumentException::class.java) { Wav.finalize(out, n) }
            }
            assertThrows(IllegalStateException::class.java) { Wav.finalize(out, 640) }
        }
    }

    @Test fun keepsExistingClip() {
        val existing = folder.newFile("same.wav")
        existing.writeText("original")
        val part = folder.newFile("same.part")
        assertThrows(IllegalStateException::class.java) { Wav.commit(part) }
        assertTrue(part.exists())
        assertEquals("original", existing.readText())
    }

    @Test fun fullDuration() {
        RandomAccessFile(folder.newFile(), "rw").use {
            it.setLength(44L + 9600000L)
            Wav.finalize(it, Wav.MAX_BYTES)
            assertEquals(9600044L, it.length())
        }
    }
}
