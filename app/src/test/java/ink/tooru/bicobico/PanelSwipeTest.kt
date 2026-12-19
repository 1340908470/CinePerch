package ink.tooru.bicobico.content

import org.junit.Assert.*
import org.junit.Test

class PanelSwipeTest {
    @Test fun indicatorTracksUnequalTabWidthsInBothDirections() {
        val centers = mapOf(0 to 32f,1 to 108f,2 to 200f)
        assertEquals(70f,indicatorCenter(centers,.5f))
        assertEquals(131f,indicatorCenter(centers,1.25f))
        assertEquals(200f,indicatorCenter(centers,2f))
        assertEquals(32f,indicatorCenter(centers,0f))
        assertNull(indicatorCenter(emptyMap(),0f))
    }

    @Test fun swipeFollowsVisibleLeftTabsWithoutWrapping() {
        val tabs = listOf("简介","选集","相关视频")
        assertEquals("选集",swipeTarget(tabs,"简介",-48f,42f))
        assertEquals("选集",swipeTarget(tabs,"相关视频",300f,42f))
        assertNull(swipeTarget(tabs,"简介",50f,42f))
        assertNull(swipeTarget(tabs,"相关视频",-50f,42f))
        assertNull(swipeTarget(tabs,"章节",50f,42f))
    }

    @Test fun rightPanelUsesVisualOrderAndOptionalTabs() {
        val feed = rightPanelTabs(false,true,true)
        assertEquals(listOf(0,3,1,2),feed)
        assertEquals(3,swipeTarget(feed,0,-60f,42f))
        assertEquals(3,swipeTarget(feed,1,60f,42f))
        assertEquals(listOf(0,1,2),rightPanelTabs(false,true,false))
        assertEquals(listOf(1,2),rightPanelTabs(false,false,false))
        assertEquals(listOf(1),rightPanelTabs(true,true,true))
    }

    @Test fun tapsVerticalAndDiagonalDragsDoNotSwitchTabs() {
        assertFalse(horizontalIntent(0f,20f))
        assertFalse(horizontalIntent(-20f,19f))
        assertTrue(horizontalIntent(-40f,10f))
        assertTrue(horizontalIntent(40f,-10f))
        assertNull(swipeTarget(listOf(0,1),0,-41f,42f))
        assertEquals(1,swipeTarget(listOf(0,1),0,-42f,42f))
    }
}
