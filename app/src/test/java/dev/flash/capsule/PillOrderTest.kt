package dev.flash.capsule

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class PillOrderTest {
    private val files = listOf(File("a.wav"), File("b.note"), File("c.wav"))
    @Test fun initialOrder() = assertEquals(files, PillOrder.apply(files, ""))
    @Test fun dragDownAndUp() {
        val order = PillOrder.move(files, 0, 2)
        val moved = PillOrder.apply(files, order)
        assertEquals(listOf(files[1], files[2], files[0]), moved)
        assertEquals(files, PillOrder.apply(moved, PillOrder.move(moved,2,0)))
    }
    @Test fun deletedEntriesStayGoneAndNewEntriesStayFirst() {
        val incoming = File("new.note")
        assertEquals(listOf(incoming,files[2],files[0]),
            PillOrder.apply(listOf(incoming,files[0],files[2]),"b.note,c.wav,a.wav"))
    }
}
