package ink.tooru.bicobico.player

import android.os.SystemClock
import android.util.Log

/** Short startup diagnostic for debug builds. Contains timing only, never pixels or video identifiers. */
internal class StereoStats {
    private var frames = 0
    private var last = 0L
    private val intervals = LongArray(120)
    private val draw = LongArray(120)
    private val read = LongArray(120)
    private var samples = 0
    private var lag = 0L
    private var min = 1f
    private var max = 0f
    private var largestStep = 0f
    private var prior = 0f

    fun sampled(ms: Long) {
        if (samples < read.size) read[samples++] = ms
    }
    fun uploaded(ms: Long) { lag = maxOf(lag,ms) }

    fun frame(start: Long, gain: Float) {
        if (frames >= 360) return
        val now = SystemClock.uptimeMillis()
        val i = frames++ % intervals.size
        intervals[i] = if (last == 0L) 0L else now-last
        draw[i] = now-start
        last = now
        min = minOf(min,gain)
        max = maxOf(max,gain)
        largestStep = maxOf(largestStep,kotlin.math.abs(gain-prior))
        prior = gain
        if (i == intervals.lastIndex) {
            intervals.sort()
            draw.sort()
            Log.i("CinePerch","Stereo timing frames=$frames gapP50/95=${intervals[60]}/${intervals[113]}ms " +
                "workP95=${draw[113]}ms samples=$samples readMax=${read.maxOrNull()}ms lagMax=${lag}ms " +
                "gain=$min..$max step=$largestStep")
            samples = 0
            read.fill(0)
            lag = 0
            min = 1f
            max = 0f
            largestStep = 0f
        }
    }
}
