package ink.tooru.bicobico.player

import kotlin.math.abs

/** Times are stream PTS in microseconds. Grow the lead gradually to avoid codec drops on entry. */
internal class DetailTimeline {
    private var previous = Long.MIN_VALUE
    private var lead = 0L

    fun advance(position: Long, fps: Float, started: Boolean): Long {
        val step = position - previous
        if (previous == Long.MIN_VALUE || step !in 0..250_000L) lead = 0
        else if (started) {
            val target = (4_000_000f / fps.coerceIn(1f,120f)).toLong().coerceAtMost(200_000)
            lead += (target-lead).coerceIn(-step/3,step/3)
        }
        previous = position
        return lead
    }

    fun reset() { previous = Long.MIN_VALUE; lead = 0 }
}

/** The codec may release several frames before SurfaceTexture latches the newest one. */
internal class DetailStamps {
    data class Stamp(val releaseNs: Long, val pts: Long, val epoch: Int)
    private val stamps = ArrayDeque<Stamp>()
    @Synchronized fun add(releaseNs: Long, pts: Long, epoch: Int) {
        if (stamps.size == 24) stamps.removeFirst()
        stamps.addLast(Stamp(releaseNs,pts,epoch))
    }

    @Synchronized fun take(timestampNs: Long): Stamp? {
        if (stamps.isEmpty()) return null
        // Codec variants use either the scheduled release time or the buffer PTS.
        val match = stamps.indexOfFirst { it.releaseNs == timestampNs || it.pts*1000 == timestampNs }
        if (match >= 0) repeat(match) { stamps.removeFirst() }
        else while (stamps.size > 1 && abs(stamps[1].releaseNs-timestampNs) <
            abs(stamps.first().releaseNs-timestampNs)) stamps.removeFirst()
        return stamps.removeFirst()
    }
}

internal data class DepthBracket(val before: Int, val after: Int, val mix: Float)

internal fun depthBracket(pts: Long, times: LongArray, maxAge: Long): DepthBracket? {
    var a = -1
    var b = -1
    for (i in times.indices) {
        val t = times[i]
        if (t == Long.MIN_VALUE || abs(t-pts) > maxAge) continue
        if (t == pts) return DepthBracket(i,i,0f)
        if (t < pts && (a < 0 || t > times[a])) a = i
        if (t > pts && (b < 0 || t < times[b])) b = i
    }
    if (a < 0 && b < 0) return null
    if (a < 0 || b < 0) return DepthBracket(maxOf(a,b),maxOf(a,b),0f)
    return DepthBracket(a,b,(pts-times[a]).toFloat()/(times[b]-times[a]))
}
