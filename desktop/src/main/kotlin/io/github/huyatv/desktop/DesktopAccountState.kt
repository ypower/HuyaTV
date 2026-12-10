package io.github.huyatv.desktop

import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import io.github.huyatv.firetv.core.Inputs
import io.github.huyatv.firetv.data.AccountService
import io.github.huyatv.firetv.data.HuyaFollow
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.file.*

internal fun atomicAccountWrite(file:Path,bytes:ByteArray) {
    val target=file.toAbsolutePath();Files.createDirectories(target.parent)
    val temp=Files.createTempFile(target.parent,"account-",".tmp")
    try {
        Files.write(temp,bytes)
        try {Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)}
        catch(_:AtomicMoveNotSupportedException) {Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING)}
    } finally {Files.deleteIfExists(temp)}
}

data class DesktopFavoriteChange(val owner:String,val room:RoomBookmark,val following:Boolean,val revision:Long)
data class DesktopFavoriteAttempt(val change:DesktopFavoriteChange,val canonicalRoomId:String,val targetConfirmed:Boolean=true)
data class DesktopFavoriteResult(val owner:String,val follows:List<HuyaFollow>,val attempts:List<DesktopFavoriteAttempt>,val writeErrors:Int)

/** Public following metadata only. Authentication is kept separately in the DPAPI vault. */
class DesktopAccountState(private val file:Path) {
    private data class Scope(
        val hidden:MutableSet<String> = linkedSetOf(),
        val privatePins:MutableSet<String> = linkedSetOf(),
        val linked:MutableSet<String> = linkedSetOf(),
        val aliases:MutableMap<String,String> = linkedMapOf(),
        var rooms:List<RoomBookmark> = emptyList()
    )
    private val scopes=linkedMapOf<String,Scope>()
    private val actions=mutableListOf<DesktopFavoriteChange>()
    private var revision=0L
    var recoveryWarning="";private set
    private var readOnly=false
    init {
        runCatching {read()}.onFailure {
            scopes.clear();actions.clear();revision=0
            val backup=file.resolveSibling("${file.fileName}.damaged-${java.util.UUID.randomUUID()}.bak")
            val preserved=runCatching {Files.copy(file,backup)}.isSuccess
            readOnly=!preserved
            recoveryWarning=if(preserved)"收藏同步缓存损坏，已保留备份，请重新同步"else"收藏同步缓存损坏，暂时只读；本地收藏仍可查看"
        }
    }
    private fun scope(owner:String):Scope {
        val id=owner.ifBlank {"local"};require(id=="local" || id.matches(Regex("[0-9]{1,20}"))) {"账号标识无效"}
        return scopes.getOrPut(id) {Scope()}
    }
    private fun valid(id:String)=Inputs.room(id)
    @Synchronized fun canonical(owner:String,id:String):String {
        var current=valid(id);val seen=mutableSetOf<String>();val aliases=scope(owner).aliases
        while(seen.add(current)) {current=aliases[current] ?: return current}
        return valid(id)
    }
    @Synchronized fun rememberCanonical(owner:String,id:String,target:String) {
        val source=valid(id);val destination=canonical(owner,target)
        val changed=source!=destination && canonical(owner,destination)!=source
        if(changed)scope(owner).aliases[source]=destination
        // Learning an alias may join two separately queued rooms. Only the newest intent survives.
        val compacted=coalesce(owner)
        if(changed || compacted)save()
    }
    private fun latest(owner:String)=actions.filter {it.owner==owner}.groupBy {canonical(owner,it.room.id)}
        .values.map {rows->rows.maxBy {it.revision}}.sortedBy {it.revision}
    private fun coalesce(owner:String):Boolean {
        val current=latest(owner).toSet()
        return actions.removeAll {it.owner==owner && it !in current}
    }
    @Synchronized fun pending(owner:String)=latest(owner)
    @Synchronized fun enqueue(owner:String,room:RoomBookmark,following:Boolean):DesktopFavoriteChange {
        require(owner.isNotBlank() && owner!="local") {"请先登录虎牙账号"};scope(owner)
        val value=room.copy(id=valid(room.id),name=room.name.take(80))
        val id=canonical(owner,value.id)
        coalesce(owner)
        check(actions.size<2000 || actions.any {it.owner==owner && canonical(owner,it.room.id)==id}) {"待同步收藏较多，请先完成同步"}
        actions.removeAll {it.owner==owner && canonical(owner,it.room.id)==id}
        // Repeated explicit intent is newer too: an unresolved alias may hold an intervening opposite.
        val action=DesktopFavoriteChange(owner,value,following,++revision);actions+=action;save();return action
    }
    @Synchronized fun isCurrent(action:DesktopFavoriteChange)=pending(action.owner).any {it.revision==action.revision}
    @Synchronized fun acknowledge(action:DesktopFavoriteChange):Boolean {
        if(!isCurrent(action))return false
        val removed=actions.removeAll {it.owner==action.owner && it.revision==action.revision}
        if(removed)save();return removed
    }
    @Synchronized fun cancelAddition(owner:String,id:String) {
        if(actions.removeAll {it.owner==owner && canonical(owner,it.room.id)==canonical(owner,id) && it.following})save()
    }
    @Synchronized fun hidden(owner:String)=scope(owner).hidden.toSet()
    @Synchronized fun hide(owner:String,id:String) {scope(owner).hidden+=valid(id);save()}
    @Synchronized fun show(owner:String,id:String) {scope(owner).hidden.removeAll {canonical(owner,it)==canonical(owner,id)};save()}
    @Synchronized fun clearHidden(owner:String) {scope(owner).hidden.clear();save()}
    @Synchronized fun isPrivate(owner:String,id:String):Boolean {
        val target=canonical(owner,id)
        return (scope(owner).privatePins+scope("local").privatePins).any {canonical(owner,it)==target}
    }
    @Synchronized fun setPrivate(owner:String,id:String,value:Boolean) {
        val pins=scope(owner).privatePins
        pins.removeAll {canonical(owner,it)==canonical(owner,id)}
        if(value) {pins+=valid(id);scope("local").privatePins+=valid(id)}
        // An explicit ordinary favorite promotes a previously private device pin.
        if(!value)scope("local").privatePins.removeAll {canonical(owner,it)==canonical(owner,id)}
        save()
    }
    @Synchronized fun linked(owner:String)=scope(owner).linked.toSet()
    @Synchronized fun link(owner:String,id:String,value:Boolean) {
        val ids=scope(owner).linked;ids.removeAll {canonical(owner,it)==canonical(owner,id)}
        if(value)ids+=canonical(owner,id);save()
    }
    @Synchronized fun enqueueLocal(owner:String,rooms:List<RoomBookmark>) {
        val excluded=(hidden(owner)+linked(owner)).map {canonical(owner,it)}.toSet()
        rooms.filterNot {canonical(owner,it.id) in excluded || isPrivate(owner,it.id)}.forEach {room->
            if(pending(owner).none {!it.following && canonical(owner,it.room.id)==canonical(owner,room.id)})enqueue(owner,room,true)
        }
    }
    @Synchronized fun replace(owner:String,rooms:List<RoomBookmark>) {scope(owner).rooms=rooms.distinctBy {it.id}.take(2000);save()}
    @Synchronized fun cloud(owner:String)=scope(owner).rooms.toList()
    @Synchronized fun visible(owner:String,local:List<RoomBookmark>):List<RoomBookmark> {
        val hidden=hidden(owner).map {canonical(owner,it)}.toSet()
        val removed=pending(owner).filterNot {it.following}.map {canonical(owner,it.room.id)}.toSet()
        return (cloud(owner)+local).filterNot {canonical(owner,it.id) in hidden || (canonical(owner,it.id) in removed && !isPrivate(owner,it.id))}.distinctBy {canonical(owner,it.id)}
    }
    @Synchronized fun followed(owner:String,id:String):Boolean {
        val target=canonical(owner,id)
        return pending(owner).lastOrNull {canonical(owner,it.room.id)==target}?.following ?: cloud(owner).any {canonical(owner,it.id)==target}
    }
    private fun read() {
        if(!Files.exists(file))return
        // Invalid rows are discarded independently; an unreadable file is never silently overwritten.
        val root=JsonParser.parseString(Files.readString(file)).asJsonObject
        revision=root.get("revision")?.asLong?.coerceAtLeast(0) ?: 0
        root.getAsJsonObject("scopes")?.entrySet()?.forEach {(owner,element)->runCatching {
            val row=element.asJsonObject;val scope=scope(owner)
            fun values(key:String)=row.getAsJsonArray(key)?.mapNotNull {runCatching {valid(it.asString)}.getOrNull()}.orEmpty()
            scope.hidden+=values("hidden");scope.privatePins+=values("privatePins");scope.linked+=values("linked")
            row.getAsJsonObject("aliases")?.entrySet()?.forEach {(id,target)->runCatching {scope.aliases[valid(id)]=valid(target.asString)}}
            scope.rooms=row.getAsJsonArray("rooms")?.mapNotNull {runCatching {
                val value=it.asJsonObject
                fun text(key:String)=value.get(key)?.takeUnless {it.isJsonNull}?.asString.orEmpty()
                RoomBookmark(valid(text("id")),text("name").take(80),text("title"),text("cover"),text("kind"))
            }.getOrNull()}.orEmpty().distinctBy {it.id}.take(2000)
        }}
        root.getAsJsonArray("actions")?.forEach {element->runCatching {
            val row=element.asJsonObject;val room=row.getAsJsonObject("room");val owner=row.get("owner").asString
            require(owner!="local");scope(owner)
            val action=DesktopFavoriteChange(owner,RoomBookmark(valid(room.get("id").asString),room.get("name")?.asString.orEmpty().take(80)),row.get("following").asBoolean,row.get("revision").asLong)
            actions+=action;revision=maxOf(revision,action.revision)
        }}
    }
    private fun save() {
        if(readOnly)throw IOException(recoveryWarning)
        val text=GsonBuilder().setPrettyPrinting().create().toJson(mapOf("revision" to revision,"scopes" to scopes,"actions" to actions))
        atomicAccountWrite(file,text.toByteArray(Charsets.UTF_8))
    }
}

