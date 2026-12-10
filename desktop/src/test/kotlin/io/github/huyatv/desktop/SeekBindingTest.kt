package io.github.huyatv.desktop

import org.junit.Assert.*
import org.junit.Test
import javax.swing.JSlider
import javax.swing.SwingUtilities

class SeekBindingTest {
    @Test fun clockUpdatesDoNotCountAsInteractionOrPreventFullscreenAutoHide() {
        SwingUtilities.invokeAndWait {
            var clock=1000L; var lastInteraction=0L; var seeks=0
            val slider=JSlider(0,1000,0)
            val binding=SeekBinding(slider) { _, adjusting -> lastInteraction=clock; if(!adjusting) seeks++ }
            slider.value=100
            assertEquals(1000L,lastInteraction)
            for(value in 101..125) { clock+=350; binding.update(value) }
            assertEquals(1,seeks)
            assertEquals(1000L,lastInteraction)
            assertFalse(ControlVisibility.visible(true,true,false,clock,lastInteraction))
        }
    }
}
