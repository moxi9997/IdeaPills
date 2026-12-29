package dev.flash.capsule

import dev.flash.capsule.EdgeGesture.Action.*
import org.junit.Assert.assertEquals
import org.junit.Test

class EdgeGestureTest {
    private val gesture = EdgeGesture()
    @Test fun swipeOpensOnlyOnce() {
        assertEquals(WAIT, gesture.move(-15f, 0f))
        assertEquals(OPEN, gesture.move(-26f, 5f))
        assertEquals(IGNORE, gesture.release(-65f, 5f))
    }
    @Test fun tapAndFastFlickBothOpen() {
        assertEquals(OPEN, gesture.release(3f, 4f))
        gesture.begin()
        assertEquals(OPEN, gesture.release(-55f, 4f))
    }
    @Test fun verticalDragStaysVertical() {
        assertEquals(DRAG, gesture.move(-3f, 20f))
        assertEquals(DRAG, gesture.release(-62f, 7f))
    }
    @Test fun outwardAndPartialGesturesDoNotOpen() {
        assertEquals(IGNORE, gesture.release(14f, 2f))
        gesture.begin()
        assertEquals(WAIT, gesture.release(-15f, 2f))
    }
}
