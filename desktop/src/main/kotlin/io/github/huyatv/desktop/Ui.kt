package io.github.huyatv.desktop

import java.awt.*
import java.awt.event.*
import java.awt.image.BufferedImage
import javax.swing.*
import javax.swing.border.EmptyBorder

object Theme {
    val bg=Color(9,14,24); val surface=Color(19,28,43); val elevated=Color(29,40,58)
    val text=Color(239,244,252); val muted=Color(143,158,180); val accent=Color(255,158,55)
    val green=Color(82,216,166); val error=Color(255,134,124)
    fun font(size:Int, bold:Boolean=false)=Font("Microsoft YaHei UI",if(bold) Font.BOLD else Font.PLAIN,size)
    fun install() {
        UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName())
        val defaults=UIManager.getDefaults()
        defaults.keys().toList().filter { it.toString().endsWith(".font") }.forEach { defaults[it]=font(15) }
        listOf("Panel.background","Viewport.background","ScrollPane.background","OptionPane.background","PopupMenu.background","ComboBox.background","Slider.background").forEach { UIManager.put(it,surface) }
        listOf("Label.foreground","OptionPane.messageForeground","ComboBox.foreground","MenuItem.foreground","CheckBoxMenuItem.foreground").forEach { UIManager.put(it,text) }
        UIManager.put("MenuItem.background",elevated); UIManager.put("CheckBoxMenuItem.background",elevated)
        UIManager.put("MenuItem.selectionBackground",Color(75,61,45)); UIManager.put("CheckBoxMenuItem.selectionBackground",Color(75,61,45))
        UIManager.put("ScrollBar.thumb",elevated); UIManager.put("ScrollBar.track",bg)
        UIManager.put("ComboBox.selectionBackground",elevated); UIManager.put("ComboBox.selectionForeground",text)
        UIManager.put("TextField.caretForeground",accent)
    }
    fun label(text:String,size:Int=16,color:Color=this.text,bold:Boolean=false)=JLabel(text).apply { foreground=color; font=font(size,bold) }
    fun panel(layout:LayoutManager=BorderLayout(),color:Color=bg)=JPanel(layout).apply { background=color }
    fun row(gap:Int=12)=panel(FlowLayout(FlowLayout.LEFT,gap,0)).apply { alignmentX=Component.LEFT_ALIGNMENT }
    fun button(text:String,primary:Boolean=false,action:()->Unit)=PillButton(text,primary).apply { addActionListener { action() } }
    fun textField(hint:String)=JTextField(hint).apply {
        background=elevated; foreground=Theme.text; caretColor=accent; font=font(17)
        border=BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Color(53,68,91)),EmptyBorder(11,15,11,15))
        preferredSize=Dimension(430,48); toolTipText="房间号或虎牙官方链接"
    }
    fun space(height:Int)=Box.createRigidArea(Dimension(0,height))
}

class PillButton(text:String,private val primary:Boolean=false):JButton(text) {
    init { font=Theme.font(15,true); foreground=if(primary) Theme.bg else Theme.text; isContentAreaFilled=false; isBorderPainted=false; isFocusPainted=false; border=EmptyBorder(12,20,12,20); cursor=Cursor.getPredefinedCursor(Cursor.HAND_CURSOR); isOpaque=false }
    override fun paintComponent(graphics:Graphics) {
        val g=graphics.create() as Graphics2D; g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON)
        g.color=if(primary) { if(model.isRollover) Theme.accent.brighter() else Theme.accent } else if(model.isRollover || hasFocus()) Theme.elevated.brighter() else Theme.elevated
        g.fillRoundRect(0,0,width-1,height-1,14,14)
        if(hasFocus()) { g.color=Theme.accent; g.stroke=BasicStroke(2f); g.drawRoundRect(2,2,width-5,height-5,12,12) }
        g.dispose(); super.paintComponent(graphics)
    }
}

