package ink.tooru.bicobico

import ink.tooru.bicobico.content.PlayerPanels
import ink.tooru.bicobico.content.PlaybackEnd
import ink.tooru.bicobico.content.playbackEndAction
import ink.tooru.bicobico.content.VideoFraming
import ink.tooru.bicobico.content.bulletDepthsDp
import ink.tooru.bicobico.content.bulletPlane
import ink.tooru.bicobico.player.*
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class PlayerWindowRegressionTest {
    private val wide = 16f / 9

    @Test fun onlyFinishedOnDemandPlaybackClosesAndAutoplayWins() {
        for (close in listOf(true,false)) {
            val last = if (close) PlaybackEnd.CLOSE else PlaybackEnd.STAY
            assertEquals(last, playbackEndAction(true,false,false,true,close))
            assertEquals(last, playbackEndAction(true,false,true,false,close))
            assertEquals(PlaybackEnd.NEXT, playbackEndAction(true,false,true,true,close))
            assertEquals(PlaybackEnd.STAY, playbackEndAction(false,false,true,true,close))
            assertEquals(PlaybackEnd.STAY, playbackEndAction(true,true,true,true,close))
            assertEquals(PlaybackEnd.STAY, playbackEndAction(true,false,true,true,close,editing = true))
            assertEquals(PlaybackEnd.STAY, playbackEndAction(true,false,true,false,close,refilling = true))
            assertEquals(PlaybackEnd.NEXT, playbackEndAction(true,false,true,true,close,refilling = true))
        }
    }

    @Test fun enteringFocusWithoutAnExplicitScaleNeverZoomsOrWritesPreferences() {
        for (aspect in listOf(.5625f,1f,wide,2.39f)) {
            val frame = VideoFraming()
            val panels = PlayerPanels(saveScale = { _, _ -> error("Unrequested scale change") })
            val initial = frame.target(panels,aspect)
            repeat(4) {
                frame.toggleFocus(panels,initial,aspect)
                assertEquals(initial,frame.target(panels,aspect))
            }
            assertFalse(panels.focused)
        }
    }

    @Test fun independentPercentagesSurviveReopenAndDifferentHomeSizes() {
        val saved = mutableMapOf<Boolean,Float>()
        fun open(height: Int) = PlayerPanels(PlayerSize.fit(height,wide),
            saved[false] ?: 1f,saved[true] ?: 0f) { focus, ratio -> saved[focus] = ratio }
        val frame = VideoFraming()
        val first = open(800)
        frame.scale(first,880)
        first.toggleFocus(first.currentHeight,wide)
        assertEquals(880,first.currentHeight)
        frame.scale(first,1040)
        first.toggleFocus(first.currentHeight,wide)
        assertEquals(880,first.currentHeight)
        val next = open(1000)
        assertFalse(next.focused)
        assertEquals(1100,next.currentHeight)
        next.toggleFocus(next.currentHeight,wide)
        assertEquals(1300,next.currentHeight)
        frame.reset(next)
        assertEquals(1000,next.currentHeight)
        val reopened = open(800)
        assertEquals(880,reopened.currentHeight)
        reopened.toggleFocus(reopened.currentHeight,wide)
        assertEquals(800,reopened.currentHeight)
    }

    @Test fun resizingFocusedCanvasDoesNotLeakItsShapeIntoRegularMode() {
        val frame = VideoFraming()
        val panels = PlayerPanels()
        val original = PlayerSize(800,1300)
        frame.recordDrag(panels,original,wide)
        frame.toggleFocus(panels,original,wide)
        frame.recordDrag(panels,PlayerSize(1050,1890),wide)
        frame.toggleFocus(panels,frame.target(panels,wide),wide)
        assertEquals(original,frame.target(panels,wide))
        frame.toggleFocus(panels,original,wide)
        assertEquals(1050,panels.currentHeight)
    }

    @Test fun temporaryAspectLimitDoesNotEraseLargerFocusPreference() {
        val panels = PlayerPanels(PlayerSize(1000,1600),focusScale = 1.4f)
        panels.toggleFocus(1000,2.4f)
        assertEquals(PlayerSize.maxHeight(2.4f),panels.currentHeight)
        val frame = VideoFraming()
        assertEquals(PlayerSize.maxHeight(2.4f),frame.target(panels,2.4f).height)
        assertEquals(1400,frame.target(panels,wide).height)
        panels.toggleFocus(panels.currentHeight,2.4f)
        panels.toggleFocus(1000,wide)
        assertEquals(1400,panels.currentHeight)
        val invalid = PlayerPanels(normalScale = Float.NaN,focusScale = -1f)
        invalid.toggleFocus(invalid.currentHeight,wide)
        assertEquals(PlayerSize.HOME.height,invalid.currentHeight)
    }

    @Test fun lateAcknowledgementsAndRoundingAreNotUserDrags() {
        val requested = PlayerSize.fit(1100,wide)
        val sizes = WindowMeasurements(requested)
        sizes.settled(null)
        assertFalse(sizes.isDrag(PlayerSize.HOME))
        assertFalse(sizes.isDrag(requested))
        assertFalse(sizes.isDrag(requested.copy(width = requested.width + 2)))
        assertTrue(sizes.isDrag(PlayerSize(900,1600)))
        assertTrue(sizes.isDrag(requested))
        assertFalse(sizes.isDrag(requested))
    }

    @Test fun stableWindowCorrectionsAndWidthOnlyDragsNeverPersistZoom() {
        val initial = PlayerSize(1428,2539)
        val sizes = WindowMeasurements(initial)
        sizes.settled(initial)
        assertFalse(sizes.isDrag(initial.copy(width = 2535)))
        assertTrue(sizes.isDrag(initial.copy(width = 2460)))
        val panels = PlayerPanels(normalScale = 1.75f,saveScale = { _, _ -> fail("Height unchanged") })
        val frame = VideoFraming()
        frame.recordDrag(panels,initial.copy(width = 2460),wide)
        assertEquals(2460,frame.target(panels,wide).width)
    }

    @Test fun resetOfPictureSettingsAlsoRestoresFirstFocusBehaviour() {
        val saved = mutableMapOf<Boolean,Float>()
        val panels = PlayerPanels(normalScale = .8f,focusScale = 1.4f) { focus, ratio -> saved[focus] = ratio }
        val frame = VideoFraming()
        panels.toggleFocus(panels.currentHeight,wide)
        frame.reset(panels,bothModes = true)
        assertEquals(mapOf(true to 0f,false to 1f),saved)
        panels.toggleFocus(panels.currentHeight,wide)
        frame.scale(panels,950)
        panels.toggleFocus(panels.currentHeight,wide)
        assertEquals(950,panels.currentHeight)
    }

    @Test fun projectionKeepsEveryBulletBandInsideTheVisiblePictureAndReservesCaptionSpace() {
        for (height in PlayerSize.MIN..PlayerSize.MAX step 9) {
            val size = PlayerSize.fit(height,wide)
            assertTrue(size.windowHeight >= height + PlayerSize.BAR_GAP + 104 + 32)
            for (aspect in listOf(1.33f,wide,2.39f)) for (scale in listOf(1f,4f,9f)) {
                val rect = videoRect(aspect,size.aspect,PictureFit.FIT)
                val g = screenGeometry(ScreenLayout.CYLINDER,size,aspect,PictureFit.FIT,scale,false,0)
                for (clearance in bulletDepthsDp.map { it.toFloat() } + 14f) for (distance in listOf(1200f,1750f,2400f)) {
                    val x = size.width / 2f - g.insetX(clearance)
                    val y = size.height / 2f - g.insetY(clearance)
                    assertTrue(x > 0 && y > 0)
                    val near = distance - g.inFront(clearance)
                    assertTrue(x / near <= g.halfChord / (distance - g.rise) + .0001f)
                    assertTrue(y / near <= size.height * rect.height / 2 / distance + .0001f)
                }
            }
        }
    }

    @Test fun lowerRowPopupsClearTheWholeBarEvenAtMaximumCurvature() {
        for (height in listOf(360,653,816,898,1200,1512)) for (mode in ScreenLayout.entries) {
            val size = PlayerSize.fit(height,wide)
            for (scale in listOf(1f,2f,4f,9f)) {
                val g = screenGeometry(mode,size,wide,PictureFit.FIT,scale,false,0)
                for (barWidth in listOf(48,500,800,1000)) for (distance in listOf(1200f,1500f,3000f)) {
                    val top = size.windowHeight / 2f + size.barOffset
                    val bottom = size.windowHeight / 2f + g.menuOffsetY(size,barWidth)
                    assertTrue(bottom / (distance - g.menuDepth) < top / (distance - g.barDepth(barWidth)))
                }
            }
        }
    }

    @Test fun reapplyCurveOnceOnFirstFrameAndAfterEachSurfaceRestore() {
        val panel = PanelGeometry(1.45f,.816f,wide,PictureFit.FIT,56)
        val binding = PanelBinding()
        assertTrue(binding.needsUpdate(panel,-1))
        binding.applied(panel,-1)
        assertFalse(binding.needsUpdate(panel,-1))
        repeat(4) { generation ->
            assertTrue(binding.needsUpdate(panel,generation))
            binding.applied(panel,generation)
            repeat(100) { assertFalse(binding.needsUpdate(panel,generation)) }
        }
        for (changed in listOf(panel.copy(arc = 32),panel.copy(source = 1f),panel.copy(width = 1.2f),
            panel.copy(height = .94f),panel.copy(fit = PictureFit.CROP))) {
            assertTrue(binding.needsUpdate(changed,3))
        }
        val flat = panel.copy(arc = 0)
        binding.applied(flat,3)
        assertFalse(binding.needsUpdate(flat,4))
        assertTrue(binding.needsUpdate(panel,4))
    }

    @Test fun failingOnceKeepsTheCurveRequestAndDisablesOnlyTheAffectedLayers() {
        val desired = screenGeometry(ScreenLayout.CYLINDER,PlayerSize.HOME,wide,PictureFit.FIT,4f,false,0)
        val fallback = desired.effective(true)
        assertEquals(0,fallback.arc)
        assertEquals(0f,fallback.rise,0f)
        assertEquals(SidePose(0f),fallback.side)
        assertTrue(fallback.planarOnly)
        assertEquals(ScreenLayout.CYLINDER,fallback.mode)
        assertEquals(56,desired.effective(false).arc)
        assertFalse(desired.effective(false).planarOnly)
    }

    @Test fun everyBulletAndPopupPlaneClearsTheActualVideoVerticesAtEveryCurvature() {
        val seen = mutableSetOf<Int>()
        val depths = (0L..5L).flatMap { id -> listOf(bulletPlane(id,true),bulletPlane(id,false),bulletPlane(id,true,true)) }
            .map { bulletDepthsDp[it] }.toSet()
        assertEquals(bulletDepthsDp.toSet(),depths)
        for (width in 1080..2700 step 5) {
            val g = screenGeometry(ScreenLayout.CYLINDER,PlayerSize(1080,width),width/1080f,PictureFit.FIT,1f,false,0)
            if (g.arc == 0) continue
            seen.add(g.arc)
            // Reconstruct world Z from the centered mesh in the actual SpatialView depth.
            val vertices = cylinderStrip(width/1000f,1.08f,g.arc,VideoRect())
            for (point in vertices) {
                val z = (g.rise + 8) / 2f + point.z * 1000f
                assertEquals(z,4f + g.depthAt(point.x*1000f),.002f)
                for (layer in depths) assertTrue(g.inFront(layer.toFloat()) > z)
                for (offset in listOf(10f,14f,16f,18f,24f,48f)) assertTrue(g.inFront(offset) > z)
                for (bar in listOf(48,500,800,1000)) {
                    if (abs(point.x * 1000f) <= bar/2 + 160) assertTrue(g.barDepth(bar) > z)
                    assertTrue(g.menuDepth > g.barDepth(bar))
                }
            }
            assertTrue(g.menuDepth > g.inFront(depths.max().toFloat()))
        }
        assertEquals((1..56).toSet(),seen)
    }

    @Test fun narrowWindowsAndSpecialSourcesKeepTheBarFlatAndMenusInFrontOfBullets() {
        for (mode in ScreenLayout.entries) for (fit in PictureFit.entries) {
            val g = screenGeometry(mode,PlayerSize.HOME,wide,fit,4f,true,8)
            assertEquals(0f,g.rise,0f)
            assertEquals(24f,g.barDepth(800),0f)
            assertTrue(g.menuDepth > bulletDepthsDp.max())
            assertEquals(12f,g.inFront(12f),0f)
        }
        val pillarbox = screenGeometry(ScreenLayout.CYLINDER,PlayerSize(816,2300),wide,PictureFit.FIT,5f,false,0)
        assertEquals(816 * wide,pillarbox.arcWidth,.01f)
        assertEquals(816 * wide,2 * (pillarbox.halfChord + pillarbox.edgeInset),.01f)
        assertEquals(pillarbox.rise,pillarbox.depthAt(1200f),0f)
    }
}
