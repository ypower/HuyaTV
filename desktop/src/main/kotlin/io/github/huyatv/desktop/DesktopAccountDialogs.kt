package io.github.huyatv.desktop

import java.awt.*
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.imageio.ImageIO
import javax.swing.*
import javax.swing.border.EmptyBorder

enum class DesktopAccountAction { SYNCHRONIZE, RESTORE_HIDDEN, LOGIN_AGAIN, LOGOUT }
interface DesktopQrView {
    fun image(bytes:ByteArray)
    fun status(message:String)
    fun close()
}
interface DesktopAccountUi {
    fun showQr(owner:Window?,dismissed:()->Unit,refresh:()->Unit):DesktopQrView
    fun showAccount(owner:Window?,nickname:String,action:(DesktopAccountAction)->Unit)
}
fun interface DesktopAccountScheduler {fun after(milliseconds:Int,action:()->Unit):AutoCloseable}
internal class SwingAccountScheduler:DesktopAccountScheduler {
    override fun after(milliseconds:Int,action:()->Unit):AutoCloseable {
        val timer=Timer(milliseconds) {action()};timer.isRepeats=false;timer.start()
        return AutoCloseable {timer.stop()}
    }
}

/** Modeless account UI: the player and its own lifecycle continue independently. */
class DesktopAccountDialogs:DesktopAccountUi {
    override fun showQr(owner:Window?,dismissed:()->Unit,refresh:()->Unit):DesktopQrView {
        val dialog=JDialog(owner,"扫码登录虎牙",Dialog.ModalityType.MODELESS)
        val image=JLabel("正在获取二维码…",SwingConstants.CENTER).apply {
            preferredSize=Dimension(280,280);foreground=Theme.muted;accessibleContext.accessibleName="虎牙扫码登录二维码"
        }
        val statusText=JTextArea("正在获取虎牙二维码…").apply {
            isEditable=false;isOpaque=false;foreground=Theme.text;font=Theme.font(15)
            lineWrap=true;wrapStyleWord=true;rows=3;columns=29;border=EmptyBorder(12,0,4,0)
        }
        val buttons=Theme.row().apply {
            add(Theme.button("刷新二维码",action=refresh))
            add(Theme.button("取消") {dialog.dispose()})
        }
        dialog.contentPane=Theme.panel(BorderLayout(0,8),Theme.surface).apply {
            border=EmptyBorder(24,28,20,28);add(image,BorderLayout.NORTH);add(statusText,BorderLayout.CENTER);add(buttons,BorderLayout.SOUTH)
        }
        dialog.defaultCloseOperation=WindowConstants.DISPOSE_ON_CLOSE
        dialog.addWindowListener(object:WindowAdapter() {override fun windowClosed(e:WindowEvent) {dismissed()}})
        dialog.pack();dialog.isResizable=false;dialog.setLocationRelativeTo(owner);dialog.isVisible=true
        return object:DesktopQrView {
            override fun image(bytes:ByteArray) {
                val bitmap=ImageIO.read(bytes.inputStream()) ?: error("虎牙返回的二维码图片无效，请刷新")
                image.text="";image.icon=ImageIcon(bitmap.getScaledInstance(260,260,Image.SCALE_SMOOTH))
            }
            override fun status(message:String) {statusText.text=message}
            override fun close() {dialog.dispose()}
        }
    }
    override fun showAccount(owner:Window?,nickname:String,action:(DesktopAccountAction)->Unit) {
        val dialog=JDialog(owner,nickname,Dialog.ModalityType.MODELESS)
        val content=Theme.panel().apply {layout=BoxLayout(this,BoxLayout.Y_AXIS);border=EmptyBorder(22,24,22,24)}
        listOf("双向同步收藏" to DesktopAccountAction.SYNCHRONIZE,"恢复本机隐藏的关注" to DesktopAccountAction.RESTORE_HIDDEN,"重新扫码登录" to DesktopAccountAction.LOGIN_AGAIN,"退出账号" to DesktopAccountAction.LOGOUT).forEach {(text,value)->
            content.add(Theme.button(text) {dialog.dispose();action(value)}.apply {alignmentX=Component.LEFT_ALIGNMENT})
            content.add(Theme.space(10))
        }
        content.add(Theme.button("关闭") {dialog.dispose()}.apply {alignmentX=Component.LEFT_ALIGNMENT})
        dialog.contentPane=content;dialog.defaultCloseOperation=WindowConstants.DISPOSE_ON_CLOSE
        dialog.pack();dialog.isResizable=false;dialog.setLocationRelativeTo(owner);dialog.isVisible=true
    }
}