class MediaCard(var heading:String,var subtitle:String,var badge:String="",var cover:BufferedImage?=null):JButton() {
    init {
        isContentAreaFilled=false; isBorderPainted=false; isFocusPainted=false; isOpaque=false
        preferredSize=Dimension(320,257); minimumSize=Dimension(220,210); cursor=Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        addFocusListener(object:FocusAdapter() { override fun focusGained(e:FocusEvent) { repaint(); scrollRectToVisible(Rectangle(0,0,width,height)) }; override fun focusLost(e:FocusEvent) { repaint() } })
        addMouseListener(object:MouseAdapter() { override fun mouseEntered(e:MouseEvent) { repaint() }; override fun mouseExited(e:MouseEvent) { repaint() } })
        listOf("LEFT" to -1,"RIGHT" to 1,"UP" to -100,"DOWN" to 100).forEach { (key,step) ->
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key),key)
            actionMap.put(key,object:AbstractAction() { override fun actionPerformed(e:ActionEvent) {
                val grid=parent ?: return; val siblings=grid.components; val index=siblings.indexOf(this@MediaCard); val columns=(grid.layout as? GridLayout)?.columns ?: 1
                val offset=if(step==-100) -columns else if(step==100) columns else step
                siblings.getOrNull(index+offset)?.requestFocusInWindow()
            } })
        }
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ENTER"),"open")
        actionMap.put("open",object:AbstractAction() { override fun actionPerformed(e:ActionEvent) { doClick() } })
    }
    override fun paintComponent(graphics:Graphics) {
        val g=graphics.create() as Graphics2D
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON)
        val focused=hasFocus() || model.isRollover
        val x=4; val y=4; val w=width-8; val h=height-8; val imageHeight=(w*9/16).coerceAtMost(h-76)
        g.color=if(focused) Theme.elevated else Theme.surface; g.fillRoundRect(x,y,w,h,22,22)
        val clip=g.clip; g.clip=java.awt.geom.RoundRectangle2D.Float(x.toFloat(),y.toFloat(),w.toFloat(),imageHeight.toFloat(),22f,22f)
        if(cover!=null) {
            val img=cover!!; val scale=maxOf(w.toDouble()/img.width,imageHeight.toDouble()/img.height)
            val iw=(img.width*scale).toInt(); val ih=(img.height*scale).toInt()
            g.drawImage(img,x+(w-iw)/2,y+(imageHeight-ih)/2,iw,ih,null)
        } else {
            g.paint=GradientPaint(0f,0f,Color(35,58,80),w.toFloat(),imageHeight.toFloat(),Color(30,27,51)); g.fillRect(x,y,w,imageHeight)
            g.color=Color(124,146,173,60); g.font=Theme.font(38,true); g.drawString("虎牙",x+22,y+imageHeight-25)
        }
        g.clip=clip
        g.paint=GradientPaint(0f,(y+imageHeight-50).toFloat(),Color(0,0,0,0),0f,(y+imageHeight).toFloat(),Color(0,0,0,100)); g.fillRect(x,y+imageHeight-50,w,50)
        if(badge.isNotBlank()) {
            g.font=Theme.font(11,true); val bw=g.fontMetrics.stringWidth(badge)+18
            g.color=if(badge.contains("直播")) Color(18,78,63,230) else Color(8,17,31,220)
            g.fillRoundRect(x+12,y+12,bw,24,10,10); g.color=if(badge.contains("直播")) Theme.green else Theme.text; g.drawString(badge,x+21,y+28)
        }
        g.color=Theme.text; g.font=Theme.font(17,true); g.drawString(ellipsize(heading,g.fontMetrics,w-32),x+16,y+imageHeight+29)
        g.color=Theme.muted; g.font=Theme.font(13); g.drawString(ellipsize(subtitle,g.fontMetrics,w-32),x+16,y+imageHeight+54)
        if(focused) { g.color=Theme.accent; g.stroke=BasicStroke(2.5f); g.drawRoundRect(2,2,width-5,height-5,24,24) }
        g.dispose()
    }
    private fun ellipsize(value:String,fm:FontMetrics,max:Int):String {
        if(fm.stringWidth(value)<=max) return value
        var text=value; while(text.isNotEmpty() && fm.stringWidth("$text…")>max) text=text.dropLast(1)
        return "$text…"
    }
}

