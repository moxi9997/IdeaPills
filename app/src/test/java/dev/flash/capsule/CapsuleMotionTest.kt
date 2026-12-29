package dev.flash.capsule

import org.junit.Assert.*
import org.junit.Test

class CapsuleMotionTest {
    @Test fun growsAndStops() {
        val widths = (0L..6000L step 60L).map { CapsuleMotion.width(236,326,it) }
        assertEquals(236,widths.first())
        assertTrue(widths.zipWithNext().all { it.first <= it.second })
        assertEquals(326,widths.last())
        assertEquals(326,CapsuleMotion.width(236,326,4200L))
    }
    @Test fun narrowWindowNeverOverflows() {
        assertEquals(200,CapsuleMotion.width(236,200,200))
    }
    @Test fun userActionsSuspendDeadline() {
        assertNull(CapsuleMotion.remaining(true,true))
        assertNull(CapsuleMotion.remaining(false,true))
        assertEquals(3200L,CapsuleMotion.remaining(false,false))
        assertEquals(6500L,CapsuleMotion.remaining(true,false))
    }
}
