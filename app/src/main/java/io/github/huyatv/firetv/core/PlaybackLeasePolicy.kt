package io.github.huyatv.firetv.core

import java.net.URI
import java.net.URLDecoder

object PlaybackLeasePolicy {
    fun isNativeFlv(source:StreamVariant):Boolean {
        if(source.protocol!="flv") return false
        return runCatching {
            val query=URI(source.url).rawQuery.orEmpty().split('&').associate {
                val pair=it.split('=',limit=2)
                URLDecoder.decode(pair[0],"UTF-8") to URLDecoder.decode(pair.getOrElse(1){""},"UTF-8")
            }
            query["ctype"]=="huya_pc_exe" && query["t"]=="100"
        }.getOrDefault(false)
    }
    fun canRetainConnection(old:StreamVariant,fresh:StreamVariant):Boolean {
        if(!isNativeFlv(old) || !isNativeFlv(fresh) || old.id!=fresh.id || QualityOptions.key(old)!=QualityOptions.key(fresh) || old.bitrate!=fresh.bitrate || old.cdn!=fresh.cdn || old.protocol!=fresh.protocol) return false
        return runCatching {
            val before=URI(old.url); val after=URI(fresh.url)
            before.isAbsolute && !before.rawAuthority.isNullOrBlank() && before.scheme==after.scheme && before.rawAuthority==after.rawAuthority && before.rawPath==after.rawPath
        }.getOrDefault(false)
    }
}
