package io.github.huyatv.firetv.core
import org.junit.Assert.*
import org.junit.Test

class AccountNameTest {
    @Test fun officialProfileNicknameComesFromUserBaseInsteadOfPassport() {
        val payload=com.google.common.io.BaseEncoding.base64().decode("AAAAWBADfQAATggAAgYAHQAAAQwGBHRSc3AdAAA6CgoKAHsWDOecn+WunuaYteensCYiaHR0cHM6Ly9odXlhaW1nLm1zc3RhdGljLmNvbS9hLnBuZwsLCw==")
        val user=HuyaWupCodec.decodeProfile(payload)
        assertEquals("123",user.uid);assertEquals("真实昵称",user.nickname)
        assertEquals("https://huyaimg.msstatic.com/a.png",user.avatar)
    }
    @Test fun loginPassportNameIsNeverUsedAsDisplayNickname() {
        val account=HuyaAccountParser.account("""hyTvAccount({"isLogined":true,"uid":"123","userName":"hy_12345678"})""")!!
        assertEquals("虎牙用户",account.nickname)
    }
}
