package io.github.huyatv.desktop

import io.github.huyatv.firetv.core.StreamVariant
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class DesktopStateTest {
    @Test fun favoritesSurviveRestartWithoutDuplicatesAndMetadataCanRefresh() {
        val file=Files.createTempDirectory("huya-favorites").resolve("rooms.json")
        val store=FavoritesStore(file, false)
        store.upsert(RoomBookmark("29385237", "旧名字"))
        store.upsert(RoomBookmark("660000", "第二位主播"))
        store.upsert(RoomBookmark("29385237", "新名字", "正在直播", "https://example.com/cover.jpg"))
        val reloaded=FavoritesStore(file, false)
        assertEquals(listOf("29385237", "660000"), reloaded.rooms().map { it.id })
        assertEquals("新名字", reloaded.rooms().first().name)
        reloaded.remove("29385237")
        assertEquals(listOf("660000"), FavoritesStore(file, false).rooms().map { it.id })
    }
    @Test fun corruptFavoritesRemainRecoverableWithDefaultRealRoom() {
        val file=Files.createTempDirectory("huya-corrupt").resolve("rooms.json")
        Files.writeString(file, "{broken json")
        assertEquals("29385237", FavoritesStore(file).rooms().single().id)
    }
    @Test fun lineSwitchDoesNotSilentlyChangeSelectedQuality() {
        val current=StreamVariant("a", "a", "蓝光", 6000000, "AL", "flv")
        val streams=listOf(current, StreamVariant("b", "b", "高清", 2000000,"TX"), StreamVariant("c", "c", "蓝光",6000000,"TX","flv"), StreamVariant("d", "d", "蓝光",6000000,"TX","hls"))
        assertEquals("d", DesktopPlaybackOptions.chooseLine(streams,current,"TX")?.id)
        assertNull(DesktopPlaybackOptions.chooseLine(streams,current,"HW"))
    }
    @Test fun controlsHideDuringActivePlaybackInEitherWindowModeAndReturnAfterMovement() {
        assertFalse(ControlVisibility.visible(true,true,false,6001,0))
        assertTrue(ControlVisibility.visible(true,false,false,6001,0))
        assertFalse(ControlVisibility.visible(false,true,false,6001,0))
        assertTrue(ControlVisibility.visible(true,true,true,6001,0))
        assertTrue(ControlVisibility.visible(true,true,false,6500,6400))
    }
    @Test fun lineSwitchPreservesBackendQualityIdentityEvenWhenBitrateMatches() {
        val current=StreamVariant("a","a","蓝光4M",4000000,"AL","hls",1080,true,"gear-a")
        val wrong=StreamVariant("wrong","b","超清4M",4000000,"TX","hls",720,true,"gear-b")
        val correct=current.copy(id="correct",cdn="TX",protocol="flv")
        assertEquals("correct",DesktopPlaybackOptions.chooseLine(listOf(current,wrong,correct),current,"TX")?.id)
        assertNull(DesktopPlaybackOptions.chooseLine(listOf(current,wrong),current,"TX"))
    }
}
