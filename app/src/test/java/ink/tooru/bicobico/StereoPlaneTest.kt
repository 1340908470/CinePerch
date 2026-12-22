package ink.tooru.bicobico.player

import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class StereoPlaneTest {
    private val plane = StereoPlane()
    private fun advance(t: Long, z: Int) {
        val map = ByteBuffer.wrap(ByteArray(64*64) { index ->
            val center = index%64 in 24..40 && index/64 in 24..40
            (if (center) z else 0).toByte()
        })
        plane.update(map,64,64,t)
        assertEquals(0,map.position())
    }

    @Test fun centralMedianRejectsBackgroundAndLimitsSpeed() {
        advance(0,255)
        advance(100,255)
        assertEquals(.512f,plane.value,.0001f)
        for (i in 2..50) advance(100L*i,255)
        assertTrue(plane.value in .66f.. .68f)
        val before = plane.value
        advance(15_000,0)
        assertTrue(before-plane.value in .014f.. .015f)
        plane.reset()
        assertEquals(.5f,plane.value,0f)
    }

    @Test fun smallFluctuationsDoNotMoveThePlane() {
        for (i in 0..100) advance(100L*i,if(i%2==0) 124 else 131)
        assertEquals(.5f,plane.value,0f)
    }

    @Test fun sharpMapRetainsDepthBreakWithoutChangingOriginal() {
        val stabilizer = DepthStabilizer(16,16)
        val original = ByteBuffer.allocate(256)
        val both = ByteBuffer.allocate(512)
        stabilizer.update(FloatArray(256) { if (it%16<8) 0f else 1f },ByteArray(256),1,original)
        stabilizer.interleave(both)
        for (i in 0..255) assertEquals(original.get(i),both.get(2*i))
        assertEquals(0,both.get(15).toInt() and 255)
        assertEquals(255,both.get(17).toInt() and 255)
        assertTrue(original.get(7) != both.get(15))
    }
}
