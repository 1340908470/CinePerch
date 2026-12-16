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
internal fun acceptsHover(y: Float, height: Int, capsule: Int, expanded: Boolean): Boolean =
    y >= hoverClipTop(height,capsule,expanded) && y < height

internal fun miniTrackBottom(index: Int) = 16 + index * 3
internal fun miniTrackInset(index: Int) = index * 2

internal data class MarkTarget(
    val mark: VideoMark, val left: Float, val width: Float,
    val stripLeft: Float, val stripWidth: Float, val labelLeft: Float?, val labelWidth: Float
) {
    val name get() = if (mark.kind == MarkKind.FULL) "全片" else mark.title
    fun hitsButton(x: Float) = x >= left && x < left + width
    fun hitsDetail(x: Float) = (labelLeft != null && x >= labelLeft && x < labelLeft + labelWidth) ||
        (mark.skippable && x >= stripLeft && x < stripLeft + stripWidth)
}

internal fun MarkTrack.targets(width: Float,duration: Long): List<MarkTarget> {
    val chapters = source == MarkSource.UP
    val starts = targetStarts(marks,width,duration,if (chapters) 22f else 44f)
    return marks.mapIndexed { index,mark ->
        val left = starts[index]
        val next = starts.getOrNull(index+1) ?: width
        val size = if (chapters) (width*mark.end/duration-left).coerceAtLeast(22f) else 44f
        val button = size.coerceAtMost(next-left)
        val stripLeft = width*mark.start/duration
        val stripWidth = (width*(mark.end-mark.start)/duration).coerceAtLeast(3f)
        val labelWidth = ((if (mark.kind == MarkKind.FULL) 2 else mark.title.length)*15f + 20f).coerceAtLeast(52f)
        val previous = if (index == 0) 0f else minOf(starts[index-1]+44f,left)
        val before = if (mark.skippable) minOf(left,stripLeft) else left
        val labelLeft = when {
            chapters -> null
            before - previous >= labelWidth -> before - labelWidth
            next - left - button >= labelWidth * (if (index == marks.lastIndex) 1 else 2) -> left + button
            else -> null
        }
        MarkTarget(mark,left,button,stripLeft,stripWidth,labelLeft,labelWidth)
    }
}

// The same row and button bounds serve a moving controller and a confirmed pinch.
// A label or the colored interval can show details but never extends the skip button.
private fun targetAt(rows: List<List<MarkTarget>>, x: Float, y: Float, inspect: Boolean): VideoMark? {
    if (!x.isFinite() || !y.isFinite()) return null
    val rowTop = y - (CAPSULE_HEIGHT - ROW_HEIGHT)
    if (rowTop < 0 || x < 0 || rowTop % ROW_PITCH >= ROW_HEIGHT) return null
    val index = rows.lastIndex - (rowTop / ROW_PITCH).toInt()
    val row = rows.getOrNull(index) ?: return null
    val button = row.firstOrNull { it.hitsButton(x) }?.mark
    if (!inspect) return button?.takeUnless { it.kind == MarkKind.FULL }
    return button ?: row.lastOrNull { it.hitsDetail(x) }?.mark
}

internal fun pinchTarget(rows: List<List<MarkTarget>>, x: Float, y: Float) = targetAt(rows,x,y,false)
internal fun inspectedTarget(rows: List<List<MarkTarget>>, x: Float, y: Float) = targetAt(rows,x,y,true)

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
