package io.github.huyatv.desktop

import java.awt.Canvas
import java.awt.event.MouseEvent
import javax.swing.SwingUtilities
import org.junit.Assert.*
import org.junit.Test

class VideoPointerBindingTest {
    @Test fun resizingVideoUnderStationaryPointerDoesNotWakeHiddenControls() {
        SwingUtilities.invokeAndWait {
            val canvas=Canvas(); var interactions=0
            VideoPointerBinding(canvas) { interactions++ }
            fun move(x:Int,y:Int,screenX:Int,screenY:Int)=canvas.dispatchEvent(MouseEvent(canvas,MouseEvent.MOUSE_MOVED,1000,0,x,y,screenX,screenY,0,false,MouseEvent.NOBUTTON))
            move(200,100,500,400)
            move(200,180,500,400) // Header disappears: relative canvas coordinates change.
            assertEquals(1,interactions)
            move(201,181,501,401)
            assertEquals(2,interactions)
        }
    }
}
