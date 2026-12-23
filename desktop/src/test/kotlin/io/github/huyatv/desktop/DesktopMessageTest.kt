package io.github.huyatv.desktop

import org.junit.Assert.*
import org.junit.Test
import javax.swing.*
import java.awt.Dimension

class DesktopMessageTest {
    @Test fun routinePlayerStatusIsOneLineButFatalDetailsRemainScrollable() {
        SwingUtilities.invokeAndWait {
            val details="连接诊断详情\n".repeat(100)
            val message=DesktopMessage(details,13)
            message.compact=true
            assertFalse(message.textArea.lineWrap)
            assertTrue(message.preferredSize.height<=32)
            assertEquals(details,message.toolTipText)
            message.text="正在缓冲…"
            assertEquals("正在缓冲…",message.toolTipText)
            message.compact=false
            message.text=details
            assertTrue(message.textArea.lineWrap)
            assertEquals(details,message.text)
            assertEquals(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,message.verticalScrollBarPolicy)
            assertEquals(80,message.preferredSize.height)
        }
    }
    @Test fun arrowsLeaveFocusedControlsAvailable() {
        assertFalse(playerArrowTarget(JTextArea()))
        assertFalse(playerArrowTarget(JSlider()))
        assertFalse(playerArrowTarget(JButton()))
        assertTrue(playerArrowTarget(java.awt.Canvas()))
    }
    @Test fun seekFeedbackRetainsTargetAndCumulativeOffsetForGracePeriod() {
        val hint=DesktopSeekFeedback()
        hint.show(15000,60000,10000,100)
        assertEquals(15000L,hint.target)
        assertEquals("00:15 / 01:00 · +10秒",hint.text)
        hint.tick(500,true);assertTrue(hint.isVisible)
        hint.released(500);hint.tick(1699,false);assertTrue(hint.isVisible)
        hint.tick(1700,false);assertFalse(hint.isVisible)
    }
    @Test fun longPlainMessageWrapsAndScrollsAtNarrowWidth() {
        SwingUtilities.invokeAndWait {
            val message=DesktopMessage("<html>付费内容 & 错误\n".repeat(100),24)
            message.setSize(260,100);message.doLayout();message.viewport.doLayout()
            assertEquals(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER,message.horizontalScrollBarPolicy)
            assertTrue(message.textArea.lineWrap)
            assertTrue(message.textArea.wrapStyleWord)
            assertEquals("<html>付费内容 & 错误\n".repeat(100),message.text)
            assertTrue(message.textArea.preferredSize.height>message.viewport.height)
            assertTrue(message.maximumSize.height<=160)
            message.setSize(600,100);message.doLayout();message.viewport.doLayout()
            assertTrue(message.textArea.width<=600)
        }
    }
}
