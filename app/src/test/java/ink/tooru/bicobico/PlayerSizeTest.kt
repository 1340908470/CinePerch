package ink.tooru.bicobico

import ink.tooru.bicobico.player.PlayerSize
import ink.tooru.bicobico.player.PlayerHeightProfile
import ink.tooru.bicobico.player.PictureRatio
import ink.tooru.bicobico.content.PlayerPanels
import ink.tooru.bicobico.content.HomeWindow
import ink.tooru.bicobico.content.panelRotation
import ink.tooru.bicobico.content.panelPopupLeft
import ink.tooru.bicobico.content.panelTiltRange
import ink.tooru.bicobico.content.playerBarTiltRange
import ink.tooru.bicobico.content.restorePlayerBarTilt
import ink.tooru.bicobico.content.DEFAULT_PLAYER_BAR_TILT
import ink.tooru.bicobico.content.DEFAULT_PANEL_TILT
import com.pico.spatial.ui.design.windows.SubwindowPlacement
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import org.junit.Assert.*
import org.junit.Test

class PlayerSizeTest {
    @Test fun sideMenusStayInsideBothPanelEdgesAtAnyScale() {
        for (scale in 1..4) for (x in listOf(0,24,180,336,360)) for (width in listOf(52,174,240,318,356)) {
            val left = panelPopupLeft(x*scale,360*scale,width*scale,16*scale)
            val inset = minOf(16,(360-width)/2)*scale
            assertTrue(left >= inset)
            assertTrue(left + width*scale <= 360*scale - inset)
            if (x == 180) assertEquals((360-width)*scale/2,left)
        }
    }

    @Test fun stackedQualityMenuStaysInsideThePictureWindow() {
        assertEquals(0f,PlayerSize.fit(520,16f/9).stackedMenuInset(810),0f)
        assertEquals(182f,PlayerSize.fit(768,9f/16).stackedMenuInset(796),0f)
        assertEquals(60f,PlayerSize.fit(360,0.5f).stackedMenuInset(440),0f)
    }

    @Test fun openingWaitsForTheRequestedOrientationAndSavedHeight() {
        val portrait = PlayerSize.fit(768,9f/16)
        assertFalse(portrait.matchesWindow(924f,586f))
        assertTrue(portrait.matchesWindow(432f,866f))
        val wide = PlayerSize.fit(520,16f/9)
        assertTrue(wide.matchesWindow(924f,586f))
        assertFalse(wide.matchesWindow(432f,866f))
        assertFalse(PlayerSize.fit(720,16f/9).matchesWindow(996f,631f))
    }

    @Test fun playbackOnlyRestoresHomeOnceEvenAfterManualReturn() {
        var hides = 0
        var restores = 0
        val home = HomeWindow({ hides++; true },{ restores++; true })
        home.hide()
        home.hide()
        assertEquals(1,hides)
        assertTrue(home.restore())
        assertFalse(home.restore())
        assertEquals(1,restores)
        home.hide()
        assertTrue(home.restore())
        assertEquals(2,restores)
    }

    @Test fun playerDisposalRetriesFailedPauseRestore() {
        var attempts = 0
        val home = HomeWindow({ true },{ ++attempts == 2 })
        home.hide()
        assertFalse(home.restore())
        assertTrue(home.restore())
        assertFalse(home.restore())
        assertEquals(2,attempts)
    }

    @Test fun closingPlayerLeavesAnAlreadyMinimizedHomeAlone() {
        val home = HomeWindow({ false },{ error("Unexpected restore") })
        home.hide()
        assertFalse(home.restore())
    }

    @Test fun sideWindowsStopAboveOverhangingControlsAndOtherwiseReachTheirBottom() {
        val layout = PlayerSize(504,896)
        assertEquals(504,layout.sideHeight(897,104,true))
        assertEquals(616,layout.sideHeight(896,104,true))
        assertEquals(616,layout.barBottom(104,true))
        assertEquals(596,layout.barBottom(56,false))
        assertEquals(596,layout.sideHeight(810,56,false))
        assertEquals(504,layout.sideHeight(0,0,false))
        assertEquals(504,PlayerSize.fit(504,9f/16).sideHeight(740,56,true))
    }

