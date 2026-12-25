package ink.tooru.bicobico

import ink.tooru.bicobico.player.PlayerSize
import ink.tooru.bicobico.content.FocusControls
import ink.tooru.bicobico.player.PictureFit
import ink.tooru.bicobico.player.videoRect
import ink.tooru.bicobico.player.PictureRatio
import ink.tooru.bicobico.content.PlayerPanels
import ink.tooru.bicobico.content.VideoFraming
import ink.tooru.bicobico.content.HomeWindow
import ink.tooru.bicobico.content.HomeNavigation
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

    @Test fun openingWaitsForTheRequestedCanvasAndExtraClearance() {
        val portrait = PlayerSize.fit(768,9f/16)
        assertFalse(portrait.matchesWindow(1536f,964f))
        assertTrue(portrait.matchesWindow(432f,916f))
        assertTrue(PlayerSize.HOME.matchesWindow(1536f,964f))
        assertFalse(PlayerSize.HOME.matchesWindow(1536f,816f))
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

    @Test fun restoreThroughTheContainerAlsoRevealsHomeContentAndControls() {
        val navigation = HomeNavigation()
        var calls = 0
        val home = HomeWindow({ true },{ false },restoreContainer = { calls++; true })
        navigation.attachHome(home)
        repeat(3) {
            home.hide()
            assertTrue(navigation.homeHidden)
            assertTrue(navigation.restorePlayerHome { error("Container already restored") })
            assertFalse(navigation.homeHidden)
            assertFalse(navigation.restorePlayerHome { error("Duplicate close") })
        }
        assertEquals(3,calls)
    }

    @Test fun returningThroughTheTaskClearsHiddenStateOnlyOnSuccess() {
        val navigation = HomeNavigation()
        val home = HomeWindow({ true },{ false })
        navigation.attachHome(home)
        repeat(2) {
            home.hide()
            assertFalse(navigation.restorePlayerHome { false })
            assertTrue(navigation.homeHidden)
            assertTrue(navigation.restorePlayerHome { true })
            assertFalse(navigation.homeHidden)
        }
    }

    @Test fun aDetachedContainerRestoresOnceWithoutReusingItsActivity() {
        val navigation = HomeNavigation()
        var restored = 0
        val home = HomeWindow({ true },{ error("Activity detached") },restoreContainer = { restored++; true })
        navigation.attachHome(home)
        home.hide()
        navigation.detachHome(home)
        repeat(2) { assertTrue(navigation.restorePlayerHome { error("Unexpected restart") }) }
        assertEquals(1,restored)
        val replacement = HomeWindow({ true },{ true })
        navigation.attachHome(replacement)
        navigation.detachHome(home)
        assertSame(replacement,navigation.homeWindow)
        assertFalse(navigation.homeHidden)
    }

    @Test fun manualReturnAndFailedMinimizeNeverReopenAVisibleHome() {
        val navigation = HomeNavigation()
        for (minimize in listOf(true,false)) {
            val home = HomeWindow({ minimize },{ true },restoreContainer = { error("Already visible") })
            navigation.attachHome(home)
            home.hide()
            if (minimize) assertTrue(home.restore())
            assertFalse(navigation.homeHidden)
            assertFalse(navigation.restorePlayerHome { error("Do not steal focus") })
        }
    }

    @Test fun repeatedPlayerReturnsKeepTheOriginalHomeWindowAndSize() {
        val navigation = HomeNavigation()
        val size = PlayerSize(640,1205)
        val home = HomeWindow({ true },{ true })
        navigation.homeSize = size
        navigation.attachHome(home)
        repeat(3) {
            home.hide()
            assertTrue(navigation.homeHidden)
            assertTrue(navigation.restorePlayerHome { error("Do not create another task") })
            assertSame(home,navigation.homeWindow)
            assertFalse(navigation.homeHidden)
            assertEquals(size,navigation.homeSize)
        }
    }

    @Test fun replacementWindowIgnoresLatePlayerDisposal() {
        val navigation = HomeNavigation()
        val old = HomeWindow({ true },{ true },restoreContainer = { error("Stale container") })
        navigation.attachHome(old)
        old.hide()
        navigation.detachHome(old)
        val active = HomeWindow({ true },{ error("Active Home was already visible") })
        navigation.attachHome(active)
        assertFalse(navigation.restorePlayerHome { error("Do not reopen a visible Home") })
        assertSame(active,navigation.homeWindow)
        assertFalse(navigation.homeHidden)
    }

    @Test fun controlsAlwaysStartOutsideThePicture() {
        for (height in listOf(360,520,816,1000,1512)) for (aspect in listOf(9f/16,16f/9,2f)) {
            val size = PlayerSize.fit(height,aspect)
            assertEquals(size.height + PlayerSize.BAR_GAP,size.windowHeight + size.barOffset)
        }
    }

    @Test fun autoUsesHomeHeightAndFollowsEachSourceInsteadOfTheHomeAspect() {
        for (home in listOf(PlayerSize.HOME,PlayerSize(1000,2000),PlayerSize(640,1100))) {
            val panels = PlayerPanels(PlayerSize.fromHome(home.width,home.height))
            val framing = VideoFraming()
            for (source in listOf(9f/16,16f/9,2.39f,4f/3,1f)) {
                val picture = framing.target(panels,source)
                assertEquals(home.height,picture.height)
                assertEquals(source,picture.aspect,.001f)
                val rect = videoRect(source,picture.aspect,framing.fit)
                assertEquals(source,picture.aspect * rect.width / rect.height,.001f)
                assertEquals(1f,maxOf(rect.width,rect.height),.001f)
                assertEquals(1f,rect.u,0f)
                assertEquals(1f,rect.v,0f)
            }
            panels.toggleFocus(panels.pictureHeight,16f/9)
            assertTrue(panels.focusHeight!! >= home.height)
            panels.toggleFocus(panels.pictureHeight,16f/9)
            assertEquals(home.height,panels.pictureHeight)
        }
        assertEquals(PlayerSize.HOME,PlayerSize.fromHome(0,0))
        assertEquals(PlayerSize(1350,2700),PlayerSize.fromHome(4000,2000))
    }

    @Test fun nonUniformDragChangesOnlyTheFrameAndNeverRequestsACounterResize() {
        val panels = PlayerPanels()
        val framing = VideoFraming()
        for (width in listOf(320,620,1350,2700)) for (height in listOf(360,816,1512)) {
            val actual = PlayerSize.fromWindow(width,PlayerSize.hostHeight(height))
            assertEquals(PlayerSize(height,width),actual)
            for (source in listOf(9f/16,4f/3,16f/9,2.39f)) {
                framing.recordDrag(panels,actual,source)
                assertEquals(0,framing.resizeRequest)
                assertEquals(height,panels.pictureHeight)
                val rect = videoRect(source,actual.aspect,framing.fit)
                assertEquals(source,actual.aspect*rect.width/rect.height,.001f)
                assertEquals(1f,rect.u,0f)
                assertEquals(1f,rect.v,0f)
            }
        }
    }

    @Test fun scalingPreservesManualShapeAndResetRestoresFullSource() {
        val panels = PlayerPanels()
        val framing = VideoFraming()
        val source = 16f/9
        framing.recordDrag(panels,PlayerSize(600,900),source)
        framing.scale(panels,800)
        assertEquals(PlayerSize(800,1200),framing.target(panels,source))
        assertEquals(PlayerSize(800,450),VideoFraming().target(panels,9f/16))
        framing.selectRatio(PictureRatio.CLASSIC)
        assertEquals(PlayerSize(800,1067),framing.target(panels,source))
        framing.fit = PictureFit.CROP
        framing.selectRatio(PictureRatio.AUTO)
        assertEquals(PictureFit.FIT,framing.fit)
        assertEquals(PlayerSize(800,1422),framing.target(panels,source))
        framing.fit = PictureFit.STRETCH
        framing.reset(panels)
        assertEquals(PlayerSize(816,1451),framing.target(panels,source))
        assertEquals(PictureFit.FIT,framing.fit)
        assertNull(framing.draggedAspect)
    }

    @Test fun focusAdjustmentsLeaveRegularWindowHeightAlone() {
        val panels = PlayerPanels()
        val framing = VideoFraming()
        framing.scale(panels,700)
        panels.toggleFocus(panels.currentHeight,16f/9)
        assertEquals(700,panels.currentHeight)
        framing.scale(panels,1240)
        assertEquals(1240,framing.target(panels,16f/9).height)
        panels.toggleFocus(panels.currentHeight,16f/9)
        assertEquals(700,framing.target(panels,16f/9).height)
        panels.toggleFocus(panels.currentHeight,16f/9)
        assertEquals(1240,framing.target(panels,16f/9).height)
    }

    @Test fun systemMinWidthIsNotAUserOverrideForNarrowPortrait() {
        val panels = PlayerPanels()
        val framing = VideoFraming()
        framing.recordDrag(panels,PlayerSize(400,320),9f/16)
        assertNull(framing.draggedAspect)
        framing.scale(panels,816)
        assertEquals(PlayerSize(816,459),framing.target(panels,9f/16))
    }

    @Test fun homeScaleRespectsBothMinimumDimensions() {
        for (home in listOf(PlayerSize.HOME,PlayerSize(640,2000),PlayerSize(1120,1100))) {
            val range = home.homeHeightRange()
            assertTrue(home.height in range)
            val min = PlayerSize.fit(range.first,home.aspect)
            assertTrue(min.width >= PlayerSize.HOME_MIN_WIDTH && min.height >= PlayerSize.HOME_MIN_HEIGHT)
            assertTrue(PlayerSize.fit(range.last,home.aspect).width <= PlayerSize.MAX_WIDTH)
        }
    }

    @Test fun focusStaysWithinOneWindowAndNextWindowUsesLatestHomeSize() {
        val current = PlayerPanels()
        current.toggleFocus(current.pictureHeight,current.homeSize.aspect)
        current.enterFeed()
        assertTrue(current.focused)
        assertEquals(816,current.focusHeight)
        val next = PlayerPanels(PlayerSize.fromHome(2000,1000))
        assertFalse(next.focused)
        assertEquals(1000,next.pictureHeight)
        assertEquals(2f,next.homeSize.aspect,0f)
    }

    @Test fun focusStartsHiddenAndOldTimeoutsCannotInterruptNewInput() {
        val controls = FocusControls()
        assertFalse(controls.visible)
        controls.reveal()
        val first = controls.interaction
        controls.reveal()
        controls.hideIfIdle(first)
        assertTrue(controls.visible)
        controls.pressed = true
        controls.hideIfIdle(controls.interaction)
        assertTrue(controls.visible)
        controls.pressed = false
        controls.hideIfIdle(controls.interaction)
        assertFalse(controls.visible)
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
            val size = PlayerSize.fit(520,ratio)
            assertEquals(width,size.width)
            assertEquals(520,size.height)
            assertEquals(668,size.windowHeight)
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
        assertEquals(408,state.focusHeight)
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
