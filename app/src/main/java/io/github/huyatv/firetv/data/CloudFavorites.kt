package io.github.huyatv.firetv.data

import android.content.Context
import io.github.huyatv.firetv.core.Inputs
import org.json.JSONArray
import org.json.JSONObject

/** A successful account snapshot never overwrites manually saved local rooms. */
class CloudFavorites(context:Context) {
    private val prefs=context.getSharedPreferences("huya_following",Context.MODE_PRIVATE)
    fun owner()=prefs.getString("owner","").orEmpty()
    @Synchronized fun rooms():List<SavedRoom> = runCatching {
        val rows=JSONArray(prefs.getString("rooms","[]"))
        (0 until rows.length()).mapNotNull { i ->
            val row=rows.optJSONObject(i) ?: return@mapNotNull null
            val id=runCatching { Inputs.room(row.optString("id")) }.getOrNull() ?: return@mapNotNull null
            SavedRoom(id,row.optString("name").ifBlank { id })
        }.distinctBy { it.id }
    }.getOrDefault(emptyList())
    @Synchronized fun replace(uid:String,rooms:List<SavedRoom>) {
        require(uid.matches(Regex("[0-9]{1,20}"))) { "账号标识无效" }
        val rows=JSONArray()
        rooms.mapNotNull { room -> runCatching { room.copy(id=Inputs.room(room.id)) }.getOrNull() }
            .distinctBy { it.id }.take(2000).forEach { rows.put(JSONObject().put("id",it.id).put("name",it.name.take(80))) }
        prefs.edit().putString("owner",uid).putString("rooms",rows.toString()).apply()
    }
    @Synchronized fun clear() { prefs.edit().clear().apply() }
}
