package io.github.huyatv.firetv.probe

import com.google.gson.GsonBuilder
import io.github.huyatv.firetv.core.*
import io.github.huyatv.firetv.data.*
import okhttp3.Request
import java.io.File
import java.net.URI
import kotlin.system.measureTimeMillis

/** Opt-in probe: production repository/HTTP client, discards downloaded media bytes. */
object NetworkProbe {
    private data class Segment(val url:String,val start:Double,val duration:Double)
    private fun request(url:String,ref:String)=Request.Builder().url(url).header("User-Agent",HuyaHttp.USER_AGENT).header("Referer",ref).header("Origin","https://www.huya.com").build()
    @JvmStatic fun main(args:Array<String>) {
        val reports=mutableListOf<Map<String,Any?>>()
        HuyaSession().use { session ->
            val repo=HuyaRepository(session::get)
            for(id in args) {
                try {
                    val room=repo.loadRoom(id); val source=AdaptivePolicy.chooseInitial(room.streams,0)
                    val ref="https://www.huya.com/${room.id}"
                    var base=source.url
                    var playlist=""
                    repeat(3) {
                        if(playlist.isNotEmpty() && playlist.contains("#EXTINF:")) return@repeat
                        HuyaHttp.mediaClient.newCall(request(base,ref)).execute().use { response ->
                            check(response.isSuccessful) { "Playlist HTTP ${response.code}" }
                            playlist=response.body!!.string().removePrefix("\uFEFF")
                        }
                        check(playlist.startsWith("#EXTM3U")) { "Not an HLS playlist" }
                        if(!playlist.contains("#EXTINF:")) base=URI(base).resolve(playlist.lineSequence().first { it.isNotBlank() && !it.startsWith('#') }).toString()
                    }
                    val segments=mutableListOf<Segment>(); var duration=0.0; var pending=0.0
                    for(raw in playlist.lineSequence()) {
                        val line=raw.trim()
                        if(line.startsWith("#EXTINF:")) pending=line.substringAfter(':').substringBefore(',').toDouble()
                        else if(line.isNotEmpty() && !line.startsWith('#') && pending>0) {
                            val url=URI(base).resolve(line).toString(); check(URI(url).scheme=="https") { "Segment requires cleartext HTTP" }
                            segments+=Segment(url,duration,pending); duration+=pending; pending=0.0
                        }
                    }
                    check(segments.isNotEmpty()) { "Empty media playlist" }
                    val offset=if(room.kind==ContentKind.LIVE) (duration-12).coerceAtLeast(0.0) else room.initialPositionMs/1000.0
                    val index=segments.indexOfFirst { it.start+it.duration>offset }
                    check(index>=0) { "Server replay position $offset exceeds playlist duration $duration" }
                    val chunks=segments.drop(index).take(4).map { segment ->
                        var bytes=0L; var status=0
                        val millis=measureTimeMillis {
                            HuyaHttp.mediaClient.newCall(request(segment.url,ref)).execute().use { response ->
                                status=response.code; check(response.isSuccessful) { "Segment HTTP $status" }
                                response.body!!.byteStream().use { input -> val buffer=ByteArray(8192); while(true) { val count=input.read(buffer); if(count<0) break; bytes+=count; check(bytes<64L*1024*1024) { "Unexpectedly large segment" } } }
                            }
                        }
                        mapOf("startSeconds" to segment.start,"mediaSeconds" to segment.duration,"http" to status,"bytes" to bytes,"downloadMs" to millis)
                    }
                    val replayCount=if(id=="29385237") repo.loadVideos(id,1).size else null
                    val report=mapOf("room" to id,"kind" to room.kind.name,"quality" to source.label,"cdn" to source.cdn,"variants" to room.streams.size,"serverOffsetSeconds" to offset,"playlistSeconds" to duration,"segments" to chunks,"replayCount" to replayCount,"ok" to true)
                    reports+=report
                    println("room=$id kind=${room.kind} quality=${source.label} source=${source.cdn} segments=${chunks.size} OK")
                } catch(error:Exception) { reports+=mapOf("room" to id,"ok" to false,"error" to (error.message ?: error.javaClass.simpleName)); println("room=$id FAILED: ${error.message}") }
            }
        }
        val output=File(System.getProperty("huyatv.probeReport") ?: "build/network-probe.json"); output.parentFile?.mkdirs()
        output.writeText(GsonBuilder().setPrettyPrinting().create().toJson(mapOf("observedAtEpochMs" to System.currentTimeMillis(),"reports" to reports)))
        check(reports.all { it["ok"]==true }) { "A live network probe failed; see ${output.absolutePath}" }
    }
}
