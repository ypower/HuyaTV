package io.github.huyatv.firetv.core

class LiveReconnectPolicy {
    private var used=false
    // stablePlaybackMs counts continuous actual output since the latest source open.
    fun allow(kind:ContentKind,leaseExpired:Boolean,stablePlaybackMs:Long):Boolean {
        if(kind!=ContentKind.LIVE || leaseExpired) return false
        if(stablePlaybackMs>=30_000) used=false
        if(used) return false
        used=true
        return true
    }
    fun reset() { used=false }
}
