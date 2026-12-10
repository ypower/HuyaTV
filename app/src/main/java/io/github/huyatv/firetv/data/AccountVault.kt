package io.github.huyatv.firetv.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Cookies stay on this device, encrypted with a non-exportable Android Keystore key. */
interface AccountStore {
    fun readCookies():String
    fun writeCookies(value:String)
    fun nickname():String
    fun uid():String
    fun rememberAccount(uid:String,nickname:String)
    fun clear()
}

class AccountVault(context:Context):AccountStore {
    private val prefs=context.getSharedPreferences("huya_account",Context.MODE_PRIVATE)
    private val alias="huya_tv_account_v1"
    private fun key():SecretKey {
        val store=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias,null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    @Synchronized override fun readCookies():String {
        val stored=prefs.getString("cookies",null) ?: return ""
        val pieces=stored.split(':',limit=2);check(pieces.size==2) { "登录数据已失效，请重新扫码" }
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,Base64.decode(pieces[0],Base64.NO_WRAP)))
        return String(cipher.doFinal(Base64.decode(pieces[1],Base64.NO_WRAP)),Charsets.UTF_8)
    }
    @Synchronized override fun writeCookies(value:String) {
        if(value.isBlank()) { prefs.edit().remove("cookies").apply();return }
        val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key())
        val encrypted=cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs.edit().putString("cookies",Base64.encodeToString(cipher.iv,Base64.NO_WRAP)+":"+Base64.encodeToString(encrypted,Base64.NO_WRAP)).apply()
    }
    override fun nickname()=prefs.getString("nickname","").orEmpty()
    override fun uid()=prefs.getString("uid","").orEmpty()
    override fun rememberAccount(uid:String,nickname:String) {prefs.edit().putString("uid",uid).putString("nickname",nickname.take(80)).apply()}
    override fun clear() { prefs.edit().clear().apply() }
}
