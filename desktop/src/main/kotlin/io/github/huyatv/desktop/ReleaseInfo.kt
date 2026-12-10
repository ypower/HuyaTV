package io.github.huyatv.desktop

object ReleaseInfo {
    private val properties=java.util.Properties().apply {ReleaseInfo::class.java.getResourceAsStream("/version.properties")?.use {load(it)}}
    val versionName:String=properties.getProperty("versionName","development")
}
