package io.github.huyatv.desktop

import java.time.LocalTime
import java.util.ArrayDeque

class DesktopPlaybackDiagnostics {
    private val entries=ArrayDeque<String>()
    @Synchronized fun record(text:String) {
        // Signed URLs and credentials must never be copied into the diagnostics dialog.
        val clean=text.replace(Regex("https?://\\S+"),"[播放地址]").take(700)
        entries.addLast("${LocalTime.now().withNano(0)} $clean")
        while(entries.size>80)entries.removeFirst()
    }
    @Synchronized fun recent()=entries.joinToString("\n")
}

/** VLC's input-byte delta is consumed throughput, not a network capacity or buffer estimate. */
class DesktopThroughput {
    private var bytes:Long?=null
    private var at=0L
    var bps=0L;private set
    fun reset() {bytes=null;at=0;bps=0}
    fun update(now:Long,totalBytes:Long):Long {
        val before=bytes
        if(before!=null && now>at && totalBytes>=before) {
            val measured=(totalBytes-before)*8000/(now-at)
            bps=if(bps==0L)measured else (bps*3+measured)/4
        }
        bytes=totalBytes;at=now
        return bps
    }
}

/** HLS segment cache callbacks alone do not prove that playback actually stalled. */
class DesktopPlaybackProgress {
    private var lastPosition=0L
    private var progressAt=0L
    fun reset(now:Long,position:Long=0) {lastPosition=position;progressAt=now}
    fun activity(now:Long) {progressAt=now}
    fun buffering(now:Long,position:Long,wantsPlay:Boolean,cache:Float):Boolean {
        if(!wantsPlay || kotlin.math.abs(position-lastPosition)>30) {lastPosition=position;progressAt=now}
        return wantsPlay && (if(cache<100f)now-progressAt>=1500 else now-progressAt>=3500)
    }
}
