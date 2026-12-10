package io.github.huyatv.firetv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import io.github.huyatv.firetv.core.*

class DanmakuOverlay(context:Context):View(context) {
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {textSize=20*resources.displayMetrics.scaledDensity;strokeWidth=3*resources.displayMetrics.density;typeface=android.graphics.Typeface.DEFAULT_BOLD}
    private val lineHeight=30*resources.displayMetrics.density
    private val speed=120*resources.displayMetrics.density
    private var layout=BulletLayout(DanmakuDensity.SPARSE,DanmakuArea.TOP)
    var running=false
        set(value) {if(field==value)return;field=value;if(!value)clear()}
    init {isFocusable=false;isClickable=false;importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
    fun configure(density:DanmakuDensity,area:DanmakuArea) {layout=BulletLayout(density,area);invalidate()}
    fun offer(message:DanmakuMessage) {
        if(!running || visibility!=VISIBLE)return
        val text=BulletLayout.clean(message.text)
        if(layout.offer(text,ink.measureText(text),SystemClock.elapsedRealtime(),width.toFloat(),height.toFloat(),lineHeight,speed))invalidate()
    }
    fun clear() {layout.clear();invalidate()}
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {super.onSizeChanged(w,h,oldw,oldh);clear()}
    override fun onDraw(canvas:Canvas) {
        super.onDraw(canvas)
        if(!running)return
        val frame=layout.frame(SystemClock.elapsedRealtime(),width.toFloat(),speed)
        frame.forEach {bullet->
            ink.style=Paint.Style.STROKE;ink.color=0xdd000000.toInt();canvas.drawText(bullet.text,bullet.x,bullet.y,ink)
            ink.style=Paint.Style.FILL;ink.color=0xffeeeeee.toInt();canvas.drawText(bullet.text,bullet.x,bullet.y,ink)
        }
        if(frame.isNotEmpty())postInvalidateDelayed(33)
    }
}
