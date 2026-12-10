package io.github.huyatv.firetv.core

enum class PlaybackPhase { IDLE, BUFFERING, READY, ENDED }
enum class EndAction { REFRESH_ROOM, FINISHED }
class PlaybackCoordinator {
    // EOF can be a broken live endpoint; only metadata identifies a new programme.
    fun contentChanged(previousKind:ContentKind,previousVideoId:String,updatedKind:ContentKind,updatedVideoId:String)=
        previousKind!=updatedKind || previousVideoId!=updatedVideoId
    var playWhenReady:Boolean=true; private set
    var bufferingSince:Long?=null; private set
    var recoveryAttempts:Int=0; private set
    private var phase=PlaybackPhase.IDLE
    private var reachedReady=false
    private var eligibleStall=false
    private var ignoreUntil=0L
    private val stalls=java.util.ArrayDeque<Long>()
    private val authRefreshed=mutableSetOf<String>()
    fun sourceOpened(now:Long) {
        phase=PlaybackPhase.BUFFERING; bufferingSince=now; reachedReady=false
        eligibleStall=false; ignoreUntil=now+5000; stalls.clear()
    }
    fun phaseChanged(phase:PlaybackPhase,now:Long) {
        when(phase) {
            PlaybackPhase.BUFFERING -> if(this.phase!=PlaybackPhase.BUFFERING) {
                bufferingSince=now
                eligibleStall=this.phase==PlaybackPhase.READY && reachedReady && playWhenReady && now>=ignoreUntil
            }
            PlaybackPhase.READY -> {
                val start=bufferingSince
                if(this.phase==PlaybackPhase.BUFFERING && eligibleStall && playWhenReady && start!=null && now-start>=750) stalls.addLast(now)
                bufferingSince=null; eligibleStall=false; reachedReady=true
            }
            else -> { bufferingSince=null; eligibleStall=false }
        }
        this.phase=phase
    }
    fun playIntentChanged(wantsPlay:Boolean,now:Long) {
        if(playWhenReady!=wantsPlay) { ignoreUntil=now+5000; eligibleStall=false }
        playWhenReady=wantsPlay
    }
    fun intentionalSeek(now:Long) { ignoreUntil=now+5000; eligibleStall=false }
    fun frequentStalls(now:Long,lastSwitch:Long):Boolean {
        while(stalls.isNotEmpty() && stalls.first<now-60_000) stalls.removeFirst()
        return playWhenReady && now-lastSwitch>=10_000 && stalls.size>=3
    }
    fun allowAuthRefresh(sourceKey:String)=authRefreshed.add(sourceKey)
    fun beginRecovery():Boolean { recoveryAttempts++; return recoveryAttempts<=8 }
    fun resetRecovery() { recoveryAttempts=0; authRefreshed.clear(); stalls.clear() }
    fun target(stream:StreamVariant,kind:ContentKind,positionMs:Long)=RecoveryTarget(stream,if(kind==ContentKind.LIVE) 0 else positionMs.coerceAtLeast(0),playWhenReady)
    fun afterEnd(kind:ContentKind)=if(kind==ContentKind.VOD) EndAction.FINISHED else EndAction.REFRESH_ROOM
}