    @Test fun playbackModesRememberIndependentHeights() {
        val saved = mutableMapOf("windowPictureHeight" to 580)
        fun height(aspect: Float, feed: Boolean = false) = PlayerHeightProfile.select(aspect,feed).let {
            saved[it.key] ?: it.defaultHeight
        }
        assertEquals(520,PlayerHeightProfile.LANDSCAPE.defaultHeight)
        assertEquals(768,height(9f/16))
        assertEquals(432,PlayerSize.fit(height(9f/16),9f/16).width)
        assertEquals(720,height(16f/9,true))
        saved[PlayerHeightProfile.PORTRAIT.key] = 820
        saved[PlayerHeightProfile.FEED.key] = 660
        assertEquals(580,height(16f/9))
        assertEquals(820,height(3f/4))
        assertEquals(660,height(9f/16,true))
        assertEquals(580,height(1f))
    }

    @Test fun portraitControlsUseTheirOwnWidth() {
        val picture = PlayerSize.fit(504,9f/16)
        val controls = picture.controlsFor(portrait = true)
        assertEquals(320,picture.windowWidth)
        assertEquals(picture.height,controls.height)
        assertTrue(controls.showSkips && controls.showTimeline && controls.showExtras)
        val landscape = PlayerSize.fit(504,16f/9)
        assertSame(landscape,landscape.controlsFor(portrait = false))
    }

    @Test fun tiltLimitsAndSavedAnglesUsePositiveDegrees() {
        assertEquals(1..30,panelTiltRange)
        assertEquals(0..20,playerBarTiltRange)
        assertEquals(6,DEFAULT_PLAYER_BAR_TILT)
        for (angle in 0..12) assertEquals(angle,restorePlayerBarTilt(-angle))
        for (angle in playerBarTiltRange) assertEquals(angle,restorePlayerBarTilt(angle))
        assertEquals(20,restorePlayerBarTilt(21))
        assertEquals(20,restorePlayerBarTilt(Int.MIN_VALUE))
    }

    @Test fun tiltUsesMirroredAxesAndInnerHinges() {
        for (degrees in listOf(0,panelTiltRange.first,DEFAULT_PANEL_TILT,panelTiltRange.last)) {
            val left = panelRotation(SubwindowPlacement.Left,degrees.toFloat())
            val right = panelRotation(SubwindowPlacement.Right,degrees.toFloat())
            assertEquals(NormalizedPoint3D.Right,left.pivot)
            assertEquals(NormalizedPoint3D.Left,right.pivot)
            assertEquals(degrees.toFloat(),left.degree,0f)
            assertEquals(left.degree,right.degree,0f)
            assertEquals(1f,left.axis.y,0f)
            assertEquals(-1f,right.axis.y,0f)
        }
    }

    @Test fun fixedHeightForEveryAspect() {
        val cases = listOf(16f/9 to 924, 4f/3 to 693, 9f/16 to 293, 2.39f to 1243, 1f to 520)
        for ((ratio,width) in cases) {
            val size = PlayerSize.fit(PlayerSize.DEFAULT,ratio)
            assertEquals(width,size.width)
            assertEquals(520,size.height)
            assertEquals(586,size.windowHeight)
        }
    }

    @Test fun scaleBoundsAndFallback() {
        assertEquals(PlayerSize(360,640),PlayerSize.fit(-1,Float.NaN))
        assertEquals(PlayerSize(1512,851),PlayerSize.fit(2000,9f/16))
        assertEquals(PlayerSize(540,960),PlayerSize.fit(540,16f/9))
    }

    @Test fun systemResizePreservesHeightThroughAspectChanges() {
        for (height in PlayerSize.MIN..PlayerSize.MAX) {
            val wide = PlayerSize.fit(height,16f / 9)
            val vertical = PlayerSize.fit(PlayerSize.pictureHeight(wide.windowHeight),9f / 16)
            assertEquals(height,vertical.height)
            assertEquals(wide.windowHeight,vertical.windowHeight)
        }
        assertEquals(PlayerSize(900,2700),PlayerSize.fit(1450,3f))
    }

