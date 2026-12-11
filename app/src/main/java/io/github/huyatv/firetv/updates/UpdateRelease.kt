package io.github.huyatv.firetv.updates

data class UpdateAsset(val version:String,val url:String,val sha256:String,val size:Long)
object UpdateRelease {
    fun newer(candidate:String,current:String):Boolean {
        fun parts(value:String):List<Int>?=if(value.matches(Regex("[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}"))) value.split('.').map {it.toInt()} else null
        val a=parts(candidate) ?: return false;val b=parts(current) ?: return false
        return a.zip(b).firstOrNull {it.first!=it.second}?.let {it.first>it.second} ?: false
    }
    fun parse(json:String,currentVersion:String):UpdateAsset?=runCatching {
        val release=com.google.gson.JsonParser.parseString(json).asJsonObject
        if(release["draft"]?.asBoolean!=false || release["prerelease"]?.asBoolean!=false) return@runCatching null
        val version=release["tag_name"].asString.removePrefix("v")
        if(!newer(version,currentVersion)) return@runCatching null
        val expected="HuyaTV-$version.apk"
        val assets=release.getAsJsonArray("assets").map {it.asJsonObject}.filter {it["name"]?.asString==expected}
        if(assets.size!=1) return@runCatching null
        val file=assets.single();val url=file["browser_download_url"].asString
        if(url!="https://github.com/ypower/HuyaTV/releases/download/v$version/$expected") return@runCatching null
        val digest=file["digest"].asString
        val size=file["size"].asLong
        if(!digest.matches(Regex("sha256:[0-9a-fA-F]{64}")) || size !in 1..100_000_000) return@runCatching null
        UpdateAsset(version,url,digest.substringAfter(':').lowercase(),size)
    }.getOrNull()
}
