package ink.tooru.bicobico.data

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class FeedLimited(
    val waitMs: Long, val code: Int = 412, val preview: Page? = null,
    val localWait: Boolean = false, val serverDelay: Boolean = false
) : Exception() {
    val reason get() = when (code) {
        429 -> "B 站提示请求过于频繁（429）"
        else -> "B 站暂未接受动态请求（$code）"
    }
    override val message get() = "$reason，请稍后刷新"
}

internal fun feedLimit(code: Int, retryAfter: String?, nowMs: Long = System.currentTimeMillis()): FeedLimited? {
    if (code != 412 && code != 429 && code != -412 && code != -352) return null
    val specified = retryAfter?.trim()?.let { header ->
        header.toLongOrNull()?.takeIf { it in 0..Long.MAX_VALUE/1000 }?.times(1000)
            ?: runCatching { ZonedDateTime.parse(header,DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant().toEpochMilli() - nowMs }.getOrNull()
    }?.takeIf { it > 0L }
    val initial = if (code == 412 || code == -412) 10000L else 30000L
    return FeedLimited(specified?.coerceAtLeast(1500L) ?: initial,code,serverDelay = specified != null)
}

// Wait at most once per foreground load. A long server cooldown is left to manual refresh.
internal suspend fun loadFeedWithRetry(wait: suspend (FeedLimited) -> Unit, fetch: suspend () -> Page): Page {
    return try { fetch() } catch (limit: FeedLimited) {
        if (limit.waitMs > 60000) throw limit
        wait(limit)
        fetch()
    }
}

/** Session-local first pages. Honor global Retry-After and 429. An isolated 412 only delays the affected creator. */
internal class DynamicPages(private val clock: () -> Long = { System.nanoTime() / 1_000_000L }) {
    private data class Cached(val page: Page,val loaded: Long)
    private data class Cooldown(val until: Long,val code: Int,val failures: Int)
    private val pages = linkedMapOf<Destination,Cached>()
    private val limits = mutableMapOf<Destination,Cooldown>()
    private fun cooldownKey(target: Destination, cursor: String?): Destination {
        if (target.shelf != Shelf.SPACE) return Destination(target.shelf)
        // A supplemental list has its own cursor. A space-only 412 must not
        // invalidate its next page. Explicit server waits still apply globally.
        val source = cursor?.substringBefore(':')
        return if (source == "author" || source == "uploads") Destination(target.shelf,target.id,source)
            else key(target)
    }
    private class Pending {
        val mutex = Mutex()
        var readers = 0
    }
    private val pending = mutableMapOf<Destination,Pending>()
    private var generation = 0
    @Synchronized fun clear() {
        generation++
        pending.clear()
        pages.clear()
        limits.clear()
    }
    private fun key(target: Destination) = Destination(target.shelf,target.id)
    @Synchronized fun cached(target: Destination) = pages[key(target)]?.page

    private fun save(target: Destination,page: Page) {
        val key = key(target)
        pages.remove(key)
        pages[key] = Cached(page,clock())
        // Browsing several creator pages must not evict the main feed.
        if (pages.size > 8) pages.remove(pages.keys.first { it.shelf != Shelf.FEED || it.id != 0L })
    }

    suspend fun load(target: Destination,cursor: String?,refresh: Boolean,fetch: suspend () -> Page): Page {
        val key = key(target)
        val (session,slot) = synchronized(this) {
            generation to pending.getOrPut(key) { Pending() }.also { it.readers++ }
        }
        try {
            // Share duplicate requests for the same profile, without making other windows wait for it.
            return slot.mutex.withLock {
                val throttle = cooldownKey(target,cursor)
                val prior = synchronized(this) {
                    if (session != generation) throw CancellationException()
                    val now = clock()
                    val entry = pages[key]
                    if (cursor == null && entry != null && now - entry.loaded <
                        (if (refresh || entry.page.notice != null) 1500L else 30000L)) return@withLock entry.page
                    val global = limits[Destination(target.shelf)]
                    val limit = global?.takeIf { it.until > now } ?: limits[throttle]
                    if (limit != null && limit.until > now) {
                        if (cursor == null && entry?.page?.notice != null) return@withLock entry.page
                        throw FeedLimited(limit.until-now,limit.code,localWait = true)
                    }
                    limit
                }
                val result = try {
                    if (cursor == null) withContext(NonCancellable) { fetch() } else fetch()
                } catch (limited: FeedLimited) {
                    val delay = synchronized(this) {
                        if (generation != session) throw CancellationException()
                        val now = clock()
                        val failures = if (prior != null && now-prior.until < 120000L) prior.failures+1 else 1
                        val wait = if (limited.serverDelay || failures == 1) limited.waitMs
                            else maxOf(limited.waitMs,if (failures == 2) 30000L else 60000L)
                        val scope = if (limited.code == 429 || limited.serverDelay) Destination(target.shelf) else throttle
                        val until = now.coerceAtMost(Long.MAX_VALUE-wait)+wait
                        if (until > (limits[scope]?.until ?: Long.MIN_VALUE))
                            limits[scope] = Cooldown(until,limited.code,failures)
                        if (cursor == null && limited.preview != null) save(target,limited.preview)
                        wait
                    }
                    currentCoroutineContext().ensureActive()
                    if (cursor == null && limited.preview != null) return@withLock limited.preview
                    throw FeedLimited(delay,limited.code,serverDelay = limited.serverDelay)
                }
                synchronized(this) {
                    if (generation != session) throw CancellationException()
                    if (limits[throttle] == prior) limits.remove(throttle)
                    if (cursor == null) save(target,result)
                }
                currentCoroutineContext().ensureActive()
                result
            }
        } finally {
            synchronized(this) {
                slot.readers--
                if (slot.readers == 0 && pending[key] === slot) pending.remove(key)
            }
        }
    }
}
