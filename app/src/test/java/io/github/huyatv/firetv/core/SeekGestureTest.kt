package io.github.huyatv.firetv.core
import org.junit.Assert.*
import org.junit.Test

class SeekGestureTest {
    @Test fun tapIsOneStepAndOsRepeatCannotAccelerateIt() {
        val gesture=SeekGesture()
        assertEquals(5000,gesture.press(1,1000))
        assertEquals(0,gesture.press(1,1050))
        assertEquals(0,gesture.repeat(1449))
        gesture.release(1);assertEquals(0,gesture.repeat(2000))
    }
    @Test fun holdRepeatsAtControlledIntervalsAndDoesNotCatchUpAfterAStall() {
        val g=SeekGesture();g.press(-1,0)
        assertEquals(-5000,g.repeat(450));assertEquals(0,g.repeat(699))
        assertEquals(-5000,g.repeat(700));assertEquals(-30000,g.repeat(10000))
        assertEquals(-45000,g.totalDeltaMs);g.cancel();assertEquals(0,g.repeat(11000))
    }
    @Test fun longerHoldAcceleratesAtBoundariesAndFreshTapResetsSpeed() {
        for((elapsed,step) in listOf(1999L to 5000L,2000L to 10000L,4999L to 10000L,5000L to 20000L,9999L to 20000L,10000L to 30000L)) {
            val g=SeekGesture();assertEquals(5000L,g.press(1,100))
            assertEquals(0L,g.press(1,150)) // OS repeat must not restart hold time.
            assertEquals(step,g.repeat(100+elapsed))
            g.release(1);assertEquals(5000L,g.press(1,20000))
            assertEquals(5000L,g.repeat(20450))
            assertEquals(-5000L,g.press(-1,21000))
            assertEquals(-5000L,g.repeat(21450))
        }
    }
    @Test fun releasingOldDirectionDoesNotCancelNewDirection() {
        val g=SeekGesture();g.press(1,0);assertEquals(-5000,g.press(-1,100))
        g.release(1);assertEquals(-1,g.activeDirection);g.release(-1);assertEquals(0,g.activeDirection)
    }
    @Test fun positionsClampAndFeedbackShowsExactDestinationAndDelta() {
        assertEquals(0,SeekGesture.target(1000,60000,-5000))
        assertEquals(60000,SeekGesture.target(59000,60000,5000))
        assertEquals(Long.MAX_VALUE,SeekGesture.target(Long.MAX_VALUE-1,0,5000))
        assertEquals("12:35 / 01:20:00 · +5秒",SeekGesture.feedback(755000,4800000,5000))
        assertEquals("00:00 / 01:00 · −10秒",SeekGesture.feedback(0,60000,-10000))
    }
}
