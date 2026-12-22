package io.github.huyatv.desktop

import io.github.huyatv.firetv.core.*
import io.github.huyatv.firetv.data.*
import java.awt.*
import java.awt.event.*
import java.awt.image.BufferedImage
import java.nio.file.*
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import javax.swing.*
import javax.swing.border.EmptyBorder
import okhttp3.Request

fun main(args:Array<String>) {
    System.setProperty("java.net.useSystemProxies","true")
    System.setProperty("swing.aatext","true")
    if(args.firstOrNull()=="--native-probe") { nativeProbe(args.getOrElse(1) { "29385237" }); return }
    Theme.install()
    val rendering=args.firstOrNull()=="--render"
    val state=if(rendering) Paths.get("build/preview-state/rooms.json") else defaultStatePath()
    val app=DesktopApp(FavoritesStore(state),rendering,state.toAbsolutePath().parent)
    if(rendering) {
        app.preparePreview()
        SwingUtilities.invokeAndWait {
            app.home(); app.root.setSize(1360,900); layoutTree(app.root)
            val image=BufferedImage(1360,900,BufferedImage.TYPE_INT_RGB); val g=image.createGraphics(); g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON); app.root.printAll(g); g.dispose()
            val target=Paths.get(args.getOrElse(1) { "build/preview.png" }); target.toAbsolutePath().parent?.let { Files.createDirectories(it) }; ImageIO.write(image,"png",target.toFile())
            println("Rendered actual Swing home: ${target.toAbsolutePath()}")
        }
        app.close(); return
    }
    SwingUtilities.invokeLater { app.show() }
}

