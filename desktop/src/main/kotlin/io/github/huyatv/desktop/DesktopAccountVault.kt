package io.github.huyatv.desktop

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.sun.jna.Platform
import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.platform.win32.WinCrypt
import java.nio.file.Files
import java.nio.file.Path

interface DesktopSessionVault {
    fun readCookies():String
    fun writeCookies(value:String)
    fun uid():String
    fun nickname():String
    fun rememberAccount(uid:String,nickname:String)
    fun rememberSession(uid:String,nickname:String,cookies:String) {writeCookies(cookies);rememberAccount(uid,nickname)}
    fun clear()
}

/** Windows current-user DPAPI. There is deliberately no plaintext or portable-key fallback. */
class DesktopAccountVault(private val file:Path):DesktopSessionVault {
    private var cookies=""
    private var owner=""
    private var name=""
    private var readFailure:Throwable?=null
    init {
        if(Files.exists(file))runCatching {
            check(Platform.isWindows()) {"此登录数据需要 Windows 账号解密"}
            val clear=Crypt32Util.cryptUnprotectData(Files.readAllBytes(file),WinCrypt.CRYPTPROTECT_UI_FORBIDDEN)
            try {
                val json=JsonParser.parseString(String(clear,Charsets.UTF_8)).asJsonObject
                cookies=json.get("cookies")?.asString.orEmpty()
                owner=json.get("uid")?.asString.orEmpty()
                name=json.get("nickname")?.asString.orEmpty()
                require(owner.isEmpty() || owner.matches(Regex("[0-9]{1,20}")))
            } finally {clear.fill(0)}
        }.onFailure {readFailure=it;cookies="";owner="";name=""}
    }
    @Synchronized override fun readCookies():String {
        readFailure?.let {throw IllegalStateException("登录数据无法解密，请重新扫码",it)}
        return cookies
    }
    @Synchronized override fun uid()=owner
    @Synchronized override fun nickname()=name
    @Synchronized override fun writeCookies(value:String) {persist(value,owner,name)}
    @Synchronized override fun rememberAccount(uid:String,nickname:String) {
        require(uid.matches(Regex("[0-9]{1,20}"))) {"账号标识无效"}
        persist(cookies,uid,nickname.take(80))
    }
    @Synchronized override fun rememberSession(uid:String,nickname:String,cookies:String) {
        require(uid.matches(Regex("[0-9]{1,20}"))) {"账号标识无效"}
        persist(cookies,uid,nickname.take(80))
    }
    private fun persist(nextCookies:String,nextOwner:String,nextName:String) {
        check(Platform.isWindows()) {"此设备无法使用 Windows 加密登录存储"}
        val clear=Gson().toJson(mapOf("cookies" to nextCookies,"uid" to nextOwner,"nickname" to nextName)).toByteArray(Charsets.UTF_8)
        val encrypted=try {Crypt32Util.cryptProtectData(clear,WinCrypt.CRYPTPROTECT_UI_FORBIDDEN)} finally {clear.fill(0)}
        atomicAccountWrite(file,encrypted)
        cookies=nextCookies;owner=nextOwner;name=nextName;readFailure=null
    }
    @Synchronized override fun clear() {Files.deleteIfExists(file);cookies="";owner="";name="";readFailure=null}
}
