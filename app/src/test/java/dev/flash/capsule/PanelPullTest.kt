package dev.flash.capsule

import org.junit.Assert.*
import org.junit.Test

class PanelPullTest {
    @Test fun pullCanReverseAndClamp() {
        val pull = PanelPull(200f)
        pull.move(230f, false)
        assertEquals(1f, pull.progress, 0f)
        pull.move(100f, false)
        assertEquals(.5f, pull.progress, 0f)
        assertNull(pull.result)
        pull.move(-8f, true)
        assertEquals(false, pull.result)
        assertEquals(0f, pull.progress, 0f)
    }

    @Test fun fastReleaseSurvivesLateAttachOnce() {
        val pull = PanelPull(220f)
        val id = PanelPull.offer(pull)
        pull.move(25f, true)
        assertEquals(true, PanelPull.take(id)?.result)
        assertNull(PanelPull.take(id))
    }

    @Test fun interruptedStreamCannotReopen() {
        val pull = PanelPull(210f)
        var notices = 0
        pull.listener = { notices++ }
        pull.move(95f, false)
        pull.cancel()
        pull.cancel()
        pull.move(140f, true)
        assertEquals(2, notices)
        assertEquals(false, pull.result)
    }

    @Test fun staleLaunchDoesNotConsumeNextGesture() {
        val first = PanelPull.offer(PanelPull(210f))
        val current = PanelPull(210f)
        val second = PanelPull.offer(current)
        assertNull(PanelPull.take(first))
        assertNull(PanelPull.take(0))
        assertSame(current, PanelPull.take(second))
    }

    @Test fun smallFingerJitterDoesNotCancel() {
        val pull = PanelPull(210f)
        pull.move(24f, false)
        pull.move(19f, true)
        pull.cancel()
        assertEquals(true, pull.result)
    }
}
