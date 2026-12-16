package ink.tooru.bicobico.player

import ink.tooru.bicobico.data.MarkKind
import ink.tooru.bicobico.data.MarkSource
import ink.tooru.bicobico.data.VideoMark

internal enum class TopBarMode(val label: String) {
    ALWAYS("常驻"), AUTO("自动"), OFF("关闭");

    fun visible(hasLabels: Boolean) = this == ALWAYS || this == AUTO && hasLabels

    companion object {
        // The former CONTROLS setting and new installations both use AUTO.
        fun restore(saved: String?) = entries.find { it.name == saved } ?: AUTO
    }
}

internal enum class SkipMode(val label: String) {
    NONE("不做处理"), AUTO("自动跳过"), REMIND("提醒跳过")
}

internal data class SkipPolicy(
    val enabled: Boolean = false,
    val mode: SkipMode = SkipMode.NONE,
    val early: Boolean = true,
    val seconds: Int = 5
) {
    val handlesSkips get() = enabled && mode != SkipMode.NONE
    val auto get() = mode == SkipMode.AUTO
    val leadMs get() = if (early && mode != SkipMode.NONE) seconds * 1000L else 0L
}

internal data class TimelineOptions(
    val chapters: Boolean = true,
    val top: TopBarMode = TopBarMode.AUTO,
    val official: SkipPolicy = SkipPolicy(enabled = true,mode = SkipMode.AUTO),
    val community: SkipPolicy = SkipPolicy(),
    val preferCommunity: Boolean = false,
    val categories: Set<MarkKind> = MarkKind.entries.filter { it.category.isNotEmpty() }.toSet()
) {
    fun policy(mark: VideoMark) = if (mark.source == MarkSource.OFFICIAL) official else community
    val showSourcePreference get() = community.handlesSkips && official.handlesSkips && categories.any { it.credits }
}

internal data class MarkTrack(val source: MarkSource, val marks: List<VideoMark>)

// Pack only the hit areas. The painted time intervals remain in media coordinates.
internal fun targetStarts(marks: List<VideoMark>,width: Float,duration: Long,minimum: Float): List<Float> {
    if (marks.isEmpty()) return emptyList()
    val size = minOf(minimum,width/marks.size)
    var left = 0f
    return marks.mapIndexed { i,mark ->
        val raw = if (mark.source == MarkSource.UP) width*mark.start/duration else width*mark.end/duration - size/2
        val limit = width - size*(marks.size-i)
        val result = maxOf(left,raw).coerceAtMost(limit.coerceAtLeast(0f))
        left = result + size
        result
    }
}

internal class VideoTimeline(raw: List<VideoMark>, val options: TimelineOptions, duration: Long,
                             private val waitingForCommunity: Boolean = false) {
    private val visible = raw.mapNotNull { mark ->
        val enabled = when (mark.source) {
            MarkSource.UP -> options.chapters
            MarkSource.OFFICIAL -> options.official.enabled
            MarkSource.COMMUNITY -> options.community.enabled &&
                (mark.kind == MarkKind.FULL || mark.kind in options.categories)
        }
        if (!enabled || mark.start >= duration) return@mapNotNull null
        val end = minOf(mark.end,duration)
        if (mark.skippable && (end <= mark.start || mark.start == 0L && end == duration)) return@mapNotNull null
        mark.copy(end = end)
    }.distinct().sortedBy { it.start }
    val tracks = MarkSource.entries.mapNotNull { source ->
        visible.filter { it.source == source }.takeIf { it.isNotEmpty() }?.let {
            MarkTrack(source,if (source == MarkSource.UP) it else it.sortedBy { mark -> mark.end })
        }
    }
    val chapters = visible.filter { it.source == MarkSource.UP }
    val showChapterTab = chapters.isNotEmpty()
    // Full-video tags have no timestamp to draw on the top bar.
    val labelMarks = visible.filter { it.kind != MarkKind.FULL }
    val showTopBar = options.top.visible(labelMarks.isNotEmpty())
    private val preferred = when {
        options.showSourcePreference && options.preferCommunity -> MarkSource.COMMUNITY
        options.official.handlesSkips -> MarkSource.OFFICIAL
        options.community.handlesSkips -> MarkSource.COMMUNITY
        else -> null
    }

    // Hold only conflicting official decisions until the independent, bounded lookup resolves.
    private fun awaiting(mark: VideoMark) = waitingForCommunity && preferred == MarkSource.COMMUNITY &&
        mark.source == MarkSource.OFFICIAL && mark.kind in options.categories
    fun dim(mark: VideoMark) = mark.kind.credits && preferred != null && mark.source != preferred &&
        visible.any { it.kind == mark.kind && it.source == preferred }
    val active = visible.filter {
        it.skippable && options.policy(it).handlesSkips && !dim(it) && !awaiting(it)
    }.distinctBy { it.group }
}

// OP and ED each have one identity across sources. Separate ads remain individually cancellable.
private data class Group(val kind: MarkKind, val start: Long)
private val VideoMark.group get() = Group(kind,if (kind.credits) 0 else start)

internal data class SkipPrompt(val mark: VideoMark, val automatic: Boolean, val seconds: Long)
internal data class SkipReceipt(val mark: VideoMark, val from: Long) {
    val skippedMs get() = mark.end - from
    val secondsLabel: String get() {
        val tenths = (skippedMs + 50L) / 100L
        return if (tenths % 10 == 0L) (tenths / 10).toString() else "${tenths/10}.${tenths%10}"
    }
}

// One instance per video part, retained over player/quality changes. No wall-clock countdown.
internal class SkipControl {
    private val blocked = mutableSetOf<Group>()
    private val skipped = mutableSetOf<Group>()

    fun cancel(mark: VideoMark) { blocked += mark.group }

    fun userSeek(timeline: VideoTimeline, to: Long) {
        val ranges = timeline.tracks.flatMap { it.marks }.filter { it.skippable }
        blocked.retainAll(ranges.filter { to >= it.start - 15000 && to < it.end }.map { it.group }.toSet())
        ranges.filter { it.group in skipped && to in it }.forEach { cancel(it) }
    }

    fun skip(mark: VideoMark, from: Long): SkipReceipt? {
        if (!mark.skippable || from >= mark.end) return null
        skipped += mark.group
        cancel(mark)
        return SkipReceipt(mark,from)
    }

    fun undo(receipt: SkipReceipt): Long {
        cancel(receipt.mark)
        return receipt.from
    }

    fun prompt(timeline: VideoTimeline, position: Long): SkipPrompt? {
        val mark = timeline.active.firstOrNull {
            it.group !in blocked && position >= it.start - timeline.options.policy(it).leadMs && position < it.end
        } ?: return null
        return SkipPrompt(mark,timeline.options.policy(mark).auto,((mark.start-position).coerceAtLeast(0)+999)/1000)
    }

    fun due(timeline: VideoTimeline, position: Long, playing: Boolean): VideoMark? {
        if (!playing) return null
        return timeline.active.firstOrNull {
            it.group !in blocked && timeline.options.policy(it).auto && position in it
        }
    }
}
