package io.github.huyatv.firetv.core

object StartupPolicy {
    // Both timestamps must use the same monotonic clock. Explicit errors bypass this policy.
    fun waiting(nowMs:Long,openedMs:Long,hasOutput:Boolean)=!hasOutput && nowMs-openedMs<20_000
}
