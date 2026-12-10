package io.github.huyatv.firetv.core
data class RecoveryTarget(val stream:StreamVariant,val positionMs:Long,val playWhenReady:Boolean)
object RecoveryPolicy {
    fun refreshed(streams:List<StreamVariant>,current:StreamVariant?,automatic:Boolean,bandwidthBps:Long,contentChanged:Boolean=false):StreamVariant? {
        if(streams.isEmpty()) return null
        if(current==null || (automatic && contentChanged)) return AdaptivePolicy.chooseInitial(streams,bandwidthBps)
        streams.firstOrNull { it.id==current.id }?.let { return it }
        val candidates=streams.filter { if(automatic) it.bitrate<=current.bitrate else QualityOptions.key(it)==QualityOptions.key(current) }
        return if(candidates.isEmpty()) { if(automatic) AdaptivePolicy.chooseInitial(streams,bandwidthBps) else null } else AdaptivePolicy.chooseInitial(candidates,bandwidthBps)
    }
    fun next(streams:List<StreamVariant>,current:StreamVariant,failed:Set<String>,automatic:Boolean,kind:ContentKind,positionMs:Long,playWhenReady:Boolean,preferLower:Boolean=false):RecoveryTarget? {
        val available=streams.filter { it.id !in failed && it.id!=current.id }
        val same=available.filter {QualityOptions.key(it)==QualityOptions.key(current)}.sortedWith(compareBy<StreamVariant> { if(it.cdn!=current.cdn) 0 else 1 }.thenBy { if(it.protocol=="hls") 0 else 1 }).firstOrNull()
        val lower=if(automatic) available.filter { it.bitrate<current.bitrate }.maxByOrNull { it.bitrate } else null
        val next=(if(preferLower) lower ?: same else same ?: lower) ?: return null
        return RecoveryTarget(next,if(kind==ContentKind.LIVE) 0 else positionMs.coerceAtLeast(0),playWhenReady)
    }
}