    @Test fun controlsFitWithoutShrinkingTouchTargets() {
        assertEquals(274,PlayerSize(504,896).timelineWidth)
        for (width in 202..1800) {
            val bar = PlayerSize(360,width).controlsFor(portrait = width < 360)
            val buttons = 5 + (if (bar.showSkips) 2 else 0) +
                (if (bar.showExtras) 4 else 0)
            assertTrue(bar.timelineWidth >= 0)
            assertTrue(94 + buttons * 48 + bar.timelineWidth <= bar.windowWidth)
        }
    }

    @Test fun narrowWindowsMoveTimelineToSettings() {
        assertFalse(PlayerSize.fit(504,9f/16).showTimeline)
        assertTrue(PlayerSize.fit(504,16f/9).showTimeline)
        assertTrue(PlayerSize.fit(950,9f/16).showTimeline)
        for (width in 202..1800) {
            val layout = PlayerSize(504,width)
            assertEquals(width >= 476,layout.showTimeline)
            if (layout.showTimeline) assertTrue(layout.timelineWidth >= 142)
        }
    }

    @Test fun feedStartsWithIntroductionAndPlaylistAndKeepsSettingsInItsOwnTab() {
        val panels = PlayerPanels().apply { left = "相关视频"; right = 2; settingsOpen = true }
        panels.enterFeed()
        assertEquals("简介",panels.leftTab(hasParts = true))
        assertEquals("简介",panels.leftTab(hasParts = false))
        assertEquals(0,panels.rightTab(live = false,hasPlaylist = true,inFeed = true))
        panels.right = 3
        assertEquals(3,panels.rightTab(false,true,inFeed = true))
        assertEquals(0,panels.rightTab(false,true))
        assertEquals(2,panels.rightTab(false,false))
        assertEquals(1,panels.rightTab(true,false))
        assertFalse(panels.settingsOpen)
        panels.right = 1
        assertEquals("简介",panels.leftTab(hasParts = false))
        panels.left = "选集"
        assertEquals("选集",panels.leftTab(hasParts = true))
        assertEquals("简介",panels.leftTab(hasParts = false))
    }

    @Test fun windowPreservesTabsWhenSomeAreTemporarilyUnavailable() {
        val panels = PlayerPanels()
        panels.settingsOpen = true
        panels.settingsTab = 2
        panels.left = "选集"
        assertEquals("简介",panels.leftTab(false))
        assertEquals(1,panels.rightTab(true,false))
        assertEquals("选集",panels.leftTab(true))
        assertEquals(2,panels.rightTab(false,true))
        panels.right = 0
        assertEquals(1,panels.rightTab(true,false))
        assertEquals(2,panels.rightTab(false,false))
        assertEquals(0,panels.rightTab(false,true))
        assertTrue(panels.settingsOpen)
        assertEquals(2,panels.settingsTab)
        val fresh = PlayerPanels()
        assertFalse(fresh.settingsOpen)
        assertEquals("简介",fresh.leftTab(true))
        assertEquals(2,fresh.rightTab(false,true))
    }

    @Test fun ratioAndFocusDoNotResetOpenPanels() {
        val state = PlayerPanels().apply { left = "选集"; right = 1; settingsOpen = true }
        val framing = ink.tooru.bicobico.content.VideoFraming()
        assertEquals(PictureRatio.AUTO,framing.ratio)
        assertEquals(9f/16,framing.ratio.resolve(9f/16),.001f)
        assertEquals(16f/9,framing.ratio.resolve(Float.NaN),.001f)
        framing.ratio = PictureRatio.CLASSIC
        val aspect = framing.ratio.resolve(16f/9)
        assertEquals(PlayerSize(408,544),PlayerSize.fit(408,aspect))
        state.toggleFocus(408,aspect)
        assertEquals(612,state.focusHeight)
        assertTrue(state.focused)
        state.focusSettings = true
        state.toggleFocus(408,aspect)
        assertNull(state.focusHeight)
        assertFalse(state.focusSettings)
        assertTrue(state.settingsOpen)
        assertEquals("选集",state.left)
        assertEquals(1,state.right)
        state.toggleFocus(1400,21f/9)
        assertTrue(PlayerSize.fit(state.focusHeight!!,21f/9).width <= 2700)
    }
}
