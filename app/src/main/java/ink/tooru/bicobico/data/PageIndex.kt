package ink.tooru.bicobico.data

import java.lang.ref.WeakReference

/** One per paged list. Rebuild only when a refresh, removal or restored snapshot replaces the list. */
internal class PageIndex<T, K : Any>(private val key: (T) -> K?) {
    private val seen = HashSet<K>()
    private var indexed: WeakReference<List<T>>? = null

    fun append(previous: List<T>, incoming: List<T>): List<T> {
        if (indexed?.get() !== previous) {
            seen.clear()
            previous.mapNotNullTo(seen,key)
        }
        // Rows without a server ID must stay distinct.
        val added = incoming.filter { key(it)?.let(seen::add) ?: true }
        val result = if (added.isEmpty()) previous else previous + added
        indexed = WeakReference(result)
        return result
    }
}
