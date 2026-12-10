package io.github.huyatv.firetv
import io.github.huyatv.firetv.data.RoomStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk=[25,28])
class RoomStoreTest {
    @Test fun favoritesDeduplicatePersistAndCanRemainEmpty() {
        val ctx=RuntimeEnvironment.getApplication()
        val store=RoomStore(ctx)
        store.add("29385237","名称一"); store.add("29385237","名称二")
        assertEquals(1,RoomStore(ctx).rooms().count { it.id=="29385237" })
        assertEquals("名称二",RoomStore(ctx).rooms().first { it.id=="29385237" }.name)
        store.rooms().forEach { store.remove(it.id) }
        assertTrue(RoomStore(ctx).rooms().isEmpty())
    }
    @Test fun finishedVodDoesNotResumeInLastSeconds() {
        val store=RoomStore(RuntimeEnvironment.getApplication())
        store.savePosition("99",90_000,600_000); assertEquals(90_000L,store.position("99"))
        store.savePosition("99",590_000,600_000); assertEquals(0L,store.position("99"))
    }
    @Test fun browsingDoesNotCreateFavoritesOrEvictExplicitSavedRooms() {
        val store=RoomStore(RuntimeEnvironment.getApplication())
        store.rooms().forEach { store.remove(it.id) }
        repeat(30) { store.add((100+it).toString(),"收藏$it") }
        repeat(40) { store.updateSavedName((1000+it).toString(),"浏览$it") }
        assertEquals(30,store.rooms().size); assertTrue(store.rooms().any { it.id=="100" })
        store.updateSavedName("100","新名称"); assertEquals("新名称",store.rooms().first { it.id=="100" }.name)
    }
}
