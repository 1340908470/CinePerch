package ink.tooru.bicobico.player

import kotlin.math.exp

internal fun depthBlend(elapsedMs: Long, durationMs: Long): Float {
    val t = (elapsedMs.toFloat() / durationMs.coerceAtLeast(1)).coerceIn(0f,1f)
    return t*t*(3f - 2f*t)
}

/** Presentation runs at video cadence. A completed estimate changes the target only.
 * All times except the decoder timestamp are monotonic uptime milliseconds.
 */
internal class StereoClock {
    private var lastTimestamp = 0L
    private var lastWall = -1L
    private var lastResult = -1L
    private var period = 250L
    private var envelope = 0L
    var mix = 0f
        private set
    var maxStep = 0f
        private set
    var gain = 0f
        private set

    fun reset() {
        lastTimestamp = 0L
        lastWall = -1L
        lastResult = -1L
        period = 250L
        envelope = 0L
        gain = 0f
        mix = 0f
        maxStep = 0f
    }

    fun settle() {
        envelope = 600L
        gain = 1f
    }

    fun received(now: Long) {
        if (lastResult >= 0L) {
            val interval = (now-lastResult).coerceIn(50L,750L)
            period = (3*period+interval)/4
        }
        lastResult = now
    }

    fun advance(timestampNs: Long, now: Long) {
        val ptsMs = (timestampNs-lastTimestamp)/1_000_000L
        val delta = when {
            lastWall < 0 -> 16L
            lastTimestamp > 0 && ptsMs in 1..120 -> ptsMs
            else -> now-lastWall
        }.coerceIn(0L,50L)
        lastTimestamp = timestampNs
        lastWall = now
        if (lastResult < 0) return
        // Take one step from the *displayed* map, even when estimates arrive irregularly.
        val tau = (period * .45).coerceIn(75.0,190.0)
        mix = (1.0-exp(-delta/tau)).toFloat()
        // At level 3 (0.010) and 1440 px per eye, cap the base warp at ~0.43 px per 40 ms.
        maxStep = delta * .00075f
        // Missing a single inference must never pulse the stereo separation.
        val stalled = now-lastResult > maxOf(1200L,period*4)
        envelope = (envelope + if (stalled) -delta else delta).coerceIn(0L,600L)
        gain = depthBlend(envelope,600L)
    }
}
