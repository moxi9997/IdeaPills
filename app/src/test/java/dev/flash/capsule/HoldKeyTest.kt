package dev.flash.capsule

import dev.flash.capsule.HoldKey.Action.*
import org.junit.Assert.*
import org.junit.Test

class HoldKeyTest {
    private val key = HoldKey()

    @Test fun disabledAndOrphanEventsPassThrough() {
        assertEquals(PASS, key.down(false, false, false))
        assertEquals(PASS, key.down(true, true, false))
        assertEquals(PASS, key.up(false))
    }

    @Test fun oneStartAndOneStop() {
        assertEquals(START, key.down(true, false, false))
        repeat(50) { assertEquals(CONSUME, key.down(true, true, true)) }
        assertEquals(SAVE, key.up(false))
        assertEquals(PASS, key.up(false))
    }

    @Test fun doesNotStopTouchRecording() {
        assertEquals(CONSUME, key.down(true, false, true))
        assertEquals(CONSUME, key.up(false))
    }

    @Test fun cancelAndResume() {
        assertEquals(START, key.down(true, false, false))
        assertEquals(CANCEL, key.up(true))
        assertFalse(key.pressed)
        assertEquals(START, key.down(true, false, false))
        assertEquals(SAVE, key.up(false))
    }
}
