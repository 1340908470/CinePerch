package ink.tooru.bicobico

import ink.tooru.bicobico.assistant.*
import ink.tooru.bicobico.content.canTransfer
import ink.tooru.bicobico.content.HomeNavigation
import ink.tooru.bicobico.content.PlayerPanels
import ink.tooru.bicobico.content.RequestedPlayback
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.domain.model.SearchHit
import ink.tooru.bicobico.player.*
import kotlin.math.hypot
import org.junit.Assert.*
import org.junit.Test

class CinemaTest {
    @Test fun flatAndSpecialFormatsStayFlat() {
        assertEquals(0,screenArc(ScreenLayout.FLAT,2700f,false))
        assertEquals(0,screenArc(ScreenLayout.WINGS,2700f,false))
        assertEquals(0,screenArc(ScreenLayout.CYLINDER,2700f,true))
        assertEquals(0,screenArc(ScreenLayout.CYLINDER,Float.NaN,false))
        assertEquals(0f,screenDepth(1f,0),0f)
        assertEquals(12,wingAngle(ScreenLayout.FLAT,2400f,12))
    }

    @Test fun curveAndWingAnglesGrowGraduallyAndStopAtTheirLimits() {
        val arc = (300..3500).map { screenArc(ScreenLayout.CYLINDER,it.toFloat(),false) }
        val wings = (300..3500).map { wingAngle(ScreenLayout.WINGS,it.toFloat(),17) }
        assertEquals(0,arc[1080-300])
        assertEquals(0,wings[900-300])
        assertEquals(56,arc.last())
        assertEquals(30,wings.last())
        for (values in listOf(arc,wings)) assertTrue(values.zipWithNext().all { (a,b) -> b-a in 0..1 })
    }

    @Test fun curvedSurfacePreservesLengthAndFullImageCoordinates() {
        for (angle in 1..56) {
            val strip = cylinderStrip(1.6f,.9f,angle,VideoRect())
            val top = strip.chunked(2).map { it.first() }
            val length = top.zipWithNext().sumOf { (a,b) -> hypot(b.x-a.x,b.z-a.z).toDouble() }
            assertEquals(1.6,length,.0002)
            assertEquals(0f,top.first().u,.00001f)
            assertEquals(1f,top.last().u,.00001f)
            assertEquals(1f,top.maxOf { it.v },.00001f)
            assertTrue(top.zipWithNext().all { (a,b) -> b.u > a.u && b.x > a.x })
            assertTrue(top.first().z > top.minOf { it.z })
            assertEquals(top.last().z,top.first().z,.00001f)
            assertTrue(strip.chunked(2).all { (a,b) -> a.y > b.y && a.v > b.v && a.u == b.u && a.z == b.z })
        }
    }

    @Test fun cropStaysCenteredWhenCurved() {
        val strip = cylinderStrip(1.6f,.9f,50,VideoRect(u=.6f,v=.8f))
        assertEquals(.2f,strip.minOf { it.u },.0001f)
        assertEquals(.8f,strip.maxOf { it.u },.0001f)
        assertEquals(.1f,strip.minOf { it.v },.0001f)
        assertEquals(.9f,strip.maxOf { it.v },.0001f)
    }

    private fun geometry(mode: ScreenLayout, scale: Float, width: Int = 1448,
                         source: Float = width / 816f, fit: PictureFit = PictureFit.FIT,
                         planar: Boolean = false, tilt: Int = 0) =
        screenGeometry(mode,PlayerSize(816,width),source,fit,scale,planar,tilt)

    @Test fun movingAnUnresizedWindowAdjustsTheScreenAndBothHinges() {
        val scales = listOf(.45f,1f,1.5f,2.5f,4f)
        val steps = scales.map { geometry(ScreenLayout.CYLINDER,it) }
        assertEquals(0,steps.first().arc)
        assertEquals(7,steps[1].arc)
        assertEquals(56,steps.last().arc)
        steps.zipWithNext().forEach { (a,b) ->
            assertTrue(b.arc > a.arc)
            assertTrue(b.side.angle > a.side.angle)
            assertTrue(b.side.z > a.side.z)
            assertTrue(b.side.x < a.side.x)
        }
        assertTrue(geometry(ScreenLayout.WINGS,2f).side.angle > geometry(ScreenLayout.WINGS,1f).side.angle)
        assertEquals(geometry(ScreenLayout.FLAT,1f,tilt=9),geometry(ScreenLayout.FLAT,2.5f,tilt=9))
    }

