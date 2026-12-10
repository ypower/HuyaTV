package io.github.huyatv.firetv
import io.github.huyatv.firetv.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk=[25,28])
class CloudFavoritesTest {
    @Test fun accountSwitchAndLogoutKeepExplicitLocalFavorites() {
        val context=RuntimeEnvironment.getApplication();val local=RoomStore(context);val cloud=CloudFavorites(context)
        local.add("29385237","本地收藏")
        cloud.replace("100",listOf(SavedRoom("123","账号甲"),SavedRoom("123","重复"),SavedRoom("https://evil.test/1","非法")))
        assertEquals(listOf("123"),cloud.rooms().map { it.id })
        cloud.replace("200",listOf(SavedRoom("456","账号乙")))
        assertEquals("200",cloud.owner());assertEquals(listOf("456"),cloud.rooms().map { it.id })
        cloud.clear();assertTrue(cloud.rooms().isEmpty());assertEquals("",cloud.owner())
        assertTrue(local.rooms().any { it.id=="29385237" })
    }
}
