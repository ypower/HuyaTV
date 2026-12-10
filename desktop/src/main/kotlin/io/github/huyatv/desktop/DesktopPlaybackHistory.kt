package io.github.huyatv.desktop

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.nio.file.*

/** Local VOD resume positions; matches the APK's 30 second end margin and 50 item bound. */
class DesktopPlaybackHistory(private val file:Path) {
    private val positions=linkedMapOf<String,Long>().apply {
        runCatching { JsonParser.parseString(Files.readString(file)).asJsonObject.entrySet().forEach { (id,value)->
            if(valid(id) && value.asLong>0) put(id,value.asLong)
        } }
        while(size>50) remove(keys.first())
    }
    @Synchronized fun position(videoId:String)=positions[videoId] ?: 0L
    @Synchronized fun save(videoId:String,positionMs:Long,durationMs:Long) {
        if(!valid(videoId)) return
        val value=if(positionMs<=0 || (durationMs>0 && durationMs-positionMs<30_000)) 0 else positionMs
        if(value==0L) { if(positions.remove(videoId)==null)return }
        else {
            if(positions[videoId]==value)return
            positions.remove(videoId);positions[videoId]=value
            while(positions.size>50)positions.remove(positions.keys.first())
        }
        val json=JsonObject();positions.forEach { (id,position)->json.addProperty(id,position) }
        writeDesktopJson(file,json.toString())
    }
    private fun valid(id:String)=id.matches(Regex("[0-9]{1,20}"))
}

internal fun writeDesktopJson(file:Path,text:String) {
    val target=file.toAbsolutePath();Files.createDirectories(target.parent)
    val temporary=Files.createTempFile(target.parent,"player-",".tmp")
    try {
        Files.writeString(temporary,text)
        try {Files.move(temporary,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE)}
        catch(_:AtomicMoveNotSupportedException) {Files.move(temporary,target,StandardCopyOption.REPLACE_EXISTING)}
    } finally {Files.deleteIfExists(temporary)}
}
