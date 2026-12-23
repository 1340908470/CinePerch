package ink.tooru.bicobico.content

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.Playback
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.IOException

// Owned by the video, so closing the panel or switching decoder doesn't lose the reader's place.
internal class BulletArchive(private val catalog: Map<String,String> = emptyMap()) {
    private fun resolve(b: Bullet) = if ('[' !in b.text) b else
        b.copy(emotes = bulletEmotes(b.text,catalog,b.emotes))

    val list = LazyListState()
    var browsing by mutableStateOf(false)
    var expanded by mutableStateOf(false)
    var items by mutableStateOf<List<Bullet>>(emptyList())
        private set
    private val segments = mutableStateMapOf<Long,Unit>()
    val loaded get() = segments.size
    var current by mutableLongStateOf(1L)
    var requested by mutableLongStateOf(0L)
        private set
    val failed get() = failedSegment == current
    val ready get() = hasSegment(current)
    private var failedSegment by mutableStateOf<Long?>(null)
    var retry by mutableIntStateOf(0)
        private set
    private var localKey = -1L

    fun add(posted: Bullet) {
        val at = currentBullet(items,posted.ms) + 1
        items = items.toMutableList().apply { add(at,resolve(posted).copy(rowKey = localKey--)) }
    }

    fun retryMissing() { retry++ }

    fun request(part: Long) {
        if (part > 0L) requested = part
    }

    fun hasSegment(part: Long) = part in segments

    // The keyed playback effect owns the one in-flight call. Only commit completed segments.
    suspend fun load(part: Long, fetch: suspend () -> List<Bullet>) {
        if (hasSegment(part)) return
        failedSegment = null
        try {
            val rows = fetch()
            val resolved = withContext(Dispatchers.Default) { rows.map(::resolve) }
            items = mergeBullets(items,part,resolved)
            segments[part] = Unit
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failedSegment = part
            throw e
        }
    }
}

internal suspend fun fetchWithRetry(
    wait: suspend (Long) -> Unit = { delay(it) },
    fetch: suspend () -> List<Bullet>
): List<Bullet> {
    for (backoff in listOf(500L,1000L)) {
        try {
            return fetch()
        } catch (_: IOException) {
            wait(backoff)
        }
    }
    return fetch()
}

@Composable
internal fun rememberBulletArchive(clip: Clip, player: Playback?, start: Long,
                                   catalog: Map<String,String>, enabled: Boolean): Pair<BulletArchive,Long> {
    val archive = remember(clip.cid,catalog) { BulletArchive(catalog) }
    val duration = player?.duration?.takeIf { it > 0 } ?: (clip.duration * 1000L)
    // The page needs the six-minute segment, not every tick of the playback clock.
    val current by remember(player,start) {
        derivedStateOf { bulletSegment(player?.takeIf { it.ready }?.position ?: start) }
    }
    val count = if (duration > 0) bulletSegmentCount(duration) else current
    val segment = current.coerceAtMost(count)
    val needed = clip.cid > 0 && !clip.live && (enabled || archive.expanded)
    val currentPlayer by rememberUpdatedState(player)
    LaunchedEffect(archive,needed,segment,archive.requested,archive.loaded,archive.retry) {
        archive.current = segment
        if (!needed) return@LaunchedEffect
        val target = if (!archive.hasSegment(segment)) segment
            else archive.requested.takeIf { it > 0L } ?: segment
        if (archive.hasSegment(target)) return@LaunchedEffect
        while (isActive) {
            try {
                archive.load(target) {
                    fetchWithRetry { mobileBullets(Bili.client,clip.cid,target) }
                }
                android.util.Log.i("CinePerch","Danmaku segment=$target/$count total=${archive.items.size}")
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Diagnostics.record(AppEvent.failure(e))
                val reason = if (e is ServiceError) e.message else e.javaClass.simpleName
                android.util.Log.w("CinePerch","Danmaku segment=$target/$count failed=$reason")
                // Wait for fresh playback progress and avoid hammering a rejecting service.
                delay(if (e is ServiceError) 30000L else 5000L)
                val last = currentPlayer?.position
                snapshotFlow { currentPlayer?.position }.first { it != null && it != last }
            }
        }
    }
    return archive to count
}
