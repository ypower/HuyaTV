package io.github.huyatv.desktop

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class DesktopAccountVaultTest {
    @Test fun windowsDpapiPersistsSessionWithoutPlaintextCookiesAndClearRemovesIt() {
        val file=Files.createTempDirectory("huya-dpapi-test").resolve("session.dpapi")
        val vault=DesktopAccountVault(file)
        vault.writeCookies("fictional-cookie-not-a-real-account");vault.rememberAccount("100","测试昵称")
        assertFalse(String(Files.readAllBytes(file),Charsets.ISO_8859_1).contains("fictional-cookie"))
        val restored=DesktopAccountVault(file)
        assertEquals("fictional-cookie-not-a-real-account",restored.readCookies())
        assertEquals("100",restored.uid());assertEquals("测试昵称",restored.nickname())
        restored.clear();assertFalse(Files.exists(file));assertEquals("",restored.readCookies())
    }
}
