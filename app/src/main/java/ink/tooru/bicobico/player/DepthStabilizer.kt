package ink.tooru.bicobico.player

import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Monocular estimates have a frame-dependent offset and scale. Match both against
 * patches that still depict the same background before changing individual pixels.
 */
internal class DepthStabilizer(private val side: Int = SIDE) {
    private val previous = ByteArray(side*side)
    private val tileCount = side*side/64
    private val history = FloatArray(side*side)
    private val upper = FloatArray(side)
    private val lower = FloatArray(side)
    private var epoch = -1

    fun update(target: FloatArray, luma: ByteArray, sampleEpoch: Int, map: ByteBuffer) {
        if (epoch != sampleEpoch) {
            target.copyInto(history)
            epoch = sampleEpoch
        } else {
            var n = 0
            var sx = 0.0
            var sy = 0.0
            var xx = 0.0
            var yy = 0.0
            var xy = 0.0
            for (row in 0 until side step 8) for (col in 0 until side step 8) {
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
        val slope = .024f
        for (base in history.indices step side) {
            upper[0] = history[base]
            lower[0] = history[base]
            for (x in 1 until side) {
                val z = history[base+x]
                upper[x] = maxOf(z,upper[x-1]-slope)
                lower[x] = minOf(z,lower[x-1]+slope)
            }
            for (x in side-2 downTo 0) {
                upper[x] = maxOf(upper[x],upper[x+1]-slope)
                lower[x] = minOf(lower[x],lower[x+1]+slope)
            }
            for (x in 0 until side) map.put((127.5f*(upper[x]+lower[x])+.5f).toInt().toByte())
        }
        map.flip()
    }
}
