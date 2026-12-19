package ink.tooru.bicobico.content

import ink.tooru.bicobico.data.VideoMark

internal val VideoMark.jumpTime get() = if (skippable) end else start

internal data class TimelineCaption(val mark: VideoMark, val tick: Float, val width: Float, val stamp: String)

internal data class PlacedCaption(val item: TimelineCaption, val level: Int) {
    val stemHeight get() = (level + 1) * 35f
    val left get() = item.tick + 7f
    val right get() = left + item.width
    fun crosses(x: Float) = x > left - 3f && x < right + 3f
}

// Use only the stems, so changing a title's width cannot stretch the peaks.
internal fun stemRidge(placements: List<PlacedCaption>, inset: Float, width: Int): FloatArray {
    val heights = FloatArray(width + 1)
    for (spot in placements) {
        val center = spot.item.tick - inset
        val peak = spot.stemHeight + 14f
        val radius = 64f + peak * .55f
        val start = (center - radius).toInt().coerceAtLeast(0)
        val end = (center + radius).toInt().coerceAtMost(width)
        for (x in start..end) {
            val t = (kotlin.math.abs(x - center) / radius).coerceAtMost(1f)
            heights[x] = maxOf(heights[x],peak * (1f - t*t*(3f - 2f*t)))
        }
    }
    return heights
}

private data class LabelPlan(val items: List<PlacedCaption>, val cost: Int, val top: Int)

// All offsets are in dp. Keep a few competing layouts so later captions can
// displace earlier ones. The tick stays fixed and text always sits on its right.
internal fun arrangeCaptions(captions: List<TimelineCaption>): List<PlacedCaption> {
    var search = listOf(LabelPlan(emptyList(), 0, -1))
    for ((index, item) in captions.withIndex()) {
        val options = ArrayList<LabelPlan>()
        for (state in search) {
            val previous = state.items.lastOrNull()?.level
            val before = state.items.getOrNull(index - 2)?.level
            val desired = if (previous == null || previous > 0) 0 else 1
            val candidates = if (captions.size > 40) {
                // For very dense timelines use the lowest free row instead of branching.
                val busy = state.items.filter { it.right + 8f > item.tick + 7f }.mapTo(hashSetOf()) { it.level }
                val free = (0..state.top + 1).first { it !in busy }
                val row = if (desired !in busy) desired else free
                row..row
            } else 0..maxOf(4, state.top + 1)
            for (level in candidates) {
                val pos = PlacedCaption(item, level)
                val overlaps = state.items.any { it.level == level && it.right + 8f > pos.left }
                if (overlaps) continue
                val highest = maxOf(level, state.top)
                var cost = state.cost + (highest - state.top) * 95
                if (level != desired) cost += if (index == 0) 140 * level else 10
                if (level > 1) cost += 55 * (level - 1) * (level - 1)
                if (previous == level) cost += 110
                if (previous != null && before != null && (level - previous) * (previous - before) > 0) cost += 145
                cost += 39 * state.items.count { level >= it.level && it.crosses(item.tick) }
                options += LabelPlan(state.items + pos, cost, highest)
            }
        }
        search = options.sortedBy { it.cost }.take(96)
    }
    return search.first().items
}
