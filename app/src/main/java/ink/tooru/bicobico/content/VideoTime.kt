package ink.tooru.bicobico.content

import ink.tooru.bicobico.data.Bullet

// Keep a message on one plane for its entire lifetime, even on a single visible row.
internal val bulletDepthsDp = listOf(12,36,60)
internal fun bulletPlane(rowKey: Long, spatial: Boolean, linked: Boolean = false): Int = when {
    !spatial -> 0
    // Gaze is depth-tested even when the canvas can resolve a tap behind another plane.
    linked -> bulletDepthsDp.lastIndex
    else -> ((rowKey and 0xffffffffL) % bulletDepthsDp.size).toInt()
}

// Relative motion is linear. The narrowest gap occurs at entry or when the leader exits.
private fun laneFits(width: Float, gap: Float, travel: Int, previousWidth: Float,
                      nextWidth: Float, headStart: Long): Boolean {
    val longest = maxOf(previousWidth,nextWidth)
    return headStart * (width + longest) >= travel * (longest + gap)
}

internal fun bulletLane(b: Bullet, measured: Float, width: Float, gap: Float, travel: Int,
                        previous: Array<Bullet?>, laneWidths: FloatArray): Int {
    val lanes = previous.size
    val start = ((b.rowKey and 0xffffffffL) % lanes).toInt()
    for (offset in 0 until lanes) {
        val candidate = (start + offset) % lanes
        val leader = previous[candidate]
        if (leader == null || laneFits(width,gap,travel,laneWidths[candidate],
                measured,b.ms - leader.ms)) return candidate
    }
    return -1
}

internal class BulletClock(position: Long, private var lastFrame: Long) {
    private var sample = position
    private var sampledAt = lastFrame
    private var exact = position.toDouble()

    fun advance(frame: Long, sync: Long, speed: Float): Long {
        if (sync != sample) {
            sample = sync
            sampledAt = frame
        }
        val step = (frame - lastFrame).coerceAtLeast(0) * speed.toDouble()
        lastFrame = frame
        // Ease out polling jitter, but stop extrapolating if playback stalls.
        val target = sample + (frame - sampledAt).coerceIn(0,600) * speed.toDouble()
        val error = target - (exact + step)
        // Player position arrives in coarse polling steps. Apply a bounded correction
        // over a few frames so a late sample does not create a visible catch-up pause.
        // Keep the regular frame cadence intact. Poll corrections are deliberately
        // tiny so a late position sample cannot turn into a visible hitch.
        val correction = (error * .12).coerceIn(-step * .1, step * .1)
        exact = when {
            error > 600 -> target
            frame - sampledAt > 600 || target < exact - 120 -> maxOf(exact,target)
            else -> exact + step + correction
        }
        return exact.toLong()
    }
}

// The clock can jump in either direction on seek. Skip expired items (including
// ties) and leave the frame loop unmounted until the next visible bullet.
internal fun firstVisibleBullet(data: List<Bullet>, now: Long, travel: Int): Int {
    var low = 0
    var high = data.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (data[mid].ms <= now - travel) low = mid + 1 else high = mid
    }
    return if (low < data.size && data[low].ms <= now) low else -1
}

// Between entries and exits only the graphics layers need to move.
internal fun nextBulletChange(data: List<Bullet>, first: Int, now: Long, travel: Int): Long {
    if (first < 0) return now
    val exit = data[first].ms + travel
    for (i in first until minOf(data.size, first + 200)) {
        if (data[i].ms > now) return minOf(exit,data[i].ms)
    }
    return exit
}

internal data class VideoTime(val range: IntRange, val millis: Long)

internal const val OVERLAY_LENGTH = 90

internal data class OverlayItem(val range: IntRange, val image: String? = null, val time: VideoTime? = null)

internal fun overlayItems(bullet: Bullet, duration: Long): List<OverlayItem> {
    val times = overlayTimes(bullet.text,duration)
    if (bullet.emotes.isEmpty()) return times.map { OverlayItem(it.range,time = it) }
    val text = bullet.text.take(OVERLAY_LENGTH)
    val items = mutableListOf<OverlayItem>()
    val tokens = bullet.emotes.keys.filter(String::isNotEmpty).sortedByDescending { it.length }
    var start = 0
    while (start < text.length) {
        val token = tokens.firstOrNull { text.startsWith(it,start) }
        if (token == null) { start++; continue }
        items += OverlayItem(start until start + token.length, image = bullet.emotes.getValue(token))
        start += token.length
    }
    times.forEach { time ->
        if (items.none { it.range.first <= time.range.last && it.range.last >= time.range.first })
            items += OverlayItem(time.range,time = time)
    }
    return items.sortedBy { it.range.first }
}

// Parse before clipping so a truncated hour code cannot turn into a minute link.
internal fun overlayTimes(text: String, durationMs: Long): List<VideoTime> =
    if (':' !in text && '：' !in text) emptyList()
    else videoTimes(text,durationMs).filter { it.range.last < OVERLAY_LENGTH }

// Keep the whole numeric token together. In particular, don't salvage 12:34
// from a malformed 1:12:34, or reject the label separator in “开场：12:34”.
private val videoTime = Regex("""(?<![0-9A-Za-z_])(?<![0-9:：][:：])(?<![0-9]\.)(?:([0-9]{2})[:：])?([0-5][0-9])[:：]([0-5][0-9])(?![0-9A-Za-z_]|[:：][0-9:：]|\.[0-9])""")

internal fun videoTimes(text: String, durationMs: Long): List<VideoTime> {
    if (durationMs <= 0) return emptyList()
    return videoTime.findAll(text).mapNotNull { match ->
        val (hours, minutes, seconds) = match.destructured
        val millis = ((hours.toLongOrNull() ?: 0) * 3600 + minutes.toLong() * 60 + seconds.toLong()) * 1000
        if (millis <= durationMs) VideoTime(match.range,millis) else null
    }.toList()
}