private fun layoutTree(component:Container) { component.doLayout(); component.components.filterIsInstance<Container>().forEach(::layoutTree) }
private fun defaultStatePath():Path = System.getProperty("huyatv.stateDir")?.let { Paths.get(it,"rooms.json") }
    ?: Paths.get(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"),"HuyaTV","rooms.json")

class DesktopApp @JvmOverloads constructor(private val store:FavoritesStore,private val rendering:Boolean=false,private val stateDir:Path=defaultStatePath().toAbsolutePath().parent) {
    val root=Theme.panel()
    private var frame:JFrame?=null
    private val executor=Executors.newFixedThreadPool(4) { r -> Thread(r,"huya-desktop-io").apply { isDaemon=true } }
    private val session=HuyaSession(); private val metadataSession=HuyaSession()
    private val repository=HuyaRepository(session::get)
    private var generation=0; private var player:NativePlayer?=null
    private var input=Theme.textField("29385237")
    private var status=DesktopMessage("收藏喜欢的主播，打开即看。",14,Theme.muted)
    private val images=java.util.concurrent.ConcurrentHashMap<String,BufferedImage>()
    private var lastRoom="29385237"
    private var showingCatalogue=false
    private var entryExpanded=false
    private var homePage=0
    private var closed=false
    private var openingMedia=false
    private val account by lazy {DesktopAccountController(stateDir,store) {
        if(!closed && !openingMedia && player==null && !showingCatalogue)showHome(false)
    }}
    private val followingTimer=Timer(60_000) {refreshForegroundAccount()}
    private fun refreshForegroundAccount() {
        if(!closed && !openingMedia && frame?.isActive==true && player==null && !showingCatalogue)account.resume()
    }

    fun show() {
        val workArea=GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        val initialWidth=minOf(1360,workArea.width);val initialHeight=minOf(900,workArea.height)
        frame=JFrame("虎牙 TV · Windows x64 · ${ReleaseInfo.versionName}").apply {
            defaultCloseOperation=WindowConstants.DO_NOTHING_ON_CLOSE;contentPane=root
            minimumSize=Dimension(minOf(900,workArea.width),minOf(650,workArea.height))
            setBounds(workArea.x+(workArea.width-initialWidth)/2,workArea.y+(workArea.height-initialHeight)/2,initialWidth,initialHeight)
            iconImage=DesktopApp::class.java.getResource("/icon.png")?.let { ImageIO.read(it) }
            addWindowListener(object:WindowAdapter() {
                override fun windowClosing(e:WindowEvent) {close();dispose();kotlin.system.exitProcess(0)}
                override fun windowActivated(e:WindowEvent) {SwingUtilities.invokeLater {refreshForegroundAccount()}}
            })
            isVisible=true
        }
        home()
        account.start()
        followingTimer.start()
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher { event ->
            val popupOpen=MenuSelectionManager.defaultManager().selectedPath.isNotEmpty()
            val otherWindow=KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow!==frame
            if(closed || popupOpen || otherWindow) {player?.cancelSeek();false}
            else if(player!=null && event.keyCode in listOf(KeyEvent.VK_LEFT,KeyEvent.VK_RIGHT) && event.id in listOf(KeyEvent.KEY_PRESSED,KeyEvent.KEY_RELEASED) && (if(event.id==KeyEvent.KEY_RELEASED)player?.hasSeekKey(event.keyCode)==true else playerArrowTarget(event.component))) {player?.seekKey(event.keyCode,event.id==KeyEvent.KEY_PRESSED);true}
            else if(event.id==KeyEvent.KEY_PRESSED && event.keyCode==KeyEvent.VK_ESCAPE) {
                player?.let { if(it.fullscreen) it.toggleFullscreen() else home(); true } ?: if(showingCatalogue) { home(); true } else false
            } else if(event.id==KeyEvent.KEY_PRESSED && player!=null && event.keyCode in listOf(KeyEvent.VK_F11,KeyEvent.VK_SPACE,KeyEvent.VK_M)) {
                player?.key(event.keyCode); true
            } else false
        }
    }
    private fun clear() {generation++;openingMedia=false;session.cancelRequests();player?.close();player=null;root.removeAll()}
    private fun header(section:String):JPanel {
        val header=Theme.panel(BorderLayout(24,0)).apply { border=EmptyBorder(22,36,22,36) }
        val brand=Theme.row(12)
        val icon=DesktopApp::class.java.getResource("/icon.png")?.let { ImageIcon(ImageIO.read(it).getScaledInstance(40,40,Image.SCALE_SMOOTH)) }
        brand.add(JLabel(icon)); brand.add(Theme.label("HUYA TV",25,Theme.text,true)); brand.add(Theme.label("  /  $section",15,Theme.muted))
        header.add(brand,BorderLayout.WEST)
        val actions=Theme.row(12)
        actions.add(Theme.label("${ReleaseInfo.versionName}  ·  ${LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))}",12,Theme.muted))
        val accountName=if(account.signedIn)account.nickname else "扫码登录"
        actions.add(Theme.button(accountName.take(12)+(if(accountName.length>12)"…"else"")) {account.showAccount(frame)}.apply {toolTipText=if(account.signedIn)account.nickname else "用虎牙 APP 扫描二维码登录"})
        header.add(actions,BorderLayout.EAST)
        return header
    }
    fun home()=showHome(true)
    private fun showHome(refreshAccount:Boolean) {
        val previous=input.text; clear(); showingCatalogue=false; root.add(header("我的收藏"),BorderLayout.NORTH)
        val body=Theme.panel().apply { layout=BoxLayout(this,BoxLayout.Y_AXIS); border=EmptyBorder(16,40,32,40) }
        body.add(Theme.label("你的直播客厅",28,Theme.text,true).apply { alignmentX=Component.LEFT_ALIGNMENT }); body.add(Theme.space(8))
        body.add(Theme.label("直播、轮播与历史回放，收藏你想看的每一刻。",14,Theme.muted).apply { alignmentX=Component.LEFT_ALIGNMENT }); body.add(Theme.space(18))
        input=Theme.textField(previous.ifBlank { lastRoom }); input.addActionListener { openRoom(input.text) }
        val entry=Theme.row(10).apply {name="roomEntry"}; entry.add(input); entry.add(Theme.button("进入房间",true) { openRoom(input.text) }); entry.add(Theme.button("查看回放") { validate { catalogue(Inputs.room(input.text),1) } }); entry.add(Theme.button(if(account.signedIn)"收藏并同步"else"收藏") { addFavorite() }); entry.maximumSize=Dimension(Int.MAX_VALUE,50)
        entry.isVisible=entryExpanded
        val title=Theme.panel(BorderLayout()).apply { alignmentX=Component.LEFT_ALIGNMENT; maximumSize=Dimension(Int.MAX_VALUE,42) }
        title.add(Theme.label("收藏的房间",21,Theme.text,true),BorderLayout.WEST)
        val actions=Theme.row(10)
        actions.add(Theme.button("添加房间") {entryExpanded=!entryExpanded;entry.isVisible=entryExpanded;if(entryExpanded)input.requestFocusInWindow();refresh()})
        actions.add(Theme.button("同步收藏") {account.synchronize()}.apply {isEnabled=!account.busy})
        actions.add(Theme.button("打开视频链接") {videoDialog()});title.add(actions,BorderLayout.EAST)
        body.add(title);body.add(Theme.space(10));body.add(entry)
        status=DesktopMessage(account.status,13,if(account.busy)Theme.accent else Theme.muted).apply {alignmentX=Component.LEFT_ALIGNMENT}
        body.add(Theme.space(10));body.add(status);body.add(Theme.space(14))
        val grid=ResponsiveGrid(); val token=generation
        val rooms=account.visibleRooms();val pages=((rooms.size+17)/18).coerceAtLeast(1);homePage=homePage.coerceIn(0,pages-1)
        rooms.drop(homePage*18).take(18).forEach { room ->
            val card=roomCard(room); grid.add(card)
            if(!rendering) executor.submit { runCatching { metadata(room.id) }.onSuccess { updated ->
                SwingUtilities.invokeLater {
                    if(generation==token) {
                        if(store.rooms().any { it.id==room.id }) runCatching { store.upsert(updated) }
                        card.heading=updated.name.ifBlank { "房间 ${updated.id}" }; card.subtitle=updated.title.ifBlank { "房间 ${updated.id}" }; card.badge=kindLabel(updated.kind); card.repaint()
                        loadCover(card,updated.cover,token)
                    }
                }
            }.onFailure { SwingUtilities.invokeLater { if(generation==token) { card.badge="资料暂不可用"; card.repaint() } } } }
        }
        if(grid.componentCount==0) body.add(Theme.label("还没有收藏，添加一个喜欢的房间，或扫码同步虎牙关注。",15,Theme.muted)) else body.add(grid)
        if(pages>1) {
            body.add(Theme.space(14));body.add(Theme.row().apply {
                add(Theme.button("上一页") {homePage--;showHome(false)}.apply {isEnabled=homePage>0})
                add(Theme.label("${homePage+1} / $pages",14,Theme.muted))
                add(Theme.button("下一页") {homePage++;showHome(false)}.apply {isEnabled=homePage+1<pages})
            })
        }
        body.add(Theme.space(22)); body.add(Theme.label("方向键选择 · Enter 播放 · 右键管理收藏 · F11 全屏 · 空格暂停 · Esc 返回",12,Theme.muted).apply { alignmentX=Component.LEFT_ALIGNMENT })
        root.add(scroll(body),BorderLayout.CENTER); refresh()
        if(!rendering && refreshAccount)account.resume()
    }
    private fun roomCard(room:RoomBookmark):MediaCard {
        val card=MediaCard(room.name.ifBlank { "房间 ${room.id}" },room.title.ifBlank { "房间 ${room.id} · 点击进入" },kindLabel(room.kind),images[room.cover])
        card.accessibleContext.accessibleName="${room.name.ifBlank { room.id }}，进入房间"
        card.addActionListener { input.text=room.id; openRoom(room.id) }
        card.componentPopupMenu=JPopupMenu().apply {
            add(JMenuItem("进入直播间").apply {addActionListener {openRoom(room.id)}})
            add(JMenuItem("查看历史回放").apply { addActionListener { catalogue(room.id,1) } })
            add(JMenuItem("从本机删除").apply {addActionListener {validate {account.deleteLocal(room)}}})
            if(account.signedIn) {
                if(account.followState(room.id))add(JMenuItem("取消虎牙关注并删除").apply {addActionListener {
                    if(JOptionPane.showConfirmDialog(frame,"将取消虎牙账号对该主播的关注，并从本机移除。网络失败时保留待同步操作。","取消关注 ${room.name.ifBlank {room.id}}？",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)validate {account.unfollow(room)}
                }})
                add(JMenuItem("收藏并同步虎牙").apply {addActionListener {validate {account.add(room)}}})
                add(JMenuItem("仅保存在本机").apply {addActionListener {validate {account.add(room,true)}}})
            }
        }
        card.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_CONTEXT_MENU,0),"manage")
        card.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_F10,InputEvent.SHIFT_DOWN_MASK),"manage")
        card.actionMap.put("manage",object:AbstractAction(){override fun actionPerformed(event:ActionEvent){card.componentPopupMenu.show(card,12,card.height/2)}})
        return card
    }
    private fun addFavorite()=validate {
        val id=Inputs.room(input.text);lastRoom=id;input.text=id;account.add(store.rooms().find {it.id==id} ?:RoomBookmark(id))
    }
    fun openRoom(raw:String)=validate {
        val id=Inputs.room(raw); lastRoom=id; async("正在解析房间 $id…",{ repository.loadPlaybackRoom(id) }) { play(it) }
    }
    private fun openVideo(id:String) { async("正在解析回放…",{ repository.loadVideo(id) }) { play(it) } }
    private fun play(room:RoomInfo) {
        clear(); val f=frame ?: return
        try {
            val native=NativePlayer(f,room,repository,executor,{ home() },{
                runCatching {account.add(RoomBookmark(room.id,room.nickname,room.title,kind=room.kind.name))}.onSuccess { player?.message(if(account.signedIn)"已收藏，正在同步虎牙关注"else"已保存在本机") }.onFailure {player?.message(it.message ?:"收藏失败")}
            },{ catalogue(room.id,1) },stateDir)
            player=native; root.add(native,BorderLayout.CENTER); refresh(); native.start()
        } catch(e:Throwable) { home(); status.text="播放器启动失败：${e.message}"; status.foreground=Theme.error }
    }
    private fun videoDialog() {
        val text=JOptionPane.showInputDialog(frame,"虎牙视频编号或官方视频链接","打开历史回放",JOptionPane.PLAIN_MESSAGE) ?: return
        validate { openVideo(Inputs.videoId(text)) }
    }
    fun catalogue(roomId:String,page:Int) {
        clear(); showingCatalogue=true; val token=generation; root.add(header("历史回放"),BorderLayout.NORTH)
        val body=Theme.panel().apply { layout=BoxLayout(this,BoxLayout.Y_AXIS); border=EmptyBorder(12,40,35,40) }
        val row=Theme.row(); row.add(Theme.button("← 我的收藏") { home() }); row.add(Theme.button("进入直播间",true) { openRoom(roomId) }); row.add(Theme.button("上一页") { catalogue(roomId,page-1) }.apply { isEnabled=page>1 }); val next=Theme.button("下一页") { catalogue(roomId,page+1) }.apply { isEnabled=false }; row.add(next); row.maximumSize=Dimension(Int.MAX_VALUE,50)
        body.add(row); body.add(Theme.space(28)); body.add(Theme.label("房间 $roomId 的历史回放",27,Theme.text,true)); body.add(Theme.space(12))
        status=DesktopMessage("正在加载第 $page 页…",14,Theme.muted); body.add(status); body.add(Theme.space(20)); val grid=ResponsiveGrid(); body.add(grid); root.add(scroll(body),BorderLayout.CENTER); refresh()
        executor.submit { runCatching { repository.loadVideos(roomId,page) }.fold(onSuccess={ videos -> SwingUtilities.invokeLater {
            if(generation==token) {
                status.text=if(videos.isEmpty()) "这一页没有回放。" else "第 $page 页 · ${videos.size} 条回放"; next.isEnabled=videos.isNotEmpty() && page<50
                videos.forEach { video ->
                    val card=MediaCard(video.title,video.date.ifBlank { "回放 ${video.id}" },"历史回放",images[video.cover]); card.addActionListener { openVideo(video.id) }; grid.add(card); loadCover(card,video.cover,token)
                }; refresh()
            }
        } },onFailure={ error -> SwingUtilities.invokeLater { if(generation==token) { status.text="${error.message} · 点击重试"; status.foreground=Theme.error; grid.add(Theme.button("重新加载") { catalogue(roomId,page) }); refresh() } } }) }
    }
    private fun <T> async(message:String,work:()->T,done:(T)->Unit) {
        val token=++generation;openingMedia=true;session.cancelRequests();status.text=message;status.foreground=Theme.accent
        executor.submit {runCatching(work).fold(onSuccess={value->SwingUtilities.invokeLater {if(!closed && generation==token){openingMedia=false;done(value)}}},onFailure={failure->SwingUtilities.invokeLater {if(!closed && generation==token){openingMedia=false;error(failure)}}})}
    }
    private fun metadata(id:String):RoomBookmark {
        val raw=metadataSession.get("https://mp.huya.com/cache.php?m=Live&do=profileRoom&roomid=$id")
        val room=RoomPresentation.parse(id,raw)
        return RoomBookmark(id,room.name,room.title,room.cover,when(room.state){"付费直播"->"PAID";"直播中"->"LIVE";"轮播中"->"LOOP";else->"OFF"})
    }
    private fun fetchImage(url:String):BufferedImage? {
        if(url.isBlank()) return null
        images[url]?.let { return it }
        return runCatching { HuyaHttp.apiClient.newCall(Request.Builder().url(url).header("User-Agent",HuyaHttp.USER_AGENT).header("Referer","https://www.huya.com/").build()).execute().use { response ->
            if(!response.isSuccessful) return@use null
            val bytes=response.body?.byteStream()?.use { it.readNBytes(4*1024*1024) } ?: return@use null
            ImageIO.read(bytes.inputStream())?.also { images[url]=it }
        } }.getOrNull()
    }
    private fun loadCover(card:MediaCard,url:String,token:Int) { if(url.isNotBlank()) executor.submit { val image=fetchImage(url); SwingUtilities.invokeLater { if(generation==token) { card.cover=image; card.repaint() } } } }
    fun preparePreview() {
        // Preview-only state illustrates the collection grid with real public rooms.
        listOf("29385237","485503","660000").forEach { id -> if(store.rooms().none { it.id==id }) store.upsert(RoomBookmark(id)) }
        store.rooms().forEach { old -> runCatching { metadata(old.id) }.onSuccess { store.upsert(it); fetchImage(it.cover) } }
    }
    private fun kindLabel(kind:String)=when(kind) { "PAID" -> "付费直播"; "LIVE" -> "● 直播中"; "LOOP" -> "轮播"; "VOD" -> "历史回放";"OFF"->"未开播"; else -> "房间" }
    private fun scroll(body:JPanel)=JScrollPane(body).apply { border=null; viewport.background=Theme.bg; horizontalScrollBarPolicy=ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER; verticalScrollBar.unitIncrement=24 }
    private fun refresh() { root.revalidate(); root.repaint() }
    private fun error(e:Throwable) { status.text=e.message ?: "加载失败，请重试"; status.foreground=Theme.error }
    private fun validate(action:()->Unit) { runCatching(action).onFailure(::error) }
    fun close() {closed=true;followingTimer.stop();generation++;player?.close();account.close();session.close();metadataSession.close();executor.shutdownNow()}
}
