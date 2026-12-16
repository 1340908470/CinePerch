package ink.tooru.bicobico.content

import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.MarkTrack
import ink.tooru.bicobico.player.targetStarts

// All geometry is in dp, relative to the bottom-anchored augment.
internal const val CAPSULE_HEIGHT = 44
internal const val ROW_PITCH = 48
internal const val ROW_HEIGHT = 42
internal const val RAIL_INSET = 16
internal const val SOURCE_WIDTH = 72
internal const val COLLAPSE_DELAY = 420L

internal fun timelineHeight(rows: Int, open: Boolean) = CAPSULE_HEIGHT + if (open) rows * ROW_PITCH else 0
internal fun hoverClipTop(heightPx: Int, capsulePx: Int, open: Boolean) =
    if (open) 0 else (heightPx - capsulePx).coerceAtLeast(0)
internal fun miniTrackBottom(index: Int) = 21 + index * 5
internal fun miniTrackInset(index: Int) = index * 2

internal data class MarkTarget(val mark: VideoMark, val left: Float, val width: Float)

internal fun MarkTrack.targets(width: Float,duration: Long): List<MarkTarget> {
    val chapters = source == MarkSource.UP
    val starts = targetStarts(marks,width,duration,if (chapters) 22f else 44f)
    return marks.mapIndexed { index,mark ->
        val left = starts[index]
        val next = starts.getOrNull(index+1) ?: width
        val size = if (chapters) (width*mark.end/duration-left).coerceAtLeast(22f) else 44f
        MarkTarget(mark,left,size.coerceAtMost(next-left))
    }
}

// Only called for system-confirmed pinches delivered through the spatial hover clip.
// Reuse the actual layout, including adjustments for tiny and adjacent segments.
internal fun pinchTarget(rows: List<List<MarkTarget>>, x: Float, y: Float): VideoMark? {
    if (!x.isFinite() || !y.isFinite()) return null
    val rowTop = y - (CAPSULE_HEIGHT - ROW_HEIGHT)
    if (rowTop < 0 || x < 0 || rowTop % ROW_PITCH >= ROW_HEIGHT) return null
    val index = rows.lastIndex - (rowTop / ROW_PITCH).toInt()
    return rows.getOrNull(index)?.firstOrNull { x >= it.left && x < it.left + it.width }
        ?.mark?.takeUnless { it.kind == MarkKind.FULL }
}

internal val VideoMark.chapterLabel get() = if (kind == MarkKind.POINT) "◆ $title" else title

internal fun VideoMark.description(backup: Boolean): String {
    if (kind == MarkKind.FULL) return "空降助手 · $title"
    val label = if (source == MarkSource.UP) "${kind.label} · $title" else title
    val time = timeLabel(start/1000)
    val target = timeLabel(end/1000)
    val range = if (kind == MarkKind.HIGHLIGHT) time else "$time – $target"
    val suffix = if (backup) " · 备用" else ""
    return "${source.label} · $label$suffix    $range    " + if (skippable) "跳至结束 $target" else "定位 $time"
}
