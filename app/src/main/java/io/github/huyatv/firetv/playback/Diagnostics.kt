package io.github.huyatv.firetv.playback

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Diagnostics(context:Context) {
    private val file=File(context.filesDir,"playback.log")
    @Synchronized fun record(message:String) {
        val safe=message.replace(Regex("(https?://[^\\s?]+)\\?[^\\s]+"),"$1?[query omitted]").replace('\n',' ').take(700)
        val line=SimpleDateFormat("MM-dd HH:mm:ss",Locale.ROOT).format(Date())+" "+safe
        Log.i("HuyaTV",safe)
        runCatching { if(file.exists() && file.length()>96*1024) file.writeText(""); file.appendText(line+"\n") }
    }
    fun recent():String=runCatching { file.readLines().takeLast(12).joinToString("\n") }.getOrDefault("")
}
