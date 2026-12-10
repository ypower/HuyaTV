package io.github.huyatv.desktop

import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import io.github.huyatv.firetv.core.*
import java.awt.*
import java.awt.event.*
import java.awt.font.TextLayout
import java.io.Closeable
import javax.swing.*
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer

/** An owned native window stays above VLC's heavyweight video, including exclusive fullscreen. */
class DesktopDanmakuOverlay(private val owner:JFrame,private val player:EmbeddedMediaPlayer):DesktopBulletView,Closeable {
    val window=JWindow(owner)
    private var layout=BulletLayout(DanmakuDensity.SPARSE,DanmakuArea.TOP)
    private var running=false
    private var suspended=false
    private var closed=false
    private val speed=120f
    private val lineHeight=34f
    private val canvas=object:JPanel() {
        init {isOpaque=false;font=Theme.font(22,true);isFocusable=false}
        override fun paintComponent(graphics:Graphics) {
            val g=graphics.create() as Graphics2D
            g.composite=AlphaComposite.Src;g.color=Color(0,0,0,0);g.fillRect(0,0,width,height);g.composite=AlphaComposite.SrcOver
            if(!running || suspended) {g.dispose();return}
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.font=font
            this@DesktopDanmakuOverlay.layout.frame(elapsed(),width.toFloat(),speed).forEach {bullet->
                val text=TextLayout(bullet.text,font,g.fontRenderContext)
                val outline=text.getOutline(java.awt.geom.AffineTransform.getTranslateInstance(bullet.x.toDouble(),bullet.y.toDouble()))
                g.color=Color(0,0,0,220);g.stroke=BasicStroke(3f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND);g.draw(outline)
                g.color=Color(238,238,238);g.fill(outline)
            }
            g.dispose()
        }
    }
    private val timer=Timer(33) {sync();if(running && !suspended)canvas.repaint()}
    init {
        window.name="huya-danmaku-overlay"
        window.focusableWindowState=false;window.isAutoRequestFocus=false
        window.background=Color(0,0,0,0);window.contentPane=canvas
        window.addComponentListener(object:ComponentAdapter() {
            override fun componentResized(e:ComponentEvent) {clear()}
            override fun componentShown(e:ComponentEvent) {clickThrough()}
        })
        player.overlay().set(window)
    }
    override fun configure(density:DanmakuDensity,area:DanmakuArea) {layout=BulletLayout(density,area);canvas.repaint()}
    override fun setRunning(running:Boolean) {
        if(closed || this.running==running)return
        this.running=running
        if(running)timer.start() else {timer.stop();clear()}
        sync()
    }
    fun suspend(value:Boolean) {suspended=value;sync()}
    private fun sync() {
        if(closed)return
        val show=running && !suspended && owner.isShowing && owner.extendedState and Frame.ICONIFIED==0
        if(player.overlay().enabled()!=show)runCatching {player.overlay().enable(show)}
        if(show)clickThrough()
    }
    private fun clickThrough() {
        if(!Platform.isWindows() || !window.isDisplayable)return
        runCatching {
            val handle=HWND(Native.getWindowPointer(window))
            val old=User32.INSTANCE.GetWindowLong(handle,-20)
            val style=old or 0x20 or 0x08000000 // WS_EX_TRANSPARENT | WS_EX_NOACTIVATE
            if(old!=style)User32.INSTANCE.SetWindowLong(handle,-20,style)
        }
    }
    override fun offer(message:DanmakuMessage) {
        if(!running || suspended || closed)return
        val text=BulletLayout.clean(message.text)
        val width=canvas.getFontMetrics(canvas.font).stringWidth(text).toFloat()
        if(layout.offer(text,width,elapsed(),canvas.width.toFloat(),canvas.height.toFloat(),lineHeight,speed))canvas.repaint()
    }
    override fun clear() {layout.clear();canvas.repaint()}
    fun snapshot()="running=$running visible=${window.isVisible} bounds=${window.bounds} bullets=${layout.frame(elapsed(),canvas.width.toFloat(),speed).size}"
    override fun close() {
        if(closed)return
        closed=true;timer.stop();runCatching {player.overlay().enable(false);player.overlay().set(null)};window.dispose()
    }
    private fun elapsed()=System.nanoTime()/1_000_000
}
