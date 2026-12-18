package ink.tooru.bicobico.player

import org.junit.Assert.*
import org.junit.Test

class StereoTuningTest {
    @Test fun retainedSliderCallbacksMergeWithLatestValuesEvenAfterReset() {
        val state = androidx.compose.runtime.mutableStateOf(StereoTuning())
        val edits = ink.tooru.bicobico.content.StereoEdits(state)
        val strength = edits::strength
        val depth = edits::depth
        val pop = edits::pop
        strength(150f)
        depth(1.42f)
        pop(-.31f)
        assertEquals(StereoTuning(.015f,1.42f,-.31f),state.value)
        strength(70f)
        assertEquals(StereoTuning(.007f,1.42f,-.31f),state.value)
        state.value = StereoTuning()
        depth(.8f)
        assertEquals(StereoTuning(depth=.8f),state.value)
    }

    @Test fun neutralShapePreservesOldLevelsAndEyeDirection() {
        for (amount in listOf(.25f,.45f,.75f)) {
            val d = stereoDisparity(amount,false)
            val t = StereoTuning(d)
            assertEquals(d/2,t.offset(1f),1e-7f)
            assertEquals(-.65f*d/2,t.offset(0f),1e-7f)
            assertEquals(0f,t.offset(.5f),0f)
            assertTrue(t.copy(depth=2f).offset(.75f) > t.offset(.75f))
            assertTrue(t.copy(pop=1f).offset(.5f) > 0)
            assertTrue(t.copy(pop=-1f).offset(.5f) < 0)
        }
    }

    @Test fun separationIsBoundedAndDepthIsMonotone() {
        for (depth in listOf(0f,.5f,1f,2f)) for (pop in listOf(-1f,0f,1f)) {
            val t = StereoTuning(.02f,depth,pop)
            var prev = -.01f
            for (i in 0..255) {
                val near = i/255f
                val shift = t.offset(near)
                assertTrue(shift in prev..0.01f)
                assertEquals(0f,t.copy(disparity=0f).offset(near),0f)
                prev = shift
            }
        }
    }
}