class ResponsiveGrid: JPanel(GridLayout(0,3,20,20)) {
    init { background=Theme.bg; alignmentX=Component.LEFT_ALIGNMENT; addComponentListener(object:ComponentAdapter() { override fun componentResized(e:ComponentEvent) { updateColumns() } }) }
    private fun updateColumns() {
        val columns=(width/305).coerceIn(1,5); val grid=layout as GridLayout
        if(grid.columns!=columns) { grid.columns=columns; revalidate() }
    }
    override fun getPreferredSize():Dimension {
        val columns=(layout as GridLayout).columns.coerceAtLeast(1)
        val rows=(componentCount+columns-1)/columns; val cardWidth=if(width>0) (width-(columns-1)*20)/columns else 320
        val cardHeight=cardWidth*9/16+84
        return Dimension(if(width>0) width else 1040,rows*cardHeight+(rows-1).coerceAtLeast(0)*20)
    }
    override fun getMaximumSize()=Dimension(Int.MAX_VALUE,preferredSize.height)
}

/** Plain text status viewport; bounded height leaves controls reachable. */
class DesktopMessage(initial:String,size:Int=14,color:Color=Theme.muted):JScrollPane() {
    var compact=false
        set(value) {
            field=value;textArea.lineWrap=!value
            verticalScrollBarPolicy=if(value)VERTICAL_SCROLLBAR_NEVER else VERTICAL_SCROLLBAR_AS_NEEDED
            preferredSize=Dimension(300,if(value)28 else 80)
            minimumSize=Dimension(0,if(value)28 else 40)
            maximumSize=Dimension(Int.MAX_VALUE,if(value)28 else 160)
            toolTipText=if(value)text else null;textArea.toolTipText=toolTipText
            revalidate()
        }
    val textArea=object:JTextArea(initial) {
        override fun createToolTip()=super.createToolTip().apply {putClientProperty("html.disable",true)}
    }.apply {font=Theme.font(size);foreground=color;isEditable=false}
    var text:String
        get()=textArea.text
        set(value) {textArea.text=value;textArea.caretPosition=0;if(compact) {toolTipText=value;textArea.toolTipText=value};revalidate()}
        init {
        textArea.lineWrap=true;textArea.wrapStyleWord=true;textArea.isOpaque=false
        textArea.border=EmptyBorder(4,4,4,4)
        viewport.view=textArea;viewport.isOpaque=false;isOpaque=false;border=null
        horizontalScrollBarPolicy=HORIZONTAL_SCROLLBAR_NEVER
        verticalScrollBarPolicy=VERTICAL_SCROLLBAR_AS_NEEDED
        preferredSize=Dimension(300,80);minimumSize=Dimension(0,40);maximumSize=Dimension(Int.MAX_VALUE,160)
        alignmentX=Component.LEFT_ALIGNMENT
    }
    override fun setForeground(value:Color?) {super.setForeground(value);if(viewport?.view is JTextArea)(viewport.view as JTextArea).foreground=value}
    override fun createToolTip()=super.createToolTip().apply {putClientProperty("html.disable",true)}
}

class DesktopSeekFeedback:JLabel() {
    var target=0L;private set
    private var expires=0L
    init {font=Theme.font(14);foreground=Theme.accent;isVisible=false}
    fun show(position:Long,duration:Long,delta:Long,now:Long) {target=position;text=io.github.huyatv.firetv.core.SeekGesture.feedback(position,duration,delta);expires=now+1200;isVisible=true}
    fun released(now:Long) {expires=now+1200}
    fun tick(now:Long,held:Boolean) {if(!held && now>=expires)isVisible=false}
}

internal fun playerArrowTarget(component:Component?):Boolean = component is Canvas || component is NativePlayer
