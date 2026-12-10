package io.github.huyatv.firetv.data

import io.github.huyatv.firetv.core.*
import okhttp3.*
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

interface DanmakuFeed:Closeable

class HuyaDanmakuClient(private val roomId:String,private val received:(DanmakuMessage)->Unit,private val status:(String)->Unit):DanmakuFeed {
    private val session=HuyaSession()
    private val worker=Executors.newSingleThreadScheduledExecutor()
    private val client=HuyaHttp.apiClient.newBuilder().callTimeout(0,TimeUnit.MILLISECONDS).readTimeout(0,TimeUnit.MILLISECONDS).pingInterval(25,TimeUnit.SECONDS).build()
    private val reconnecting=AtomicBoolean(false)
    private val seen=LinkedHashSet<String>()
    @Volatile private var closed=false
    @Volatile private var socket:WebSocket?=null
    private var heartbeat:ScheduledFuture<*>?=null
    private var retries=0
    private var lastDelivery=Long.MIN_VALUE/2
    init {worker.execute {connect()}}
    private fun connect() {
        if(closed)return
        status("正在连接弹幕…")
        try {
            val room=HuyaDanmakuProtocol.room(roomId,session.get("https://www.huya.com/${Inputs.room(roomId)}"))
            if(closed)return
            socket=client.newWebSocket(Request.Builder().url("wss://cdnws.api.huya.com/?baseinfo=default")
                .header("User-Agent",HuyaHttp.USER_AGENT).header("Origin","https://www.huya.com").build(),object:WebSocketListener() {
                override fun onOpen(webSocket:WebSocket,response:Response) {
                    if(closed) {webSocket.cancel();return}
                    webSocket.send(HuyaDanmakuProtocol.register(room,UUID.randomUUID().toString().replace("-","")).toByteString())
                    webSocket.send(HuyaDanmakuProtocol.groups(room).toByteString())
                    runCatching {worker.execute {
                        if(!closed) {heartbeat?.cancel(false);heartbeat=worker.scheduleAtFixedRate({if(!closed)webSocket.send(HuyaDanmakuProtocol.heartbeat().toByteString())},20,20,TimeUnit.SECONDS)}
                    }}
                }
                override fun onMessage(webSocket:WebSocket,bytes:ByteString) {
                    if(closed || socket!==webSocket || bytes.size>1_048_576)return
                    val frame=bytes.toByteArray()
                    HuyaDanmakuProtocol.registrationCode(frame)?.let {code->
                        if(code==0)status("弹幕已连接")else {webSocket.cancel();retry("弹幕连接未获确认")}
                    }
                    HuyaDanmakuProtocol.messages(frame).forEach {message->
                        if(message.id.isNotBlank() && !seen.add(message.id))return@forEach
                        if(seen.size>256)seen.remove(seen.first())
                        val now=System.nanoTime()/1_000_000
                        if(now-lastDelivery>=120) {lastDelivery=now;received(message)}
                    }
                }
                override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?) {if(socket===webSocket)retry("弹幕连接暂时中断")}
                override fun onClosing(webSocket:WebSocket,code:Int,reason:String) {webSocket.close(code,null)}
                override fun onClosed(webSocket:WebSocket,code:Int,reason:String) {if(socket===webSocket)retry("弹幕连接已断开")}
            })
        } catch(_:Exception) {retry("暂时无法获取弹幕")}
    }
    private fun retry(reason:String) {
        if(closed || !reconnecting.compareAndSet(false,true))return
        runCatching {worker.execute {
            heartbeat?.cancel(false);socket?.cancel();socket=null
            if(closed)return@execute
            if(retries>=3) {status("$reason，可关闭后重新开启");return@execute}
            retries++;status("$reason，正在重连（$retries/3）")
            worker.schedule({reconnecting.set(false);connect()},(1L shl retries),TimeUnit.SECONDS)
        }}
    }
    override fun close() {closed=true;socket?.cancel();socket=null;session.close();worker.shutdownNow()}
}
