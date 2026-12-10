package io.github.huyatv.desktop

import io.github.huyatv.firetv.core.StreamVariant
import io.github.huyatv.firetv.core.Inputs
import io.github.huyatv.firetv.core.QualityOptions
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import java.nio.file.*

data class RoomBookmark(val id:String, val name:String="", val title:String="", val cover:String="", val kind:String="")
class FavoritesStore(private val file:Path, private val seedDefault:Boolean=true) {
    private var bookmarks=read()
    @Synchronized fun rooms():List<RoomBookmark> = bookmarks.toList()
    @Synchronized fun upsert(room:RoomBookmark) {
        val id=Inputs.room(room.id); require(id==room.id) { "无效房间号" }
        val next=bookmarks.toMutableList(); val index=next.indexOfFirst { it.id==id }; val old=next.getOrNull(index)
        val updated=room.copy(name=room.name.ifBlank { old?.name.orEmpty() },title=room.title.ifBlank { old?.title.orEmpty() },cover=room.cover.ifBlank { old?.cover.orEmpty() },kind=room.kind.ifBlank { old?.kind.orEmpty() })
        if(index<0) next.add(updated) else next[index]=updated
        if(next!=bookmarks) { write(next); bookmarks=next }
    }
    @Synchronized fun remove(id:String) { val next=bookmarks.filterNot { it.id==id }; write(next); bookmarks=next }
    private fun read():List<RoomBookmark> = runCatching {
        if(!Files.exists(file)) return@runCatching defaultRooms()
        JsonParser.parseString(Files.readString(file)).asJsonArray.mapNotNull { element ->
            runCatching {
                val obj=element.asJsonObject
                fun value(key:String)=obj.get(key)?.takeUnless { it.isJsonNull }?.asString.orEmpty()
                val id=value("id"); require(Inputs.room(id)==id)
                RoomBookmark(id,value("name"),value("title"),value("cover"),value("kind"))
            }.getOrNull()
        }.distinctBy { it.id }
    }.getOrElse { defaultRooms() }
    private fun defaultRooms()=if(seedDefault) listOf(RoomBookmark("29385237")) else emptyList()
    private fun write(rooms:List<RoomBookmark>) {
        val parent=file.toAbsolutePath().parent; Files.createDirectories(parent)
        val temporary=Files.createTempFile(parent,"rooms-",".tmp")
        try {
            Files.writeString(temporary,GsonBuilder().setPrettyPrinting().create().toJson(rooms))
            try { Files.move(temporary,file.toAbsolutePath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING) }
            catch(_:AtomicMoveNotSupportedException) { Files.move(temporary,file.toAbsolutePath(),StandardCopyOption.REPLACE_EXISTING) }
        } finally { Files.deleteIfExists(temporary) }
    }
}
object DesktopPlaybackOptions {
    fun lines(streams:List<StreamVariant>,current:StreamVariant)=streams.filter {QualityOptions.key(it)==QualityOptions.key(current)}.distinctBy {it.id}
    fun chooseLine(streams:List<StreamVariant>, current:StreamVariant, cdn:String):StreamVariant? =
        lines(streams,current).filter {it.cdn==cdn}.sortedBy {if(it.protocol=="hls")0 else 1}.firstOrNull()
}
object ControlVisibility {
    fun visible(fullscreen:Boolean, playing:Boolean, menuOpen:Boolean, now:Long, lastInteraction:Long)=
        !playing || menuOpen || now-lastInteraction<5000
}