    @Test fun bothPanelEdgesStayOnTheVideoCylinderWithTheSameGap() {
        for (width in listOf(1280,1448,1920,2684)) {
            val g = geometry(ScreenLayout.CYLINDER,1f,width)
            val radius = width / Math.toRadians(g.arc.toDouble())
            val theta = Math.toRadians(g.side.angle.toDouble())
            val x = width*.5 + g.side.x
            val z = g.side.z.toDouble()
            assertEquals(radius,hypot(x,z-radius),.001)
            assertEquals(radius,hypot(x + PANEL_WIDTH_DP * kotlin.math.cos(theta),
                z + PANEL_WIDTH_DP * kotlin.math.sin(theta) - radius),.001)
            val hinge = kotlin.math.atan2(x,radius-z)
            assertEquals(PANEL_GAP_DP.toDouble(),radius*hinge-width*.5,.001)
            val tip = cylinderStrip(width/1000f,.816f,g.arc,VideoRect()).last()
            assertEquals(tip.x*1000,width*.5f - g.edgeInset,.001f)
        }
    }

    @Test fun sidePanelsTrackTheVisiblePictureAndFlatFallback() {
        val flat = SidePose(0f)
        assertEquals(flat,geometry(ScreenLayout.CYLINDER,1f,1920,source=9f/16,tilt=20).side)
        assertEquals(flat,geometry(ScreenLayout.CYLINDER,2f,2684,planar=true,tilt=20).side)
        val crop = geometry(ScreenLayout.CYLINDER,1f,1920,source=9f/16,fit=PictureFit.CROP)
        assertEquals(geometry(ScreenLayout.CYLINDER,1f,1920),crop)
        val letterbox = geometry(ScreenLayout.CYLINDER,1f,2200,source=1448/816f)
        assertEquals(geometry(ScreenLayout.CYLINDER,1f).arc,letterbox.arc)
        assertEquals(24f,geometry(ScreenLayout.WINGS,2f).side.x,0f)
        assertEquals(0f,geometry(ScreenLayout.WINGS,2f).side.z,0f)
    }

    @Test fun invalidScaleOrMissingConversionFallsBackToLogicalSize() {
        assertEquals(2.5f,spatialScale(2f,.8f),.0001f)
        for (invalid in listOf(Float.NaN,0f,-1f,Float.POSITIVE_INFINITY)) {
            assertEquals(1f,spatialScale(invalid,.8f),0f)
            assertEquals(1f,spatialScale(.8f,invalid),0f)
            assertEquals(geometry(ScreenLayout.CYLINDER,1f),geometry(ScreenLayout.CYLINDER,invalid))
        }
    }

    @Test fun captionBarWaitsForTheMatchingResizeWhenFocusChangesQuickly() {
        val panels = PlayerPanels()
        val aspect = 16f/9
        panels.toggleFocus(816,aspect)
        assertFalse(panels.sizedForFocus)
        panels.toggleFocus(1224,aspect)
        panels.windowSized(true)
        assertFalse(panels.sizedForFocus)
        panels.toggleFocus(816,aspect)
        panels.windowSized(true)
        assertTrue(panels.sizedForFocus)
        panels.toggleFocus(1224,aspect)
        assertTrue(panels.sizedForFocus)
        panels.windowSized(false)
        assertFalse(panels.sizedForFocus)
    }

    @Test fun changingOrientationPreferenceNeverOpensASecondActivePlayer() {
        val navigation = HomeNavigation()
        navigation.activePlayer = ink.tooru.bicobico.content.FACING_PLAYER
        assertEquals("FacingPlayer",navigation.playerId)
        navigation.activePlayer = ink.tooru.bicobico.content.PLAYER_WINDOW
        assertEquals("Player",navigation.playerId)
    }

    @Test fun onlyOrdinaryOnDemandVideoCanUseTheExternalPlayer() {
        assertTrue(canTransfer(false,false,false))
        assertFalse(canTransfer(true,false,false))
        assertFalse(canTransfer(false,true,false))
        assertFalse(canTransfer(false,false,true))
    }

    @Test fun voiceResizeUsesTheCurrentSizeAndHonorsLimits() {
        assertEquals(960,percentHeight(20,800,1.6f))
        assertEquals(640,percentHeight(-20,800,1.6f))
        assertEquals(PlayerSize.MIN,percentHeight(-99,800,1.6f))
        assertEquals(1350,percentHeight(200,800,2f))
        assertNull(percentHeight(0,800,1f))
        assertNull(percentHeight(Int.MAX_VALUE,800,1f))
        assertEquals(810,requestedHeight("increase",730,800,1.5f))
        assertEquals(800,requestedHeight("default",730,800,1.5f))
        assertNull(requestedHeight("other",700,800,1.5f))
    }

