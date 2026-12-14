package ink.tooru.bicobico.content

import ink.tooru.bicobico.data.Bullet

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

internal data class VideoTime(val range: IntRange, val millis: Long)

internal const val OVERLAY_LENGTH = 90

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
