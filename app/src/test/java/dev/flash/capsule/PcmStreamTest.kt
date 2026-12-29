package dev.flash.capsule

import java.io.IOException
import java.io.RandomAccessFile
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PcmStreamTest {
    @get:Rule val dir = TemporaryFolder()
    private val stream = PcmStream()

    @Test fun firstFrameIsWrittenBeforeReadyAndDeviceLossKeepsThePrefix() {
        val part = dir.newFile("first.part")
        val requests = mutableListOf<Int>()
        var prompts = 0
        RandomAccessFile(part, "rw").use { out ->
            out.seek(44)
            stream.write(out, { buffer, n ->
                requests += n
                buffer.fill(requests.size.toByte())
                if (requests.size == 3) -6 else n
            }, {
                assertEquals(364L, out.length())
                prompts++
            }, null)
            assertTrue(stream.interrupted)
            assertTrue(stream.seal(out))
        }
        assertEquals(listOf(320, 640, 640), requests)
        assertEquals(1, prompts)
        val saved = Wav.commit(part)
        assertTrue(Wav.valid(saved))
        val samples = saved.readBytes().drop(44).toByteArray()
        assertArrayEquals(ByteArray(320) { 1 } + ByteArray(640) { 2 }, samples)
    }

    @Test fun revokedPermissionAfterOneSampleKeepsOnlyThatSample() {
        RandomAccessFile(dir.newFile(), "rw").use { out ->
            out.seek(44)
            stream.write(out, { _, _ -> if (stream.bytes == 0) 2 else throw SecurityException() }, {}, null)
            assertTrue(stream.interrupted)
            assertTrue(stream.seal(out))
            assertEquals(46L, out.length())
        }
    }

    @Test fun cancelledReadCannotPublishOrSignalReady() {
        RandomAccessFile(dir.newFile(), "rw").use { out ->
            out.seek(44)
            stream.write(out, { _, n -> stream.finish(true); n }, { fail() }, { fail() })
            stream.finish(false)
            assertFalse(stream.seal(out))
        }
    }

    @Test fun emptyOrMisalignedInputNeverPublishes() {
        for (n in listOf(0, -6, 1, 321, 640)) {
            val pump = PcmStream()
            RandomAccessFile(dir.newFile(), "rw").use { out ->
                pump.write(out, { _, _ -> n }, { fail() }, null)
                assertFalse(pump.seal(out))
                assertEquals(0, pump.bytes)
            }
        }
    }

    @Test fun diskFailureCannotMasqueradeAsDeviceLoss() {
        RandomAccessFile(dir.newFile(), "r").use { out ->
            assertThrows(IOException::class.java) {
                stream.write(out, { _, n -> n }, { fail() }, null)
            }
            assertFalse(stream.interrupted)
            assertFalse(stream.seal(out))
        }
    }

    @Test fun finalRequestIsClampedAndWaveformCadenceIsBounded() {
        val f = dir.newFile()
        var ticks = 0
        RandomAccessFile(f, "rw").use { out ->
            out.seek(44)
            stream.write(out, { _, n -> n }, {}, { ticks++ })
            assertEquals(Wav.MAX_BYTES, stream.bytes)
            assertEquals(5000, ticks)
            assertTrue(stream.seal(out))
        }
        assertTrue(Wav.valid(f))
    }
}
