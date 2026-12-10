package io.github.huyatv.desktop

import java.awt.Component
import java.awt.MouseInfo
import java.awt.Point
import java.awt.event.MouseEvent
import java.awt.event.MouseMotionAdapter

class VideoPointerBinding(component:Component,onMove:()->Unit) {
    private var lastScreenPosition:Point?=runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull()
    init { component.addMouseMotionListener(object:MouseMotionAdapter() {
        private fun changed(e:MouseEvent) {
            val point=Point(e.xOnScreen,e.yOnScreen)
            if(point!=lastScreenPosition) { lastScreenPosition=point; onMove() }
        }
        override fun mouseMoved(e:MouseEvent) { changed(e) }
        override fun mouseDragged(e:MouseEvent) { changed(e) }
    }) }
}
