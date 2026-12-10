package io.github.huyatv.firetv.core
import java.net.URI
import java.net.URLDecoder
object AuthUrlRewriter {
    private val auth=setOf("wsSecret","wsTime","seqid","u","uid","uuid","sdk_sid","ctype","t","ver","sv","codec","fm","fs")
    private fun parts(uri:URI)=linkedMapOf<String,String>().apply {
        uri.rawQuery.orEmpty().split('&').filter { it.isNotBlank() }.forEach { put(URLDecoder.decode(it.substringBefore('='),"UTF-8"),it) }
    }
    fun rewrite(request:String,original:String,renewed:String):String = runCatching {
        if(original==renewed) return@runCatching request
        val r=URI(request); val o=URI(original); val n=URI(renewed)
        if(r.scheme!=o.scheme || r.rawAuthority!=o.rawAuthority || o.scheme!=n.scheme || o.rawAuthority!=n.rawAuthority || o.rawPath!=n.rawPath) return@runCatching request
        val old=parts(r); val fresh=parts(n)
        val root=r.rawPath==o.rawPath
        if(!root) {
            val source=parts(o)
            val stem=o.rawPath.substringAfterLast('/').substringBeforeLast('.')
            val file=r.rawPath.substringAfterLast('/')
            val route=file.substringBefore('_')
            val routed=route.matches(Regex("[A-Za-z0-9.-]+\\.huya\\.com")) && file.substringAfter('_',"").startsWith(stem+"_")
            val sameStream=r.rawPath.substringBeforeLast('/')==o.rawPath.substringBeforeLast('/') && (file.startsWith(stem+"_") || routed)
            if(!sameStream || !old.containsKey("wsSecret") || !old.containsKey("wsTime") || old["wsSecret"]!=source["wsSecret"] || old["wsTime"]!=source["wsTime"]) return@runCatching request
        }
        val merged=if(root) fresh.apply { old.forEach { (key,value)->if(key !in auth && key !in this) put(key,value) } } else old.apply { auth.forEach { key -> fresh[key]?.let { put(key,it) } ?: remove(key) } }
        val prefix=request.substringBefore('#').substringBefore('?')
        prefix+(if(merged.isEmpty()) "" else "?"+merged.values.joinToString("&"))+(r.rawFragment?.let { "#$it" } ?: "")
    }.getOrDefault(request)
}
