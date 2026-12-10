package io.github.huyatv.firetv

import android.app.Activity
import android.os.Looper
import io.github.huyatv.firetv.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.time.Duration
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
@LooperMode(LooperMode.Mode.PAUSED)
class AccountPanelTest {
    @Test fun loginPublishesFollowingAfterTheQrDismissCallbackRuns() {
        val controller=Robolectric.buildActivity(Activity::class.java).setup()
        val activity=controller.get()
        val cloud=CloudFavorites(activity).apply {clear()}
        val queue=QueuedExecutor()
        val panel=AccountPanel(activity,cloud,MemoryAccount(),FakeAccountService(),queue) {}
        panel.show()
        queue.next() // QR image response.
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1500))
        queue.next() // Confirmed scan response.
        shadowOf(Looper.getMainLooper()).idle() // Includes Android's deferred OnDismissListener.
        queue.next() // Login-triggered following sync.
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("A dismissed login QR must not invalidate the following snapshot",listOf("29385237"),cloud.rooms().map {it.id})
        assertEquals("123",cloud.owner())
        panel.close();controller.pause().stop().destroy()
    }

    @Test fun loggedInAdditionAutomaticallyPushesAndAccountRemovalPullsBackTheResult() {
        val controller=Robolectric.buildActivity(Activity::class.java).setup();val activity=controller.get()
        val cloud=CloudFavorites(activity).apply {clear()};val api=FakeAccountService();val queue=QueuedExecutor()
        val vault=MemoryAccount().apply {rememberAccount("123","真实昵称");writeCookies("fake-test-session")}
        val panel=AccountPanel(activity,cloud,vault,api,queue) {}
        panel.addFavorite("13579","主播")
        queue.next();shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("13579" to true),api.writes)
        assertTrue(cloud.rooms().any {it.id=="13579"})
        panel.removeFollowing(SavedRoom("13579","主播"))
        queue.next();shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("13579" to true,"13579" to false),api.writes)
        assertFalse(panel.visibleRooms().any {it.id=="13579"})
        panel.close();controller.pause().stop().destroy()
    }
    @Test fun backgroundingDiscardsAnAlreadyLoadedSnapshotBeforeItReachesTheUi() {
        val controller=Robolectric.buildActivity(Activity::class.java).setup();val activity=controller.get()
        val cloud=CloudFavorites(activity).apply {clear()};val queue=QueuedExecutor()
        val vault=MemoryAccount().apply {rememberAccount("123","真实昵称");writeCookies("fake-test-session")}
        val panel=AccountPanel(activity,cloud,vault,FakeAccountService(),queue) {}
        panel.synchronize(true);queue.next();panel.onBackground();shadowOf(Looper.getMainLooper()).idle()
        assertTrue(cloud.rooms().isEmpty())
        panel.close();controller.pause().stop().destroy()
    }
    private class FakeAccountService:AccountService {
        val following=mutableListOf(HuyaFollow("29385237","主播","标题","",true,"456"))
        val writes=mutableListOf<Pair<String,Boolean>>()
        override fun createQrLogin()=HuyaQrChallenge("test-qr",byteArrayOf())
        override fun pollQrLogin(qrId:String)=HuyaQrPoll(2,"登录成功",HuyaAccount("123","真实昵称"))
        override fun checkAccount()=HuyaAccount("123","真实昵称")
        override fun fetchFollowing()=following.toList()
        override fun setFollowing(roomId:String,following:Boolean,expectedAccountUid:String):String {
            check(expectedAccountUid=="123");writes+=roomId to following
            this.following.removeAll {it.roomId==roomId}
            if(following)this.following+=HuyaFollow(roomId,"主播","标题","",true,"999")
            return roomId
        }
        override fun logout() {}
        override fun cancelRequests() {}
        override fun close() {}
    }
    private class MemoryAccount:AccountStore {
        private var id="";private var nick="";private var cookies=""
        override fun readCookies()=cookies
        override fun writeCookies(value:String) {cookies=value}
        override fun nickname()=nick
        override fun uid()=id
        override fun rememberAccount(uid:String,nickname:String) {id=uid;nick=nickname}
        override fun clear() {id="";nick="";cookies=""}
    }
    private class QueuedExecutor:AbstractExecutorService() {
        private val pending=ArrayDeque<Runnable>()
        private var stopped=false
        fun next() {check(pending.isNotEmpty()) {"Expected queued account work"};pending.removeFirst().run()}
        override fun execute(command:Runnable) {pending.addLast(command)}
        override fun shutdown() {stopped=true}
        override fun shutdownNow():MutableList<Runnable> {stopped=true;return pending.toMutableList().also {pending.clear()}}
        override fun isShutdown()=stopped
        override fun isTerminated()=stopped && pending.isEmpty()
        override fun awaitTermination(timeout:Long,unit:TimeUnit)=isTerminated
    }
}
