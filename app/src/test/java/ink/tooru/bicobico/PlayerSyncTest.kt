package ink.tooru.bicobico.data

import ink.tooru.bicobico.content.currentBullet
import ink.tooru.bicobico.content.WheelPullGate
import ink.tooru.bicobico.player.depthBlend
import ink.tooru.bicobico.player.normalizeDepth
import ink.tooru.bicobico.player.stereoDisparity
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class PlayerSyncTest {
    @Test fun timelineFollowsTimeAndReverseSeeksAcrossTies() {
        val bullets = listOf(Bullet(50,"a"),Bullet(100,"b"),Bullet(100,"c"),Bullet(900,"d"))
        assertEquals(-1,currentBullet(emptyList(),100))
        assertEquals(-1,currentBullet(bullets,49))
        assertEquals(0,currentBullet(bullets,50))
        assertEquals(2,currentBullet(bullets,100))
        assertEquals(2,currentBullet(bullets,899))
        assertEquals(3,currentBullet(bullets,1000))
        assertEquals(0,currentBullet(bullets,83))
    }

    @Test fun stereoLevelsAreDistinctAndEyeSwapReversesOnlyTheDirection() {
        val values = listOf(.25f,.45f,.75f)
        val separation = values.map { stereoDisparity(it,false) }
        assertEquals(listOf(.004f,.007f,.010f),separation)
        values.forEach { assertEquals(-stereoDisparity(it,false),stereoDisparity(it,true),0f) }
        assertEquals(0f,stereoDisparity(0f,false),0f)
    }

    @Test fun isolatedExtremesDoNotFlattenTheEntireFrame() {
        val values = FloatArray(1024) { 30f + (it % 100) * .1f }
        values[0] = 0f
        values[1] = 100f
        values[2] = Float.NaN
        val history = FloatArray(values.size)
        val bytes = ByteBuffer.allocate(values.size)
        normalizeDepth(values,history,false,bytes)
        assertTrue(history[90]-history[10] > .7f)
        assertEquals(.5f,history[2],.001f)
        assertTrue(history.all { it in 0f..1f })
    }

    @Test fun wheelGestureMustStartAtTop() {
        val gate = WheelPullGate()
        assertFalse(gate.start(0,false,true))
        assertFalse(gate.start(30,true,true))
        assertFalse(gate.start(75,true,true))
        assertTrue(gate.start(270,true,true))
        assertFalse(gate.start(305,false,false))
        assertFalse(gate.start(350,true,true))
        gate.reset()
        assertTrue(gate.start(355,true,true))
    }

    @Test fun presentationInterpolatesBetweenDepthMapsWithoutOvershoot() {
        val samples = (-1L..11L).map { depthBlend(it*10,100) }
        assertEquals(0f,samples.first(),0f)
        assertEquals(1f,samples.last(),0f)
        assertEquals(.5f,depthBlend(50,100),.0001f)
        assertTrue(samples.zipWithNext().all { (a,b) -> b >= a && b-a <= .15f })
    }

    @Test fun smallDepthNoiseIsStableAndLargeChangesAreLimited() {
        val history = floatArrayOf(0f,.5f,.05f,1f)
        normalizeDepth(floatArrayOf(0f,.509f,.95f,1f),history,true,ByteBuffer.allocate(4))
        assertEquals(.5f,history[1],.001f)
        assertEquals(.27f,history[2],.001f)
    }
}
