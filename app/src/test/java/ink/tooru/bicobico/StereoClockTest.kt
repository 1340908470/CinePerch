package ink.tooru.bicobico.player

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class StereoClockTest {
    @Test fun slowInferenceDoesNotPumpTheEyes() {
        val c = StereoClock()
        var prior = 0f
        var next = 600L
        for (now in 0L..15000L step 40L) {
            if (now >= next) {
                c.received(now)
                next += if (now % 3L == 0L) 480 else 300
            }
            c.advance(now*1000000,now)
            assertTrue(abs(prior-c.gain) <= .101f)
            if (now >= 1200) assertEquals(1f,c.gain,0f)
            prior = c.gain
        }
    }

    @Test fun displayUsesFrameTimestampsEvenWhenCallbacksAreBunched() {
        val c = StereoClock()
        c.received(0)
        c.advance(1000000000L,0)
        c.advance(1040000000L,70)
        val expected = c.mix
        c.advance(1080000000L,75)
        assertEquals(expected,c.mix,.00001f)
        c.advance(950000000L,110)
        assertTrue(c.mix in .01f..0.5f)
    }

    @Test fun missedResultsFadeAndRecoverGradually() {
        val c = StereoClock()
        c.received(0)
        c.settle()
        var before = 1f
        for (now in 0L..3000L step 50L) {
            if (now == 2200L) c.received(now)
            c.advance(now*1000000L,now)
            assertTrue(abs(before-c.gain) < .126f)
            if (now <= 1200L || now >= 2800L) assertEquals(1f,c.gain,0f)
            if (now in 1850L..2150L) assertEquals(0f,c.gain,0f)
            before = c.gain
        }
    }

    @Test fun seekDropsOldDepthAndDoesNotReuseTheLastFrameTimestamp() {
        val c = StereoClock()
        c.received(0)
        c.settle()
        c.advance(7000000000L,500L)
        c.reset()
        c.advance(500000L,10000L)
        assertEquals(0f,c.gain,0f)
        assertEquals(0f,c.mix,0f)
        c.received(10010)
        c.advance(21000000L,10020L)
        assertTrue(c.gain in 0.0001f..0.05f)
    }

    @Test fun localWarpLimitIsTimeBasedAndBoundedAfterLongGaps() {
        val c = StereoClock()
        c.received(0)
        c.advance(0L,0)
        c.advance(40000000L,40)
        val step = c.maxStep
        assertTrue(step * 1440f * .021f < 1f)
        c.advance(60000000L,60)
        assertEquals(step/2,c.maxStep,.00001f)
        c.advance(3600000000L,3600)
        assertTrue(c.maxStep < .04f)
        c.reset()
        assertEquals(0f,c.maxStep,0f)
    }

    @Test fun earlyEstimateDoesNotSnapToThePreviousTarget() {
        val c = StereoClock()
        c.received(0)
        c.advance(0,0)
        var displayed = .5f
        displayed += (.9f-displayed)*c.mix
        c.received(30)
        c.advance(30000000L,30)
        val next = displayed + (.2f-displayed)*c.mix
        assertTrue(next in .2f..displayed)
        assertTrue(abs(next-displayed) < .12f)
    }
}
