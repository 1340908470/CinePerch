package ink.tooru.bicobico.data

internal data class WatchFilter(
    val minMinutes: Int? = null,
    val maxMinutes: Int? = null
) {
    val valid get() = (minMinutes ?: 0) >= 0 && (maxMinutes == null ||
        maxMinutes > 0 && maxMinutes >= (minMinutes ?: 0))
    val summary get() = when {
        minMinutes != null && maxMinutes != null -> "$minMinutes–$maxMinutes 分钟"
        minMinutes != null -> "至少 $minMinutes 分钟"
        maxMinutes != null -> "最多 $maxMinutes 分钟"
        else -> "不限"
    }

    fun matches(seconds: Long): Boolean {
        if (minMinutes == null && maxMinutes == null) return true
        return seconds > 0 && seconds >= (minMinutes ?: 0) * 60L &&
            (maxMinutes == null || seconds <= maxMinutes * 60L)
    }
}

internal fun Clip.hiddenFromFeed(hidden: Set<String>, feedback: Set<String>) =
    key in hidden || "mid:$mid" in hidden ||
        recommendationTrack != null && (key in feedback || "mid:$mid" in feedback)

internal data class WatchQueue(
    val filter: WatchFilter,
    val history: List<Clip> = emptyList(),
    val pending: List<Clip> = emptyList(),
    val seen: Set<String> = emptySet()
) {
    val current get() = history.lastOrNull()
    val upcoming = pending.filter { filter.matches(it.duration) }

    fun append(cards: List<Clip>): WatchQueue {
        val keys = seen.toMutableSet()
        val fresh = cards.filter {
            !it.live && it.season == 0L && it.episode == 0L && it.bvid.startsWith("BV") && keys.add(it.bvid)
        }
        return copy(pending = pending + fresh, seen = keys)
    }

    fun start() = if (current == null) next() else this

    fun next(target: Clip? = upcoming.firstOrNull()): WatchQueue {
        if (target == null || target !in upcoming) return this
        return copy(history = history + target, pending = pending - target)
    }

    fun previous(): WatchQueue = if (history.size < 2) this else
        copy(history = history.dropLast(1), pending = listOf(history.last()) + pending)

    fun visible(hidden: Set<String>, feedback: Set<String>): WatchQueue {
        fun allowed(c: Clip) = !c.hiddenFromFeed(hidden,feedback)
        return copy(history = history.filter { it == current || allowed(it) }, pending = pending.filter(::allowed))
    }
}
