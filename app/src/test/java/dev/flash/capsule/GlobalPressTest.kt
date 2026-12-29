package dev.flash.capsule
import dev.flash.capsule.GlobalPress.Result.*
import org.junit.Assert.*
import org.junit.Test

class GlobalPressTest {
    private val key = GlobalPress()
    @Test fun cancelWhileHeldConsumesRepeatsAndRelease() {
        key.down(10,false,true)
        key.fire(10,true)
        key.windowClosed()
        assertFalse(key.active(10))
        assertEquals(CONSUME,key.down(10,true,true))
        assertEquals(CONSUME,key.up(10,false))
        assertEquals(ARM,key.down(20,false,true))
    }
    @Test fun missingReleaseAfterCancelCannotBlockNextPress() {
        key.down(10,false,true)
        key.fire(10,true)
        key.windowClosed()
        assertEquals(ARM,key.down(20,false,true))
        assertEquals(OPEN,key.fire(20,true))
        assertFalse(key.active(10))
        assertEquals(CONSUME,key.up(10,false))
        assertEquals(SAVE,key.up(20,false))
    }
    @Test fun systemDelayCountsTowardsHold() {
        assertEquals(400L, GlobalPress.remainingMs(400, 0))
        assertEquals(250L, GlobalPress.remainingMs(400, 150))
        assertEquals(707L, GlobalPress.remainingMs(800, 93))
    }
    @Test fun staleKeysCannotLaunchImmediately() {
        assertEquals(150L, GlobalPress.remainingMs(250, 1700))
        assertEquals(250L, GlobalPress.remainingMs(400, 1700))
        assertEquals(400L, GlobalPress.remainingMs(400, -1))
    }
    @Test fun allThresholdsPreserveMinimumPhysicalHold() {
        for (delay in listOf(250, 400, 600, 800)) {
            for (elapsed in 0L..1000L) {
                val wait = GlobalPress.remainingMs(delay, elapsed)
                assertTrue(wait >= 150L && elapsed + wait >= delay)
            }
        }
    }
    @Test fun disabledLockedBusyAndOrphanKeysPass() {
        assertEquals(PASS,key.down(2,false,false))
        assertEquals(PASS,key.down(2,true,true))
        assertEquals(PASS,key.up(2,false))
    }
    @Test fun tapRaisesOnceAndTimerBecomesStale() {
        assertEquals(ARM,key.down(10,false,true))
        assertEquals(RAISE,key.up(10,false))
        assertEquals(CONSUME,key.fire(10,true))
        assertFalse(key.active(10))
        assertEquals(PASS,key.up(10,false))
    }
    @Test fun holdProducesOneOpenOneSave() {
        key.down(1,false,true)
        assertEquals(OPEN,key.fire(1,true))
        repeat(50) { assertEquals(CONSUME,key.down(1,true,true)) }
        assertEquals(CONSUME,key.fire(1,true))
        assertTrue(key.active(1))
        assertEquals(SAVE,key.up(1,false))
        assertFalse(key.active(1))
    }
    @Test fun earlyReleasePreventsLateWindow() {
        key.down(10,false,true)
        key.fire(10,true)
        key.up(10,false)
        key.down(20,false,true)
        assertFalse(key.active(10))
        assertEquals(CONSUME,key.up(10,false))
        assertEquals(OPEN,key.fire(20,true))
        assertEquals(DISCARD,key.up(20,true))
    }
    @Test fun serviceShutdownCancelsPending() {
        key.down(10,false,true)
        key.reset()
        assertEquals(CONSUME,key.fire(10,true))
        assertEquals(PASS,key.up(10,false))
    }
    @Test fun blockedAtDeadlineDoesNotLaunch() {
        key.down(10,false,true)
        assertEquals(DISCARD,key.fire(10,false))
        assertFalse(key.active(10))
        assertEquals(PASS,key.up(10,false))
        assertEquals(CONSUME,key.fire(10,true))
    }
}
