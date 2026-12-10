package io.github.huyatv.firetv.core
import java.net.URI

object Inputs {
    private fun officialUri(raw:String):URI {
        val value=raw.trim().let { if(it.startsWith("huya.com/") || it.startsWith("www.huya.com/") || it.startsWith("m.huya.com/") || it.startsWith("v.huya.com/")) "https://$it" else it }
        val uri=runCatching { URI(value) }.getOrNull()
        require(uri!=null && uri.scheme in listOf("https","http") && uri.host?.lowercase() in listOf("huya.com","www.huya.com","m.huya.com","v.huya.com")) { "请使用虎牙官方链接" }
        return uri
    }
    fun room(raw:String):String {
        val value=raw.trim()
        val id=if(value.matches(Regex("[A-Za-z0-9_]{1,64}"))) value else officialUri(value).path.trim('/')
        require(id.matches(Regex("[A-Za-z0-9_]{1,64}"))) { "请输入房间号或虎牙房间链接" }
        return id
    }
    fun videoId(raw:String):String {
        val value=raw.trim()
        val id=if(value.matches(Regex("[0-9]{1,20}"))) value else {
            val path=officialUri(value).path
            Regex("^/(?:video/)?play/([0-9]{1,20})\\.html/?$").matchEntire(path)?.groupValues?.get(1) ?: ""
        }
        require(id.matches(Regex("[0-9]{1,20}")) && id.any { it!='0' }) { "请输入虎牙视频编号或回放链接" }
        return id
    }
}
