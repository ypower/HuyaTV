package io.github.huyatv.firetv.data
import android.content.Context
import io.github.huyatv.firetv.core.Inputs
import org.json.JSONArray
import org.json.JSONObject
data class SavedRoom(val id:String,val name:String)
class RoomStore(context:Context) {
    @Synchronized fun updateSavedName(id:String,name:String) {
        if(name.isBlank()) return
        val saved=rooms()
        if(saved.any { it.id==id }) putRooms(saved.map { if(it.id==id) it.copy(name=name) else it })
    }
    private val prefs=context.getSharedPreferences("huya_tv",Context.MODE_PRIVATE)
    init { if(!prefs.getBoolean("initialized",false)) { prefs.edit().putBoolean("initialized",true).putString("rooms","[{\"id\":\"29385237\",\"name\":\"示例房间\"}]").apply() } }
    @Synchronized fun rooms():List<SavedRoom> = runCatching {
        val array=JSONArray(prefs.getString("rooms","[]"))
        (0 until array.length()).mapNotNull { i -> val item=array.optJSONObject(i) ?: return@mapNotNull null; val id=item.optString("id"); if(runCatching { Inputs.room(id) }.isSuccess) SavedRoom(id,item.optString("name").ifBlank { id }) else null }
    }.getOrDefault(emptyList())
    private fun putRooms(rooms:List<SavedRoom>) {
        val array=JSONArray(); rooms.take(30).forEach { array.put(JSONObject().put("id",it.id).put("name",it.name.take(80))) }
        prefs.edit().putString("rooms",array.toString()).apply()
    }
    @Synchronized fun add(id:String,name:String="") {
        val valid=Inputs.room(id); val existing=rooms(); val title=name.ifBlank { existing.firstOrNull { it.id==valid }?.name ?: valid }
        putRooms(listOf(SavedRoom(valid,title))+existing.filterNot { it.id==valid })
    }
    @Synchronized fun remove(id:String) { putRooms(rooms().filterNot { it.id==id }) }
    fun position(videoId:String):Long=runCatching { prefs.getLong("position_$videoId",0).coerceAtLeast(0) }.getOrDefault(0)
    @Synchronized fun savePosition(videoId:String,positionMs:Long,durationMs:Long) {
        if(!videoId.matches(Regex("[0-9]{1,20}"))) return
        val edit=prefs.edit()
        if(positionMs<=0 || (durationMs>0 && durationMs-positionMs<30_000)) { edit.remove("position_$videoId").apply(); return }
        val order=runCatching { JSONArray(prefs.getString("resume_order","[]")) }.getOrDefault(JSONArray())
        val ids=(0 until order.length()).map { order.optString(it) }.filter { it!=videoId }+videoId
        ids.dropLast(50).forEach { edit.remove("position_$it") }
        edit.putString("resume_order",JSONArray(ids.takeLast(50)).toString()).putLong("position_$videoId",positionMs).apply()
    }
}
