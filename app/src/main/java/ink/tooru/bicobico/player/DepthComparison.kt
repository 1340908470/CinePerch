package ink.tooru.bicobico.player

import android.util.Log
import java.nio.ByteBuffer
import kotlin.math.abs

/** Debug-only paired probe at fixed grid points. No image data is written or logged. */
internal class DepthComparison(private val width: Int, private val height: Int) {
    private var previousEpoch = -1
    private val reference = FloatArray(1024)
    private val filtered = FloatArray(1024)
    private val brightness = IntArray(1024)
    private var oldDelta = 0.0
    private var newDelta = 0.0
    private var count = 0
    private var frames = 0
    fun record(source: FloatArray, luma: ByteArray, epoch: Int, map: ByteBuffer) {
        if (frames >= 40) return
        for (j in reference.indices) {
            val i = ((2*(j/32)+1)*height/64)*width+(2*(j%32)+1)*width/64
            val y = luma[i].toInt() and 255
            val old = reference[j]
            val d = source[i]-old
            val estimate = when {
                epoch != previousEpoch -> source[i]
                abs(d) < .012f -> old
                else -> old+(d*.52f).coerceIn(-.22f,.22f)
            }
            val current = (map.get(i).toInt() and 255)/255f
            if (epoch == previousEpoch && abs(y-brightness[j]) <= 9 && y in 15..240) {
                oldDelta += abs((estimate*255f+.5f).toInt()-(old*255f+.5f).toInt())/255.0
                newDelta += abs(current-filtered[j])
                count++
            }
            reference[j] = estimate
            filtered[j] = current
            brightness[j] = y
        }
        previousEpoch = epoch
        if (++frames == 40 && count > 0) {
            Log.i("CinePerch","Depth target variation samples=$count baseline=${oldDelta/count} filtered=${newDelta/count}")
        }
    }
}