    @Test fun invalidActionsCannotChangeSpeedOrLayout() {
        assertEquals(1.5f,requestedSpeed(1.5))
        assertNull(requestedSpeed(9.0))
        assertNull(requestedSpeed(Double.NaN))
        assertEquals(ScreenLayout.WINGS,requestedLayout("wings"))
        assertNull(requestedLayout("unknown"))
    }

    @Test fun seekIsRelativeOrAbsoluteAndClampedInMilliseconds() {
        assertEquals(35000L,requestedSeek(30,true,5000,40000))
        assertEquals(30000L,requestedSeek(30,false,5000,40000))
        assertEquals(0L,requestedSeek(-30,true,5000,40000))
        assertEquals(40000L,requestedSeek(Int.MAX_VALUE,true,5000,40000))
        assertNull(requestedSeek(-1,false,5000,40000))
        assertNull(requestedSeek(30,true,5000,0))
    }

    @Test fun voiceAccessMustBeEnabledAndHaveALiveTarget() {
        var searches = 0
        try {
            AssistantBridge.home = { searches++ }
            assertFalse(AssistantBridge.route(Command.Search("电影"),false).success)
            assertFalse(AssistantBridge.route(Command.Search("  "),true).success)
            assertFalse(AssistantBridge.route(Command.Search("x".repeat(81)),true).success)
            assertFalse(AssistantBridge.route(Command.Pause,true).success)
            assertTrue(AssistantBridge.route(Command.Search("电影"),true).success)
            assertEquals(1,searches)
        } finally { AssistantBridge.home = null }
        assertFalse(AssistantBridge.route(Command.Search("电影"),true).success)
    }

    @Test fun manualSelectionCancelsPendingVoiceOptions() {
        val navigation = HomeNavigation()
        val pending = RequestedPlayback("video",0,Selection("creator","UP",1,"off","on"))
        navigation.requestedPlayback = pending
        val before = navigation.selectionRevision
        navigation.userSelectedVideo()
        assertTrue(pending.result.isCompleted)
        assertNull(navigation.requestedPlayback)
        assertNotEquals(before,navigation.selectionRevision)
    }

    @Test fun compoundCommandsRejectAmbiguousOrInvalidTargets() {
        assertTrue(Selection("results","",3,"off","on").valid())
        assertTrue(Selection("creator","影视飓风").valid())
        assertTrue(Selection("following","").valid())
        assertTrue(Selection("bvid","BV1QYhr6SEfo").valid())
        assertFalse(Selection("bvid","https://example.org/").valid())
        assertFalse(Selection("creator","",0).valid())
        assertFalse(Selection("following","somebody").valid())
        assertFalse(Selection("results","",0).valid())
        assertFalse(Selection("search","a",21).valid())
        assertFalse(Selection("search","a",1,"discard").valid())
        assertFalse(Selection("unknown","a").valid())
    }

    @Test fun creatorMatchingIsExactAndVisibleResultsKeepTheirOrder() {
        val hits = listOf(SearchHit(null,8,"用户甲"),SearchHit(null,9,"用户甲的朋友"),SearchHit(null,10,"用户乙"))
        assertEquals(8L,hits.exactCreator("用户甲"))
        assertNull(hits.exactCreator("用户"))
        assertNull((hits + SearchHit(null,11,"用户乙")).exactCreator("用户乙"))
        assertEquals(listOf(8L,10L),hits.visibleTo(setOf("mid:9")).map { it.mid })
    }

    @Test fun newestVideoIgnoresPinsRepostsBlockedCreatorsAndSelf() {
        fun entry(mid: Long, time: Long) =
            Submission(Clip("","","","BV$time",mid=mid),time,"",null).asDynamic("")
        val shared = entry(1,800)
        val repost = shared.copy(post = shared.post!!.copy(type = "DYNAMIC_TYPE_FORWARD"))
        val page = Page(listOf(entry(2,100),repost,entry(3,200),entry(4,700),entry(5,600)))
        assertEquals(3L,newestUpload(page,setOf("mid:4"),null,5)?.mid)
        assertEquals(2L,newestUpload(page,emptySet(),2,5)?.mid)
        assertNull(newestUpload(page,setOf("mid:2"),2,5))
    }
}