/** Two phases: network work produces a result; only a current UI generation may commit it. */
class DesktopFavoritesSynchronizer(private val client:AccountService,private val local:FavoritesStore,private val state:DesktopAccountState) {
    fun load(owner:String,cancelled:()->Boolean={false}):DesktopFavoriteResult {
        fun active() {if(cancelled() || Thread.currentThread().isInterrupted)throw InterruptedIOException("收藏同步已取消")}
        active();if(client.checkAccount()?.uid!=owner)throw IOException("账号已变化，请重新登录")
        val initial=client.fetchFollowing();val present=initial.map {it.roomId}.toSet()
        val attempts=mutableListOf<DesktopFavoriteAttempt>();var errors=0;var wrote=false
        for(action in state.pending(owner)) {
            active();if(!state.isCurrent(action))continue
            var canonical=state.canonical(owner,action.room.id);var targetConfirmed=true
            try {
                if(!action.following || (canonical in present)!=action.following) {canonical=client.setFollowing(canonical,action.following,owner);wrote=true}
            } catch(error:Exception) {if(error is InterruptedIOException)throw error;errors++;wrote=true;targetConfirmed=false}
            attempts+=DesktopFavoriteAttempt(action,canonical,targetConfirmed)
        }
        active();if(client.checkAccount()?.uid!=owner)throw IOException("账号已变化，请重新登录")
        val current=if(wrote)client.fetchFollowing()else initial
        active();return DesktopFavoriteResult(owner,current,attempts,errors)
    }
    fun commit(result:DesktopFavoriteResult) {
        val owner=result.owner;val remote=result.follows.associateBy {it.roomId}
        for(attempt in result.attempts) {
            val action=attempt.change;val id=attempt.canonicalRoomId
            state.rememberCanonical(owner,action.room.id,id)
            if(!attempt.targetConfirmed || remote.containsKey(id)!=action.following || !state.acknowledge(action))continue
            if(action.following) {
                val copies=local.rooms().filter {state.canonical(owner,it.id)==id}
                if(copies.isNotEmpty()) {
                    copies.filterNot {it.id==id}.forEach {local.remove(it.id)}
                    local.upsert(copies.first().copy(id=id,name=remote[id]?.nickname?.ifBlank {action.room.name} ?: action.room.name))
                    state.link(owner,id,true)
                }
            } else state.link(owner,id,false)
        }
        val pending=state.pending(owner).filter {it.following}.map {state.canonical(owner,it.room.id)}.toSet()
        state.linked(owner).filterNot {state.canonical(owner,it) in remote || state.canonical(owner,it) in pending || state.isPrivate(owner,it)}.forEach {id->
            local.rooms().filter {state.canonical(owner,it.id)==state.canonical(owner,id)}.forEach {local.remove(it.id)}
            state.link(owner,id,false)
        }
        state.replace(owner,result.follows.map {RoomBookmark(it.roomId,it.nickname.ifBlank {it.title}.ifBlank {it.roomId},it.title,it.cover,if(it.live)"LIVE"else"OFF")})
    }
}
