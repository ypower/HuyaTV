package io.github.huyatv.desktop

import io.github.huyatv.firetv.data.*
import java.awt.Window
import java.nio.file.Files
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import org.junit.Assert.*
import org.junit.Test

class DesktopAccountControllerTest {
    private class Rig(loggedIn:Boolean=true,corruptState:Boolean=false) {
        val dir=Files.createTempDirectory("huya-account-controller")
        val local=FavoritesStore(dir.resolve("rooms.json"),false)
        val api=FakeDesktopAccountService()
        val queue=AccountQueuedExecutor()
        val schedule=AccountManualScheduler()
        val ui=FakeAccountUi()
        val vault=MemoryDesktopVault().apply {if(loggedIn) {writeCookies("test-session");rememberAccount("100","真实昵称")}}
        var callbacks=0
        var saveCookies:(String)->Unit={}
        init {if(corruptState)Files.writeString(dir.resolve("following.json"),"{damaged-following")}
        val panel=DesktopAccountController(dir,local,{check(SwingUtilities.isEventDispatchThread());callbacks++},vault,DesktopAccountClientFactory {_,persist->saveCookies=persist;api},queue,ui,schedule)
        fun work() {queue.next();flushAccountEdt()}
        fun close() {panel.close();flushAccountEdt()}
    }
    @Test fun loginAutomaticallyPullsFollowingAfterDeferredQrDismissal() {
        val r=Rig(false);r.api.follows["29385237"]=fakeFollow("29385237")
        r.panel.showAccount(null);r.work();r.schedule.next();r.work()
        // Login closes its dialog, whose dismissal callback is deliberately asynchronous.
        flushAccountEdt();r.work()
        assertTrue(r.panel.signedIn);assertEquals("真实昵称",r.panel.nickname)
        assertEquals(listOf("29385237"),r.panel.visibleRooms().map {it.id})
        assertTrue(r.api.writes.isEmpty());assertTrue(r.callbacks>0);r.close()
    }
    @Test fun closingControllerRejectsLoadedSnapshotAndPendingCookieCallback() {
        val r=Rig();r.api.follows["13579"]=fakeFollow("13579");r.panel.start()
        SwingUtilities.invokeAndWait {r.queue.next();r.panel.close()}
        r.saveCookies("late-cancelled-cookie-response")
        flushAccountEdt()
        assertTrue(DesktopAccountState(r.dir.resolve("following.json")).cloud("100").isEmpty())
        assertEquals("test-session",r.vault.readCookies())
        assertFalse(r.panel.busy)
    }
    @Test fun cancelledQrResultNeverSignsInOrPersistsAccount() {
        val r=Rig(false);r.panel.showAccount(null);r.work();r.schedule.next()
        SwingUtilities.invokeAndWait {r.queue.next();r.ui.dismiss()};flushAccountEdt()
        assertFalse(r.panel.signedIn);assertEquals("",r.vault.uid());assertTrue(r.panel.visibleRooms().isEmpty());r.close()
    }
    @Test fun cancelledQrCookieResponseCannotReplaceAnExistingEncryptedSession() {
        val r=Rig();r.ui.action=DesktopAccountAction.LOGIN_AGAIN;r.panel.showAccount(null);r.work()
        r.saveCookies("cancelled-qr-cookie");SwingUtilities.invokeAndWait {r.ui.dismiss()};flushAccountEdt()
        assertEquals("test-session",r.vault.readCookies());assertEquals("100",r.vault.uid());assertTrue(r.panel.signedIn);r.close()
    }
    @Test fun cancelledQrDuringSyncRefreshesHomeSoTheSyncButtonCanBeUsedAgain() {
        val r=Rig();r.panel.start();val progress=r.panel.status;val callbacksBeforeLogin=r.callbacks
        assertTrue(r.panel.busy)
        r.ui.action=DesktopAccountAction.LOGIN_AGAIN;r.panel.showAccount(null)
        SwingUtilities.invokeAndWait {r.ui.dismiss()};flushAccountEdt()
        assertFalse(r.panel.busy)
        assertTrue("Canceling a sync via login must refresh the home controls",r.callbacks>callbacksBeforeLogin)
        assertNotEquals("Cancelled progress must not remain on screen",progress,r.panel.status);r.close()
    }
    @Test fun accountMismatchClearsSessionWithoutUploadingAnotherAccountsIntent() {
        val r=Rig();r.panel.add(RoomBookmark("13579","主播"));r.api.uid="200";r.work()
        assertFalse(r.panel.signedIn);assertTrue(r.api.writes.isEmpty());assertEquals("",r.vault.uid())
        assertEquals(1,DesktopAccountState(r.dir.resolve("following.json")).pending("100").size);r.close()
    }
    @Test fun addAutomaticallyPushesAndLocalDeleteSurvivesPullWithoutUnfollowing() {
        val r=Rig();r.panel.add(RoomBookmark("13579","主播"));r.work()
        assertTrue(r.panel.followState("13579"));r.panel.deleteLocal(RoomBookmark("13579"))
        r.panel.synchronize(false);r.work()
        assertTrue(r.panel.visibleRooms().isEmpty());assertTrue(r.api.follows.containsKey("13579"))
        r.panel.restoreHidden();assertEquals(listOf("13579"),r.panel.visibleRooms().map {it.id});r.close()
    }
    @Test fun failedUnfollowRetriesDurablyAndKeepsItsRoomHiddenUntilConfirmed() {
        val r=Rig();r.api.follows["13579"]=fakeFollow("13579");r.panel.start();r.work()
        r.api.failWrites=true;r.panel.unfollow(RoomBookmark("13579"));r.work()
        assertTrue(r.panel.visibleRooms().isEmpty());assertFalse(r.panel.followState("13579"))
        assertEquals(1,DesktopAccountState(r.dir.resolve("following.json")).pending("100").size)
        r.api.failWrites=false;r.schedule.next();r.work()
        assertTrue(r.api.follows.isEmpty());assertTrue(DesktopAccountState(r.dir.resolve("following.json")).pending("100").isEmpty());r.close()
    }
    @Test fun privatePinDoesNotUploadDuringExplicitMergeAndRemainsVisible() {
        val r=Rig();r.panel.add(RoomBookmark("24680","仅本机"),true)
        r.panel.synchronize();r.work()
        assertTrue(r.api.writes.isEmpty());assertEquals(listOf("24680"),r.panel.visibleRooms().map {it.id});r.close()
    }
    @Test fun corruptedFollowingCacheKeepsHomeFavoritesAndLoginUsableWithPersistentWarning() {
        val r=Rig(false,true);r.panel.add(RoomBookmark("13579","本机收藏"),true)
        assertEquals(listOf("13579"),r.panel.visibleRooms().map {it.id})
        assertTrue("The recovery warning must survive ordinary status updates",r.panel.status.contains("损坏"))
        r.panel.showAccount(null);r.work();assertTrue(r.ui.qrShown)
        assertTrue(r.panel.status.contains("损坏"));r.close()
    }
}

