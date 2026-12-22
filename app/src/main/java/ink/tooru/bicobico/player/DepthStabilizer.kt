package ink.tooru.bicobico.player

import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Monocular estimates have a frame-dependent offset and scale. Match both against
 * patches that still depict the same background before changing individual pixels.
 */
internal class DepthStabilizer(private val side: Int = SIDE, private val height: Int = side) {
    private val output = ByteArray(side*height)
    private val slopeScale = minOf(1f,SIDE.toFloat()/side)
    private val previous = ByteArray(side*height)
    private val tileCount = side*height/64
    private val history = FloatArray(side*height)
    private val upper = FloatArray(side)
    private val lower = FloatArray(side)
    private val slopes = FloatArray(side)
    private var epoch = -1

    // Pair the smooth reference warp with the sharp depth breaks needed for occlusion filling.
    fun interleave(map: ByteBuffer) {
        map.clear()
        for (i in history.indices) {
            map.put(output[i])
            map.put((history[i]*255f+.5f).toInt().coerceIn(0,255).toByte())
        }
        map.flip()
    }

    private fun sceneChanged(luma: ByteArray): Boolean {
        var sum = 0
        var changed = 0
        for (y in 0 until height step 8) for (x in 0 until side step 8) {
            val i = y*side+x
            val delta = abs((luma[i].toInt() and 255)-(previous[i].toInt() and 255))
            sum += delta
            if (delta > 28) changed++
        }
        return changed*2 > tileCount && sum > 45*tileCount
    }

    fun update(target: FloatArray, luma: ByteArray, sampleEpoch: Int, map: ByteBuffer, detail: Boolean = false) {
        // Blending the old shot into either anchor would defeat the GPU cut mask.
        if (epoch != sampleEpoch || (detail && sceneChanged(luma))) {
            target.copyInto(history)
            epoch = sampleEpoch
        } else {
            var n = 0
            var sx = 0.0
            var sy = 0.0
            var xx = 0.0
            var yy = 0.0
            var xy = 0.0
            for (row in 0 until height step 8) for (col in 0 until side step 8) {
                val base = row*side+col
                var change = 0
                for (dy in 0..6 step 2) for (dx in 0..6 step 2) {
                    val i = base + dy*side + dx
                    change += abs((luma[i].toInt() and 255)-(previous[i].toInt() and 255))
                }
                val quiet = change <= 16*9
                if (!quiet) continue
                val center = base+4*side+4
                val x = target[center].toDouble()
                val y = history[center].toDouble()
                // Moving occlusions and letterbox bars must not determine the fit.
                if (abs(x-y) > .28 || x !in .025..0.975 || y !in .025..0.975) continue
                n++
                sx += x; sy += y
                xx += x*x; yy += y*y; xy += x*y
            }
            val variance = n*xx-sx*sx
            val priorVariance = n*yy-sy*sy
            val cov = n*xy-sx*sy
            var scale = 1f
            var offset = 0f
            if (n >= maxOf(4,tileCount/6) && variance > .003*n*n && priorVariance > .003*n*n &&
                cov > .87*sqrt(variance*priorVariance)) {
                scale = sqrt(priorVariance/variance).coerceIn(.75,1.33).toFloat()
                offset = ((sy-sx*scale)/n).coerceIn(-.18,.18).toFloat()
            }
            // Use a continuous per-pixel response so tile boundaries do not imprint on the warp.
            for (i in history.indices) {
                val error = (target[i]*scale+offset).coerceIn(0f,1f)-history[i]
                val change = abs((luma[i].toInt() and 255)-(previous[i].toInt() and 255))
                val motion = maxOf((change-5)/28f,(abs(error)-.08f)*6f).coerceIn(0f,1f)
                val deadband = .028f - motion*.019f
                val response = .16f + motion*.42f
                if (abs(error) > deadband) history[i] += (error*response).coerceIn(-.22f,.22f)
            }
        }
        luma.copyInto(previous)
        map.clear()
        // Horizontal disparity gradients cause local magnification. The midpoint of
        // two slope-limited envelopes preserves planes and softens only steep edges.
        for (base in history.indices step side) {
            // Allow a narrower disparity transition only where the video and the
            // stabilized depth agree on a contour. Both eyes use this same map.
            for (x in 1 until side) {
                val left = base + maxOf(0, x - 4)
                val right = base + minOf(side - 1, x + 3)
                val contrast = abs((luma[left].toInt() and 255) - (luma[right].toInt() and 255))
                val edge = ((contrast - 12) / 64f).coerceIn(0f, 1f)
                val depthEdge = ((abs(history[right] - history[left]) - .08f) / .24f).coerceIn(0f, 1f)
                slopes[x] = (.024f + .036f * edge * depthEdge) * slopeScale
            }
            upper[0] = history[base]
            lower[0] = history[base]
            for (x in 1 until side) {
                val slope = slopes[x]
                val z = history[base+x]
                upper[x] = maxOf(z,upper[x-1]-slope)
                lower[x] = minOf(z,lower[x-1]+slope)
            }
            for (x in side-2 downTo 0) {
                val slope = slopes[x+1]
                upper[x] = maxOf(upper[x],upper[x+1]-slope)
                lower[x] = minOf(lower[x],lower[x+1]+slope)
            }
            for (x in 0 until side) output[base+x] = (127.5f*(upper[x]+lower[x])+.5f).toInt().toByte()
        }
        map.put(output)
        map.flip()
    }
}
