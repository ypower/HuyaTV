package io.github.huyatv.desktop

import io.github.huyatv.firetv.core.*

/** A conservative playback experiment; it does not claim to estimate available bandwidth. */
class DesktopAdaptiveProbes {
    var origin:StreamVariant?=null;private set
    private var reachedReady=false
    private var lastTrouble=Long.MIN_VALUE/2
    fun reset() {origin=null;reachedReady=false;lastTrouble=Long.MIN_VALUE/2}
    fun begin(previous:StreamVariant) {origin=previous;reachedReady=false}
    fun opening() {reachedReady=false}
    fun ready() {reachedReady=true}
    fun trouble(now:Long) {origin=null;reachedReady=false;lastTrouble=now}
    fun candidate(streams:List<StreamVariant>,current:StreamVariant,automatic:Boolean,sampled:Boolean,now:Long,lastSwitch:Long,readySince:Long,excluded:Set<String> = emptySet()):StreamVariant? {
        if(!automatic || !sampled || !current.knownBitrate || current.bitrate<=0 || readySince<=0 ||
            now-readySince<60_000 || now-lastSwitch<60_000 || now-lastTrouble<120_000)return null
        val higher=streams.filter {it.knownBitrate && it.bitrate>current.bitrate}
        val next=higher.minByOrNull {it.bitrate} ?: return null
        val available=higher.filter {QualityOptions.key(it)==QualityOptions.key(next) && it.id !in excluded}
        if(available.isEmpty())return null
        return QualityOptions.onLine(available,available.first(),current.cdn,current.protocol)
    }
    fun rollback(now:Long,bufferingSince:Long?):StreamVariant? {
        val previous=origin ?: return null
        if(!reachedReady || bufferingSince==null || now-bufferingSince<750)return null
        trouble(now)
        return previous
    }
}
