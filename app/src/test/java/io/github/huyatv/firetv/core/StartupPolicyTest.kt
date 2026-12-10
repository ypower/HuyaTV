package io.github.huyatv.firetv.core

import org.junit.Assert.*
import org.junit.Test

class StartupPolicyTest {
    @Test fun initialKeyframeGetsTwentySecondsOnTheMonotonicClock() {
        assertTrue(StartupPolicy.waiting(13_000,0,false))
        assertTrue(StartupPolicy.waiting(19_999,0,false))
        assertFalse(StartupPolicy.waiting(20_000,0,false))
        assertFalse(StartupPolicy.waiting(25_000,0,false))
    }
    @Test fun actualOutputImmediatelyEndsStartupGrace() {
        assertFalse(StartupPolicy.waiting(100,0,true))
        assertFalse(StartupPolicy.waiting(13_000,0,true))
    }
    @Test fun eachNewSourceGetsItsOwnBoundedGrace() {
        assertFalse(StartupPolicy.waiting(40_000,0,false))
        assertTrue(StartupPolicy.waiting(40_000,40_000,false))
        assertTrue(StartupPolicy.waiting(59_999,40_000,false))
        assertFalse(StartupPolicy.waiting(60_000,40_000,false))
    }
    @Test fun elapsedTimeUsesAnArbitraryMonotonicOrigin() {
        assertTrue(StartupPolicy.waiting(9_013_000,9_000_000,false))
        assertFalse(StartupPolicy.waiting(9_020_000,9_000_000,false))
    }
}
