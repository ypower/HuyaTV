package io.github.huyatv.firetv.core

import org.junit.Assert.*
import org.junit.Test

class LiveReconnectPolicyTest {
    @Test fun oneCachedReconnectIsAllowedUntilActualOutputHasBeenHealthyAgain() {
        val policy=LiveReconnectPolicy()
        assertTrue(policy.allow(ContentKind.LIVE,false,0))
        assertFalse(policy.allow(ContentKind.LIVE,false,0))
        assertFalse(policy.allow(ContentKind.LIVE,false,29_999))
        assertTrue(policy.allow(ContentKind.LIVE,false,30_000))
        assertFalse(policy.allow(ContentKind.LIVE,false,0))
        assertTrue(policy.allow(ContentKind.LIVE,false,90_000))
        assertFalse(policy.allow(ContentKind.LIVE,false,0))
    }
    @Test fun expiredLeaseAndNonLiveEofDoNotSpendTheUnusedReconnect() {
        val policy=LiveReconnectPolicy()
        assertFalse(policy.allow(ContentKind.LIVE,true,90_000))
        assertFalse(policy.allow(ContentKind.LOOP,false,90_000))
        assertFalse(policy.allow(ContentKind.VOD,false,90_000))
        assertTrue(policy.allow(ContentKind.LIVE,false,0))
        assertFalse(policy.allow(ContentKind.LIVE,false,0))
    }
    @Test fun ineligibleCallsCannotRenewAnAlreadySpentReconnect() {
        val policy=LiveReconnectPolicy()
        assertTrue(policy.allow(ContentKind.LIVE,false,0))
        assertFalse(policy.allow(ContentKind.LIVE,true,90_000))
        assertFalse(policy.allow(ContentKind.LOOP,false,90_000))
        assertFalse(policy.allow(ContentKind.LIVE,false,0))
    }
    @Test fun explicitResetAllowsOneNewAttemptWithoutHealthyOutput() {
        val policy=LiveReconnectPolicy()
        assertTrue(policy.allow(ContentKind.LIVE,false,0))
        assertFalse(policy.allow(ContentKind.LIVE,false,0))
        policy.reset()
        assertTrue(policy.allow(ContentKind.LIVE,false,0))
        assertFalse(policy.allow(ContentKind.LIVE,false,0))
    }
}
