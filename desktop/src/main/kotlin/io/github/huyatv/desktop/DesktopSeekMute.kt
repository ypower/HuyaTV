package io.github.huyatv.desktop

internal class DesktopSeekMute(private val read:()->Boolean,private val write:(Boolean)->Unit) {
    private var active=false
    private var desired:Boolean?=null
    private var released:Long?=null
    fun begin() {
        if(desired==null)desired=read()
        active=true
        released=null;write(true)
    }
    fun release(now:Long) {if(active)released=now}
    fun tick(now:Long,ready:Boolean) {
        val at=released ?: return
        if(now-at>=5000 || (now-at>=250 && ready))cancel()
    }
    fun cancel() {if(active) {active=false;released=null;write(desired ?: false)}}
    fun toggle() {desired=!(desired ?: read());write(if(active)true else desired!!)}
}
