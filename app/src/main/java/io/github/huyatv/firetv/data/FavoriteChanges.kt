package io.github.huyatv.firetv.data

import android.content.Context
import io.github.huyatv.firetv.core.Inputs
import org.json.JSONArray
import org.json.JSONObject

data class FavoriteChange(val owner:String,val room:SavedRoom,val following:Boolean,val revision:Long)

/** Durable user intent, scoped to the signed-in account. Local hiding is independent of remote following. */
class FavoriteChanges(context:Context) {
    private val prefs=context.getSharedPreferences("huya_favorite_changes",Context.MODE_PRIVATE)
    private fun scope(owner:String)=owner.ifBlank {"local"}.also {require(it=="local" || it.matches(Regex("[0-9]{1,20}")))}
    private fun all():List<FavoriteChange> = runCatching {
        val array=JSONArray(prefs.getString("pending","[]"))
        (0 until array.length()).mapNotNull {i->runCatching {
            val row=array.getJSONObject(i)
            FavoriteChange(row.getString("owner"),SavedRoom(Inputs.room(row.getString("id")),row.optString("name")),row.getBoolean("following"),row.getLong("revision"))
        }.getOrNull()}
    }.getOrDefault(emptyList())
    private fun save(rows:List<FavoriteChange>) {
        val array=JSONArray()
        rows.forEach {array.put(JSONObject().put("owner",it.owner).put("id",it.room.id).put("name",it.room.name.take(80)).put("following",it.following).put("revision",it.revision))}
        prefs.edit().putString("pending",array.toString()).apply()
    }
    private fun latest(owner:String,rows:List<FavoriteChange>):List<FavoriteChange> {
        val current=rows.filter {it.owner==owner}.groupBy {canonical(owner,it.room.id)}
            .values.map {group->group.maxBy {it.revision}}.toSet()
        return rows.filter {it.owner!=owner || it in current}
    }
    @Synchronized fun pending(owner:String)=latest(owner,all()).filter {it.owner==owner}
    @Synchronized fun enqueue(owner:String,room:SavedRoom,following:Boolean):FavoriteChange {
        require(scope(owner)!="local") {"请先登录，再同步虎牙收藏"}
        val valid=room.copy(id=Inputs.room(room.id));val existing=latest(owner,all())
        val id=canonical(owner,valid.id)
        check(existing.size<2000 || existing.any {it.owner==owner && canonical(owner,it.room.id)==id}) {"待同步收藏较多，请先完成同步"}
        // Repeated explicit intent is newer too: an unresolved alias may hold an intervening opposite.
        val revision=prefs.getLong("revision",0)+1
        val action=FavoriteChange(owner,valid,following,revision)
        prefs.edit().putLong("revision",revision).apply()
        save(existing.filterNot {it.owner==owner && canonical(owner,it.room.id)==id}+action)
        return action
    }
    @Synchronized fun isCurrent(action:FavoriteChange)=pending(action.owner).any {it.room.id==action.room.id && it.revision==action.revision}
    @Synchronized fun acknowledge(action:FavoriteChange):Boolean {
        if(!isCurrent(action))return false
        save(latest(action.owner,all()).filterNot {it.owner==action.owner && it.revision==action.revision})
        return true
    }
    @Synchronized fun canonical(owner:String,id:String):String {
        val account=scope(owner);val source=Inputs.room(id);var current=source;val seen=mutableSetOf<String>()
        while(seen.add(current)) {current=prefs.getString("canonical_${account}_$current",null) ?: return current}
        return source
    }
    @Synchronized fun rememberCanonical(owner:String,id:String,target:String) {
        val source=Inputs.room(id);val destination=canonical(owner,Inputs.room(target))
        if(source!=destination)prefs.edit().putString("canonical_${scope(owner)}_$source",destination).apply()
        // Alias resolution can join previously separate queues; never replay an older opposite intent.
        val stored=all();val current=latest(owner,stored)
        if(current!=stored)save(current)
    }
    @Synchronized fun cancelAddition(owner:String,id:String) {save(all().filterNot {it.owner==owner && canonical(owner,it.room.id)==canonical(owner,id) && it.following})}
    private fun values(kind:String,owner:String)=prefs.getStringSet("${kind}_${scope(owner)}",emptySet()).orEmpty().toSet()
    private fun change(kind:String,owner:String,id:String,enabled:Boolean) {
        val set=values(kind,owner).toMutableSet();val valid=Inputs.room(id)
        if(enabled)set.add(valid)else set.remove(valid)
        prefs.edit().putStringSet("${kind}_${scope(owner)}",set).apply()
    }
    @Synchronized fun hidden(owner:String)=values("hidden",owner)
    @Synchronized fun hide(owner:String,id:String)=change("hidden",owner,id,true)
    @Synchronized fun show(owner:String,id:String)=change("hidden",owner,id,false)
    @Synchronized fun clearHidden(owner:String) {prefs.edit().remove("hidden_${scope(owner)}").apply()}
    @Synchronized fun isPrivate(owner:String,id:String)=values("private",owner).let {id in it || canonical(owner,id) in it}
    @Synchronized fun setPrivate(owner:String,id:String,value:Boolean) {change("private",owner,id,value);change("private",owner,canonical(owner,id),value)}
    @Synchronized fun linked(owner:String)=values("linked",owner)
    @Synchronized fun link(owner:String,id:String,value:Boolean)=change("linked",owner,id,value)
    @Synchronized fun enqueueLocal(owner:String,rooms:List<SavedRoom>) {
        val excluded=(hidden(owner)+linked(owner)).map {canonical(owner,it)}.toSet()
        rooms.filterNot {canonical(owner,it.id) in excluded || isPrivate(owner,it.id)}.forEach {room->
            if(pending(owner).none {canonical(owner,it.room.id)==canonical(owner,room.id) && !it.following})enqueue(owner,room,true)
        }
    }
    @Synchronized fun visible(owner:String,rooms:List<SavedRoom>):List<SavedRoom> {
        val hidden=hidden(owner).map {canonical(owner,it)}.toSet()
        val removed=pending(owner).filterNot {it.following}.map {canonical(owner,it.room.id)}.toSet()
        return rooms.filterNot {canonical(owner,it.id) in hidden || (canonical(owner,it.id) in removed && !isPrivate(owner,it.id))}.distinctBy {canonical(owner,it.id)}
    }
}
