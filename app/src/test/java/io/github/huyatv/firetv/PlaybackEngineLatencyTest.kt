package io.github.huyatv.firetv.playback

import androidx.media3.common.C
import io.github.huyatv.firetv.core.ContentKind
import io.github.huyatv.firetv.core.RoomInfo
import io.github.huyatv.firetv.core.StreamVariant
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class PlaybackEngineLatencyTest {
    @Test fun remoteSeekButtonsUseFiveSeconds() {
        val engine=PlaybackEngine(RuntimeEnvironment.getApplication(),{},{},{},{})
        try { assertEquals(5000L,engine.player.seekBackIncrement); assertEquals(5000L,engine.player.seekForwardIncrement) } finally { engine.release() }
    }
    @Test fun liveHasSixSecondTargetAndBoundedCatchup() {
        val engine=PlaybackEngine(RuntimeEnvironment.getApplication(),{},{},{},{})
        try {
            engine.open(room(ContentKind.LIVE),source,0,false)
            val live=engine.player.currentMediaItem!!.liveConfiguration!!
            assertEquals(6_000L,live.targetOffsetMs)
            assertEquals(1f,live.minPlaybackSpeed,0f)
            assertEquals(1.03f,live.maxPlaybackSpeed,0.0001f)
            assertTrue(engine.stats(source,true).contains("直播延迟"))
            assertFalse(engine.player.playWhenReady)
        } finally { engine.release() }
    }
    @Test fun switchingFromLiveToRecordedContentClearsCatchupAndPreservesPauseAndPosition() {
        val engine=PlaybackEngine(RuntimeEnvironment.getApplication(),{},{},{},{})
        try {
            engine.open(room(ContentKind.LIVE),source,0,true)
            for(kind in listOf(ContentKind.VOD,ContentKind.LOOP)) {
                engine.open(room(kind),source,42_000,false)
                assertEquals(C.TIME_UNSET,engine.player.currentMediaItem!!.liveConfiguration!!.targetOffsetMs)
                assertEquals(1f,engine.player.playbackParameters.speed,0f)
                assertEquals(42_000L,engine.player.currentPosition)
                assertFalse(engine.stats(source,true).contains("直播延迟"))
                assertFalse(engine.player.playWhenReady)
            }
        } finally { engine.release() }
    }
    private fun room(kind:ContentKind)=RoomInfo("29385237","test","test","1",kind,videoId="video")
    private val source=StreamVariant("low","https://example.invalid/live.m3u8","low",1000)
}