private fun flushAccountEdt() {SwingUtilities.invokeAndWait {}}
private class AccountQueuedExecutor:AbstractExecutorService() {
    private val pending=ArrayDeque<Runnable>();private var stopped=false
    fun next() {check(pending.isNotEmpty()) {"Expected account work"};pending.removeFirst().run()}
    override fun execute(command:Runnable) {check(!stopped);pending.addLast(command)}
    override fun shutdown() {stopped=true}
    override fun shutdownNow():MutableList<Runnable> {stopped=true;return pending.toMutableList().also {pending.clear()}}
    override fun isShutdown()=stopped
    override fun isTerminated()=stopped && pending.isEmpty()
    override fun awaitTermination(timeout:Long,unit:TimeUnit)=isTerminated
}
private class AccountManualScheduler:DesktopAccountScheduler {
    private data class Job(val action:()->Unit,var cancelled:Boolean=false)
    private val jobs=ArrayDeque<Job>()
    override fun after(milliseconds:Int,action:()->Unit):AutoCloseable {
        val job=Job(action);jobs+=job;return AutoCloseable {job.cancelled=true}
    }
    fun next() {while(jobs.firstOrNull()?.cancelled==true)jobs.removeFirst();val job=jobs.removeFirst();SwingUtilities.invokeAndWait {job.action()}}
}
private class FakeAccountUi:DesktopAccountUi {
    var qrShown=false
    var action:DesktopAccountAction?=null
    private var onDismiss:()->Unit={}
    fun dismiss() {onDismiss()}
    override fun showQr(owner:Window?,dismissed:()->Unit,refresh:()->Unit):DesktopQrView {
        qrShown=true
        onDismiss=dismissed
        return object:DesktopQrView {
            override fun image(bytes:ByteArray){}
            override fun status(message:String){}
            override fun close() {SwingUtilities.invokeLater {dismissed()}}
        }
    }
    override fun showAccount(owner:Window?,nickname:String,action:(DesktopAccountAction)->Unit) {this.action?.let(action)}
}
internal class MemoryDesktopVault:DesktopSessionVault {
    private var cookies="";private var id="";private var name=""
    override fun readCookies()=cookies
    override fun writeCookies(value:String) {cookies=value}
    override fun uid()=id
    override fun nickname()=name
    override fun rememberAccount(uid:String,nickname:String) {id=uid;name=nickname}
    override fun clear() {cookies="";id="";name=""}
}
