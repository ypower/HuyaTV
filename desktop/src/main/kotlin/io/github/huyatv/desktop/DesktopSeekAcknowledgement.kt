package io.github.huyatv.desktop

/** A seek request is not acknowledged merely because VLC accepts its setter. */
class DesktopSeekAcknowledgement {
    var target:Long?=null;private set
    var timedOut=false;private set
    var attempts=0;private set
    private var requestedAt=0L
    private var appliedAt=0L
    private var nearSince:Long?=null
    fun clear() {target=null;timedOut=false;attempts=0;nearSince=null}
    fun request(position:Long,now:Long) {
        target=position.coerceAtLeast(0);timedOut=false;attempts=0;nearSince=null;requestedAt=now
    }
    fun poll(now:Long,actual:Long,seekable:Boolean,ready:Boolean,playing:Boolean):Long? {
        val wanted=target ?: return null
        if(now-requestedAt>15_000) {target=null;timedOut=true;return null}
        if(!seekable || !ready)return null
        fun apply():Long {attempts++;appliedAt=now;nearSince=null;return wanted}
        if(attempts==0)return apply()
        val elapsed=(now-appliedAt).coerceAtLeast(0)
        val close=actual>=wanted-1000 && actual<=wanted+(if(playing)elapsed else 0)+2000
        if(close) {
            if(nearSince==null)nearSince=now
            // VLC HLS can report the requested time optimistically, then replace it with a
            // decoded segment clock. Keep the logical target through that startup rollback.
            if(now-nearSince!!>=2500)target=null
        } else {
            nearSince=null
            if(elapsed>=1500 && attempts<3)return apply()
        }
        return null
    }
}
