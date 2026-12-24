package ink.tooru.bicobico

import ink.tooru.bicobico.content.dragBrightness
import ink.tooru.bicobico.player.MIN_BRIGHTNESS
import ink.tooru.bicobico.player.panelOpacity
import ink.tooru.bicobico.player.videoBrightness
import org.junit.Assert.*
import org.junit.Test

class PanelBrightnessTest {
    @Test fun aDisplayedHundredPercentAlwaysRemovesTheLayer() {
        for (value in listOf(.995f, .99999f, 1f, 1.1f)) {
            assertEquals(1f, videoBrightness(value), 0f)
            assertEquals(0f, panelOpacity(value, stereo = false), 0f)
        }
        assertTrue(panelOpacity(.99f, stereo = false) > 0f)
    }

    @Test fun intentionalDimmingIsMonotoneAndStereoHasNoSecondPass() {
        var last = 1f
        for (i in 12..100) {
            val value = i / 100f
            val opacity = panelOpacity(value, stereo = false)
            assertTrue(opacity in 0f..last)
            assertEquals(1f - value, opacity, .00001f)
            assertEquals(0f, panelOpacity(value, stereo = true), 0f)
            last = opacity
        }
    }

    @Test fun invalidStoredPreferencesNeverProduceABlackOrUndefinedLayer() {
        for (value in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY))
            assertEquals(1f, videoBrightness(value), 0f)
        assertEquals(MIN_BRIGHTNESS, videoBrightness(-1f), 0f)
        assertEquals(.61f, videoBrightness(.61f), 0f)
    }

    @Test fun pinchDriftDoesNotChangeStoredBrightnessAtAnyWindowSize() {
        for (h in listOf(360, 816, 1080, 1500, 3000)) {
            for (delta in listOf(-19f, 19f, -.025f * h, .025f * h)) {
                assertNull(dragBrightness(1f, delta, h, 10f))
                assertNull(dragBrightness(.6f, delta, h, 10f))
            }
        }
        assertNull(dragBrightness(1f, 25f, 0, 10f))
        assertNull(dragBrightness(1f, Float.NaN, 1000, 10f))
    }

    @Test fun deliberateDragIsContinuousPastThresholdAndCanRestoreFullBrightness() {
        assertEquals(.6f - .0015f, dragBrightness(.6f, 31f, 1000, 10f)!!, .0001f)
        assertEquals(.75f, dragBrightness(.6f, -130f, 1000, 10f)!!, .0001f)
        assertEquals(.45f, dragBrightness(.6f, 130f, 1000, 10f)!!, .0001f)
        assertEquals(1f, dragBrightness(.6f, -500f, 1000, 10f)!!, 0f)
        assertEquals(MIN_BRIGHTNESS, dragBrightness(.6f, 500f, 1000, 10f)!!, 0f)
    }
}
