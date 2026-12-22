package ink.tooru.bicobico.player

import java.nio.ByteBuffer
import kotlin.math.abs

/** A robust central depth proxy, independent of eye tracking or content classification. */
internal class StereoPlane {
    private val bins = IntArray(256)
    private var last = -1L
    var value = .5f
        private set

    fun reset() {
        last = -1L
        value = .5f
    }

    fun update(map: ByteBuffer, w: Int, h: Int, now: Long) {
        bins.fill(0)
        var count = 0
        for (y in h/4 until h*3/4 step maxOf(1,h/64)) {
            for (x in w/4 until w*3/4 step maxOf(1,w/64)) {
                val weight = if (abs(x-w/2)<w/8 && abs(y-h/2)<h/8) 3 else 1
                bins[map.get(y*w+x).toInt() and 255] += weight
                count += weight
            }
        }
        var median = 0
        var left = count/2
        while (median < 255 && left >= bins[median]) left -= bins[median++]
        val target = (median/255f).coerceIn(.32f,.68f)
        // Ease into the new plane. No jumps after an inference stall or a seek.
        val dt = if (last < 0) 0f else (now-last).coerceIn(0L,120L).toFloat()
        last = now
        val delta = target-value
        if (abs(delta) > .018f) value += (delta*dt/500f).coerceIn(-dt*.00012f,dt*.00012f)
    }
}
