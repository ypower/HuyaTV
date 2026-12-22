package io.github.huyatv.firetv.core
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.URLDecoder
import com.google.common.io.BaseEncoding

object HuyaParser {
    fun unwrap(value:JsonElement?):JsonElement? {
        var v=value
        repeat(32) { if(v?.isJsonObject==true && v!!.asJsonObject.has("value")) v=v!!.asJsonObject.get("value") else return v }
        return v
    }
    fun text(obj:JsonObject?,key:String):String=runCatching { unwrap(obj?.get(key))?.takeUnless { it.isJsonNull }?.asString.orEmpty() }.getOrDefault("")
    private fun obj(value:JsonElement?):JsonObject?=unwrap(value)?.takeIf { it.isJsonObject }?.asJsonObject
    private fun number(obj:JsonObject?,key:String):Long=text(obj,key).toDoubleOrNull()?.toLong() ?: 0
    fun https(value:String):String {
        val s=value.trim().replace("&amp;","&").let { if(it.startsWith("//")) "https:$it" else if(it.startsWith("http://")) "https://"+it.removePrefix("http://") else it }
        val uri=runCatching { URI(s) }.getOrNull()
        require(uri?.scheme=="https" && !uri.host.isNullOrBlank()) { "播放地址格式无效" }
        return s
    }
    fun profileData(json:String):JsonObject {
        val root=runCatching { JsonParser.parseString(json).asJsonObject }.getOrElse { throw IllegalArgumentException("房间接口返回的数据无法解析",it) }
        val status=number(root,"status")
        check(status==0L || status==200L) { "虎牙接口暂时不可用（$status）" }
        return obj(root["data"]) ?: throw IllegalArgumentException("房间数据为空")
    }
    fun parseProfile(roomId:String,json:String):RoomInfo {
        val data=profileData(json); val live=obj(data["liveData"]); val profile=obj(data["profileInfo"])
        val state=text(data,"liveStatus").uppercase()
        if(RoomAvailability.requiresViewingPass(data)) throw RoomUnavailableException(RoomUnavailableReason.ACCESS_REQUIRED,"该场次需要观赛卡或付费观看权限，请使用虎牙官方客户端观看。")
        if(state=="OFF") throw RoomUnavailableException(RoomUnavailableReason.OFFLINE,"直播已结束或尚未开播，可返回查看历史回放")
        check(state in listOf("ON","LIVE","REPLAY")) { "暂时无法确认房间状态，请稍后重试" }
        val hls=text(live,"hlsUrl").ifBlank { text(live,"hls") }
        val loop=state=="REPLAY"
        val uri=if(loop && hls.isNotBlank()) https(hls) else ""
        val videoId=if(uri.isBlank()) "" else URI(uri).rawQuery.orEmpty().split('&').map { it.split('=',limit=2) }.firstOrNull { it.firstOrNull()=="vid" }?.getOrNull(1).orEmpty()
        return RoomInfo(roomId,text(live,"introduction").ifBlank { text(live,"roomName") }.ifBlank { "虎牙房间 $roomId" },text(profile,"nick").ifBlank { text(live,"nick") },text(live,"uid").ifBlank { text(profile,"uid") },if(loop) ContentKind.LOOP else ContentKind.LIVE,
            number(live,"videoSyncTime").coerceIn(0,31_536_000)*1000,
            if(uri.isBlank()) emptyList() else listOf(StreamVariant("loop",uri,"轮播",600_000,"默认","hls",360)),videoId,number(live,"bitRate").coerceIn(0,100_000).toInt())
    }
    /** Reads balanced literals as data; never evaluates page JavaScript. */
    private fun balanced(s:String,start:Int):Int {
        var depth=0; var quote='\u0000'; var escape=false
        for(i in start until s.length) {
            val c=s[i]
            if(quote!='\u0000') { if(escape) escape=false else if(c=='\\') escape=true else if(c==quote) quote='\u0000' }
            else if(c=='"' || c=='\'' || c=='`') quote=c
            else if(c=='{' || c=='[') depth++
            else if(c=='}' || c==']') { depth--; if(depth==0) return i+1 }
        }
        throw IllegalArgumentException("网页数据不完整，请重试")
    }
    private fun sanitize(s:String):String {
        val out=StringBuilder(); var i=0; var quote='\u0000'; var escape=false
        while(i<s.length) {
            val c=s[i]
            if(quote!='\u0000') { out.append(c); if(escape) escape=false else if(c=='\\') escape=true else if(c==quote) quote='\u0000'; i++; continue }
            if(c=='"' || c=='\'') { quote=c; out.append(c); i++; continue }
            if(s.startsWith("function",i)) { val b=s.indexOf('{',i); require(b>=0); i=balanced(s,b); out.append("null"); continue }
            if(s.startsWith("undefined",i)) { out.append("null"); i+=9; continue }
            out.append(c); i++
        }
        return out.toString()
    }
    internal fun literals(html:String,key:String):List<JsonElement> {
        val pattern=Regex("[\"']?\\b${Regex.escape(key)}[\"']?\\s*[:=]\\s*")
        return pattern.findAll(html).mapNotNull { m -> runCatching {
            val start=m.range.last+1
            when(html.getOrNull(start)) {
                '{','[' -> JsonParser.parseString(sanitize(html.substring(start,balanced(html,start))))
                '"','\'' -> { val q=html[start]; var end=start+1; var escape=false; while(end<html.length) { val c=html[end]; if(c==q && !escape) break; escape=if(c=='\\' && !escape) true else false; end++ }; JsonParser.parseString(html.substring(start,end+1)) }
                else -> null
            }
        }.getOrNull() }.toList()
    }
    private fun objects(root:JsonElement?,depth:Int=0):Sequence<JsonObject> = sequence {
        if(root==null || depth>40) return@sequence
        if(root.isJsonObject) { yield(root.asJsonObject); root.asJsonObject.entrySet().forEach { yieldAll(objects(it.value,depth+1)) } }
        else if(root.isJsonArray) root.asJsonArray.forEach { yieldAll(objects(it,depth+1)) }
    }
    private fun height(label:String,definition:String=""):Int = Regex("(\\d{3,4})\\s*[pP]").find(label)?.groupValues?.get(1)?.toIntOrNull()
        ?: Regex("(?i)(?<![0-9])([248])\\s*K").find(label)?.groupValues?.get(1)?.let {when(it){"2"->1440;"4"->2160;"8"->4320;else->0}}
        ?: when(definition.lowercase()) {"350"->360;"1300"->720;"2k"->1440;"4k"->2160;"8k"->4320;else->0}
    fun parseVideo(html:String):List<StreamVariant> {
        val results=mutableListOf<StreamVariant>()
        for(root in literals(html,"videoDefinitions")) for(v in objects(unwrap(root))) {
            val raw=text(v,"sM3u8").ifBlank { text(v,"sUrl") }
            if(raw.isBlank()) continue
            val url=runCatching { https(raw) }.getOrNull() ?: continue
            val definition=text(v,"sDefinition"); val label=text(v,"sDefName").ifBlank { definition.ifBlank { "原画" } }
            val h=number(v,"sHeight").toInt().takeIf { it>0 } ?: height(label,definition)
            val rawRate=number(v,"iBitrate")
            val rate=if(rawRate>0) (if(rawRate<100_000) rawRate*1000 else rawRate).coerceAtMost(100_000_000).toInt() else when { h<=0->6_000_000; h<=360->600_000; h<=540->1_000_000; h<=720->2_000_000; else->6_000_000 }
            results+=StreamVariant("vod-${definition}-${results.size}",url,label,rate,URI(url).host,if(url.substringBefore('?').endsWith(".m3u8")) "hls" else "mp4",h,rawRate>0,"vod|$definition|$label|${text(v,"iCodecType")}")
        }
        check(results.isNotEmpty()) { "没有可公开播放的视频清晰度，可能已删除或需要登录" }
        return results.distinctBy {it.url to it.qualityId}
    }
    fun parseVideos(html:String):List<VideoInfo> {
        val roots=listOf("userPageLiveRecordVideoRsp","userPageVideoLisRsp","userPageVideoRsp").flatMap { literals(html,it) }
        check(roots.isNotEmpty()) { "回放列表格式已变化，请重试或输入具体视频链接" }
        return roots.flatMap { root -> objects(root).mapNotNull { node ->
            val video=obj(node["videoData"]) ?: node
            val id=text(video,"vid")
            if(!id.matches(Regex("[0-9]+")) || id.all { it=='0' }) null
            else VideoInfo(id,text(video,"videoTitle").ifBlank { "回放 $id" },text(obj(video["covers"]),"cover640"),text(node,"date"))
        }.toList() }.distinctBy { it.id }
    }
    fun parseLiveStreams(html:String,uid:String,originalBitrateKbps:Int):List<StreamVariant> {
        val roots=literals(html,"stream").mapNotNull { root ->
            if(root.isJsonPrimitive) runCatching { JsonParser.parseString(String(BaseEncoding.base64().decode(root.asString),Charsets.UTF_8)) }.getOrNull() else root
        }
        val all=roots.flatMap { objects(it).toList() }
        val qualities=all.filter {it.has("iBitRate") && it.has("sDisplayName")}.distinctBy {q->listOf("iBitRate","sDisplayName","iCodecType","iHEVCBitRate","iCompatibleFlag","sAdditionalParam").map {text(q,it)}}
        val infos=all.filter { it.has("sStreamName") || it.has("sn") }
        val result=mutableListOf<StreamVariant>(); val now=System.currentTimeMillis()
        for(info in infos) {
            val name=text(info,"sStreamName").ifBlank { text(info,"sn") }; val cdn=text(info,"sCdnType").ifBlank { "默认" }
            for(protocol in listOf("hls","flv")) {
                val prefix=if(protocol=="hls") "sHls" else "sFlv"
                val base=text(info,prefix+"Url").ifBlank { text(info,prefix+"UrlSrc") }
                if(base.isBlank() || name.isBlank()) continue
                val anti=text(info,prefix+"AntiCode").ifBlank { text(info,prefix+"AntiCodeSrc") }
                val signed=runCatching { HuyaSigner.sign(anti,name,uid.toLongOrNull() ?: 10_000_000_001L,now) }.getOrNull() ?: continue
                val rates=if(qualities.isEmpty())listOf(Triple("原画",0,"live|default")) else qualities.map {q->
                    Triple(text(q,"sDisplayName"),number(q,"iBitRate").coerceIn(0,100_000).toInt(),"live|"+listOf("iBitRate","sDisplayName","iCodecType","iHEVCBitRate","iCompatibleFlag","sAdditionalParam").joinToString("|"){text(q,it)})
                }
                for((label,kbps,qualityId) in rates) {
                    val rate=(if(kbps>0) kbps else originalBitrateKbps.takeIf { it>0 } ?: 8000)*1000
                    val url=runCatching { https(base.trimEnd('/')+"/"+name+if(protocol=="hls") ".m3u8?" else ".flv?") }.getOrNull() ?: continue
                    result+=StreamVariant("$cdn-$protocol-$qualityId",url+signed+(if(kbps>0) "&ratio=$kbps" else ""),label,rate,cdn,protocol,height(label),true,qualityId,presenterUid=text(info,"lPresenterUid").toLongOrNull() ?: 0)
                }
            }
        }
        return result.distinctBy {it.url to it.qualityId}
    }
}
