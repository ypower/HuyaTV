package io.github.huyatv.firetv.core

enum class DanmakuDensity(val title:String,val intervalMs:Long,val rows:Int) {SPARSE("精简",1000,4),RICH("丰富",200,12)}
enum class DanmakuArea(val title:String) {TOP("顶部"),BOTTOM("底部"),FULL("全屏")}
data class BulletFrame(val text:String,val width:Float,val line:Int,val x:Float,val y:Float)

/** Bounded, constant-speed lanes. Equal speed keeps a later bullet from catching an earlier one. */
class BulletLayout(val density:DanmakuDensity,val area:DanmakuArea) {
    private data class Bullet(val text:String,val width:Float,val line:Int,val y:Float,val at:Long)
    private val active=mutableListOf<Bullet>()
    private var lastOffer=Long.MIN_VALUE/2
    companion object {fun clean(text:String)=text.replace(Regex("[\\p{Cc}\\s]+")," ").trim().take(140)}
    fun clear() {active.clear();lastOffer=Long.MIN_VALUE/2}
    fun frame(now:Long,width:Float,speed:Float):List<BulletFrame> {
        fun x(b:Bullet)=width-(now-b.at).coerceAtLeast(0)*speed/1000f
        active.removeAll {x(it)+it.width<0}
        return active.map {BulletFrame(it.text,it.width,it.line,x(it),it.y)}
    }
    fun offer(text:String,textWidth:Float,now:Long,width:Float,height:Float,lineHeight:Float,speed:Float):Boolean {
        val clean=clean(text)
        if(clean.isBlank() || width<=0 || height<=0 || lineHeight<=0 || textWidth<=0 || now-lastOffer<density.intervalMs)return false
        val frame=frame(now,width,speed)
        if(active.size>=48)return false
        val availableHeight=if(area==DanmakuArea.FULL)height else height/2
        val rows=(availableHeight/lineHeight).toInt().coerceAtMost(density.rows)
        val line=(0 until rows).firstOrNull {row->frame.none {it.line==row && it.x+it.width+24>width}} ?: return false
        val baseline=if(area==DanmakuArea.BOTTOM)height-line*lineHeight-lineHeight/4 else (line+1)*lineHeight
        active+=Bullet(clean,textWidth,line,baseline,now);lastOffer=now
        return true
    }
}
