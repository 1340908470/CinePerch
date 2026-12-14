package ink.tooru.bicobico.content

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
