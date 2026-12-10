package io.github.huyatv.firetv.core
object AdaptivePolicy {
    private fun ladder(streams:List<StreamVariant>,preferredProtocol:String)=streams.sortedWith(compareBy<StreamVariant> { it.bitrate.coerceAtLeast(1) }.thenBy { if(it.protocol==preferredProtocol) 0 else 1 }).distinctBy { it.bitrate }
    fun chooseInitial(streams:List<StreamVariant>,bandwidthBps:Long,preferredProtocol:String="hls"):StreamVariant {
        require(streams.isNotEmpty()) { "没有可用播放源" }
        val budget=if(bandwidthBps>0) (bandwidthBps*0.65).toLong() else 2_500_000L
        val candidates=ladder(streams,preferredProtocol)
        return candidates.lastOrNull { it.bitrate<=budget && (bandwidthBps>0 || it.height<=720) } ?: candidates.first()
    }
    fun decide(streams:List<StreamVariant>,current:StreamVariant,sample:PlaybackSample,lastSwitchMs:Long,automatic:Boolean,excludedIds:Set<String> = emptySet()):StreamVariant? {
        if(!automatic || sample.nowMs-lastSwitchMs<10_000) return null
        val options=ladder(streams.filterNot { it.id in excludedIds },current.protocol)
        if(sample.bufferedMs<5_000 && (sample.buffering || sample.bandwidthBps in 1 until (current.bitrate*1.3).toLong())) {
            val lower=options.filter { it.bitrate<current.bitrate }
            return lower.lastOrNull { sample.bandwidthBps>0 && it.bitrate<sample.bandwidthBps*0.65 } ?: lower.firstOrNull()
        }
        if(!sample.buffering && sample.nowMs-lastSwitchMs>=60_000 && sample.bufferedMs>=(if(sample.isLive) 8_000 else 20_000)) {
            return options.firstOrNull { it.knownBitrate && it.bitrate>current.bitrate && it.bitrate<sample.bandwidthBps*0.60 }
        }
        return null
    }
}
