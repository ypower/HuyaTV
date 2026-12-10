package io.github.huyatv.desktop

import io.github.huyatv.firetv.data.*
import java.awt.Window
import java.io.Closeable
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities

fun interface DesktopAccountClientFactory {fun create(cookies:String,persistCookies:(String)->Unit):AccountService}

/** Account/network lifetime is owned by the home window, never by a media player. */
class DesktopAccountController internal constructor(
    stateDir:Path,
    private val local:FavoritesStore,
    private val changed:()->Unit,
    private val vault:DesktopSessionVault,
    private val clients:DesktopAccountClientFactory,
    private val worker:ExecutorService,
    private val ui:DesktopAccountUi,
    private val scheduler:DesktopAccountScheduler
):Closeable {
    constructor(stateDir:Path,local:FavoritesStore,changed:()->Unit):this(
        stateDir,local,changed,DesktopAccountVault(stateDir.resolve("session.dpapi")),
        DesktopAccountClientFactory {cookies,persist->HuyaAccountClient(cookies,persist)},
        Executors.newFixedThreadPool(2) {task->Thread(task,"huya-account").apply {isDaemon=true}},
        DesktopAccountDialogs(),SwingAccountScheduler()
    )
    private class Session(initial:String) {
        @Volatile var cookies=initial
        lateinit var client:AccountService
    }
    private class SessionExpired:IOException("登录已过期或账号已变化，请重新扫码")
    private val state=DesktopAccountState(stateDir.resolve("following.json"))
    private val stored=runCatching {vault.readCookies()}
    private var account=if(stored.getOrDefault("").isNotBlank() && vault.uid().isNotBlank()) HuyaAccount(vault.uid(),vault.nickname())else null
    @Volatile var signedIn=account!=null;private set
    @Volatile var nickname=displayName(account?.nickname.orEmpty());private set
    @Volatile private var statusText=if(stored.isFailure)"登录数据无法解密，请重新扫码"else if(signedIn)"已登录，正在准备同步收藏"else"扫码登录，自动同步你的虎牙收藏"
    var status:String
        get()=listOf(state.recoveryWarning,statusText).filter {it.isNotBlank()}.joinToString(" · ")
        private set(value) {statusText=value}
    @Volatile var busy=false;private set
    @Volatile private var closed=false
    @Volatile private var generation=0L
    @Volatile private var qrGeneration=0L
    private var active:Session?=null
    private var candidate:Session?=null
    private var qr:DesktopQrView?=null
    private var qrTimer:AutoCloseable?=null
    private var retryTimer:AutoCloseable?=null
    private var retriesLeft=0
    private var lastSync=0L
    private var ownerWindow:Window?=null
    init {if(signedIn)active=createSession(stored.getOrDefault(""))}
    private fun owner()=account?.uid.orEmpty().ifBlank {"local"}
    private fun createSession(cookies:String):Session {
        val session=Session(cookies)
        session.client=clients.create(cookies) {value->
            // CookieJar callbacks run inside network requests. Persist only after that request's
            // result passes the controller's generation check on the EDT.
            session.cookies=value
        }
        return session
    }
    fun visibleRooms():List<RoomBookmark> = edt {state.visible(owner(),local.rooms())}
    fun followState(id:String):Boolean = edt {signedIn && state.followed(owner(),id)}
    fun add(room:RoomBookmark,onlyLocal:Boolean=false)=edt {
        if(closed)return@edt
        local.upsert(room);val scope=owner();state.show(scope,room.id);state.setPrivate(scope,room.id,onlyLocal)
        if(onlyLocal) {state.cancelAddition(scope,room.id);state.link(scope,room.id,false)}
        else if(signedIn)state.enqueue(scope,room,true)
        status=if(signedIn && !onlyLocal)"收藏已保存在本机，正在同步虎牙…"else"已保存在本机";changed()
        if(signedIn && !onlyLocal) {retriesLeft=3;sync(false)}
    }
    fun deleteLocal(room:RoomBookmark)=edt {
        if(closed)return@edt
        val scope=owner();removeLocalAliases(scope,room.id)
        state.hide(scope,room.id);state.cancelAddition(scope,room.id);state.link(scope,room.id,false)
        status="已从本机删除，虎牙账号关注保持不变";changed()
    }
    fun unfollow(room:RoomBookmark)=edt {
        if(closed)return@edt
        if(!signedIn) {showQr(ownerWindow);return@edt}
        val scope=owner();removeLocalAliases(scope,room.id);state.setPrivate(scope,room.id,false);state.link(scope,room.id,false)
        state.enqueue(scope,room,false);status="正在取消虎牙关注…";changed();retriesLeft=3;sync(false)
    }
    private fun removeLocalAliases(scope:String,id:String) {
        local.rooms().filter {state.canonical(scope,it.id)==state.canonical(scope,id)}.forEach {local.remove(it.id)}
    }
    fun synchronize(mergeLocal:Boolean=true)=edt {
        if(closed)return@edt
        if(!signedIn) {showQr(ownerWindow);return@edt}
        retriesLeft=3
        if(mergeLocal)state.enqueueLocal(owner(),local.rooms())
        sync(false)
    }
    fun start()=edt {if(!closed && signedIn) {retriesLeft=3;sync(false)}}
    fun resume()=edt {
        if(!closed && signedIn && (System.currentTimeMillis()-lastSync>60_000 || state.pending(owner()).isNotEmpty())) {retriesLeft=3;sync(false)}
    }
    fun showAccount(owner:Window?)=edt {
        if(closed)return@edt
        ownerWindow=owner
        if(!signedIn) {showQr(owner);return@edt}
        ui.showAccount(owner,nickname) {action->edt {
            if(closed)return@edt
            when(action) {
                DesktopAccountAction.SYNCHRONIZE->synchronize()
                DesktopAccountAction.RESTORE_HIDDEN->restoreHidden()
                DesktopAccountAction.LOGIN_AGAIN->showQr(owner)
                DesktopAccountAction.LOGOUT->logout()
            }
        }}
    }
    fun restoreHidden()=edt {if(!closed) {state.clearHidden(owner());status="已恢复本机隐藏的关注";changed()}}

    private fun sync(mergeLocal:Boolean) {
        if(closed || !signedIn || busy)return
        if(mergeLocal)state.enqueueLocal(owner(),local.rooms())
        retryTimer?.close();retryTimer=null
        val session=active ?: return;val expected=owner();val token=++generation
        busy=true;status="正在同步虎牙收藏…";changed()
        worker.submit {
            val result=runCatching {
                val user=session.client.checkAccount() ?: throw SessionExpired()
                if(user.uid!=expected)throw SessionExpired()
                user to DesktopFavoritesSynchronizer(session.client,local,state).load(expected) {closed || generation!=token || active!==session}
            }
            SwingUtilities.invokeLater {
                if(closed || generation!=token || active!==session)return@invokeLater
                busy=false
                result.fold(onSuccess={ (user,snapshot)->
                    runCatching {
                        account=user;signedIn=true;nickname=displayName(user.nickname)
                        vault.rememberSession(user.uid,user.nickname,session.cookies)
                        DesktopFavoritesSynchronizer(session.client,local,state).commit(snapshot)
                        lastSync=System.currentTimeMillis()
                        val pending=state.pending(user.uid).size
                        status=if(pending==0)"已双向同步 ${snapshot.follows.size} 个虎牙关注"else"$pending 项更改等待同步，本机操作已保留"
                    }.onFailure {status="同步结果保存失败，本机操作已保留，可重试"}
                },onFailure={error->
                    status=if(error is SessionExpired)error.message.orEmpty()else"同步未完成，可点击“同步收藏”重试"
                    if(error is SessionExpired)expireSession(session)
                })
                changed();retryPending()
            }
        }
    }
    private fun retryPending() {
        if(closed || !signedIn || state.pending(owner()).isEmpty() || retriesLeft<=0)return
        val delay=(4-retriesLeft)*5000;retriesLeft--
        retryTimer?.close();retryTimer=scheduler.after(delay) {retryTimer=null;if(!closed && signedIn)sync(false)}
    }
    private fun expireSession(session:Session) {
        generation++;signedIn=false;account=null;nickname=displayName("");active=null
        runCatching {vault.clear()};session.client.close()
    }
    private fun showQr(owner:Window?) {
        if(closed)return
        // Login has a distinct client and token. Discarding its dialog cannot cancel a successful login's pull.
        cancelQr();generation++;busy=false;retryTimer?.close();retryTimer=null;active?.client?.cancelRequests()
        status=if(signedIn)"正在扫码登录，关闭后仍可使用当前账号"else"请扫码登录虎牙";changed()
        val token=++qrGeneration;val session=createSession("");candidate=session
        val view=ui.showQr(owner,dismissed={edt {if(qrGeneration==token && candidate===session)cancelQr()}},refresh={edt {showQr(owner)}})
        qr=view
        worker.submit {
            val result=runCatching {session.client.createQrLogin()}
            SwingUtilities.invokeLater {
                if(!qrCurrent(token,session,view))return@invokeLater
                result.fold(onSuccess={challenge->
                    runCatching {view.image(challenge.imageBytes)}.fold(onSuccess={
                        view.status("请用虎牙 APP 扫一扫，并在手机上确认登录。");poll(challenge.id,token,session,view,0)
                    },onFailure={view.status(it.message ?: "二维码获取失败，请刷新重试")})
                },onFailure={view.status(it.message ?: "二维码获取失败，请刷新重试")})
            }
        }
    }
    private fun qrCurrent(token:Long,session:Session,view:DesktopQrView)=!closed && qrGeneration==token && candidate===session && qr===view
    private fun poll(id:String,token:Long,session:Session,view:DesktopQrView,count:Int) {
        if(count>=200) {view.status("二维码已超时，请刷新二维码。");return}
        qrTimer=scheduler.after(1500) {
            qrTimer=null
            if(!qrCurrent(token,session,view))return@after
            worker.submit {
                val result=runCatching {session.client.pollQrLogin(id)}
                SwingUtilities.invokeLater {
                    if(!qrCurrent(token,session,view))return@invokeLater
                    result.fold(onSuccess={response->
                        val user=response.account
                        if(user!=null)acceptLogin(user,session,view)
                        else {view.status(response.message);if(response.stage in 0..4)poll(id,token,session,view,count+1)}
                    },onFailure={view.status(it.message ?: "登录连接失败，请刷新二维码")})
                }
            }
        }
    }
    private fun acceptLogin(user:HuyaAccount,session:Session,view:DesktopQrView) {
        runCatching {
            vault.rememberSession(user.uid,user.nickname,session.cookies)
        }.onFailure {view.status("登录数据加密保存失败，请重试");return}
        generation++;busy=false
        val previous=active;active=session;candidate=null;account=user;signedIn=true;nickname=displayName(user.nickname)
        qr=null;qrGeneration++;qrTimer?.close();qrTimer=null
        // Advance the QR generation before dispose: deferred windowClosed events are now harmless.
        view.close();previous?.client?.close();lastSync=0
        status="登录成功，正在同步关注…";changed();retriesLeft=3;sync(false)
    }
    private fun cancelQr() {
        qrGeneration++;qrTimer?.close();qrTimer=null
        val view=qr;qr=null;val abandoned=candidate;candidate=null
        view?.close();abandoned?.client?.cancelRequests();abandoned?.client?.close()
        if(!closed && (view!=null || abandoned!=null)) {status=if(signedIn)"已取消扫码，当前账号仍可使用"else"已取消扫码";changed()}
    }
    private fun logout() {
        generation++;busy=false;cancelQr();retryTimer?.close();retryTimer=null
        val previous=active;active=null;signedIn=false;account=null;nickname=displayName("")
        runCatching {vault.clear()};status="已退出账号，本地收藏仍然保留";changed()
        previous?.let {it.client.cancelRequests();worker.submit {try {it.client.logout()}finally {it.client.close()}}}
    }
    override fun close()=edt {
        if(closed)return@edt
        closed=true;generation++;busy=false;cancelQr();retryTimer?.close();retryTimer=null
        active?.client?.cancelRequests();active?.client?.close();active=null;worker.shutdownNow()
    }
    private fun <T> edt(action:()->T):T {
        if(SwingUtilities.isEventDispatchThread())return action()
        val result=AtomicReference<Result<T>>()
        SwingUtilities.invokeAndWait {result.set(runCatching(action))}
        return result.get().getOrThrow()
    }
    companion object {
        private fun displayName(value:String)=value.takeUnless {it.isBlank() || it.matches(Regex("(?i)hy_\\d+")) || it.all(Char::isDigit)} ?: "虎牙用户"
    }
}
