package ink.tooru.bicobico.content

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.Playback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate

// Owned by the video, so closing the panel or switching decoder doesn't lose the reader's place.
internal class BulletArchive(private val catalog: Map<String,String> = emptyMap()) {
    private fun resolve(b: Bullet) = if ('[' !in b.text) b else
        b.copy(emotes = bulletEmotes(b.text,catalog,b.emotes))

    private suspend fun resolveSegment(bullets: List<Bullet>) = withContext(Dispatchers.Default) {
        bullets.map(::resolve)
    }

    val list = LazyListState()
    var browsing by mutableStateOf(false)
    var expanded by mutableStateOf(false)
    var items by mutableStateOf<List<Bullet>>(emptyList())
        private set
    var loaded by mutableIntStateOf(0)
        private set
    var failed by mutableStateOf(false)
        private set
    var retry by mutableIntStateOf(0)
        private set
    private val segments = mutableSetOf<Long>()
    private var localKey = -1L
    private var fallback = false
    private var triedXml = false

    fun add(posted: Bullet) {
        val at = currentBullet(items,posted.ms) + 1
        items = items.toMutableList().apply { add(at,resolve(posted).copy(rowKey = localKey--)) }
    }

    fun retryMissing() {
        failed = false
        retry++
    }

    suspend fun load(cid: Long, current: Long, count: Long, full: Boolean, stillCurrent: () -> Boolean) {
        for (part in pendingSegments(current,count,full,segments)) {
            if (failed || !stillCurrent()) break
            try {
                val incoming = resolveSegment(Bili.bullets(cid,part))
                if (fallback) {
                    items = items.filter { it.rowKey < 0 }
                    fallback = false
                }
                items = mergeBullets(items,part,incoming)
                segments += part
                loaded = segments.size
                android.util.Log.i("BiCoBiCo","Danmaku segment=$part/$count count=${incoming.size} total=${items.size}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A service rejection must stop the queue. Only try legacy XML on transport/decoder failures.
                if (segments.isEmpty() && !triedXml && e !is ServiceError) {
                    triedXml = true
                    try {
                        val xml = resolveSegment(Bili.xmlBullets(cid))
                        items = mergeBullets(items,0,xml)
                        fallback = true
                    } catch (failure: Exception) { failure.readable() }
                }
                failed = true
                break
            }
            if (full && loaded < count) delay(400)
        }
    }
}

@Composable
internal fun rememberBulletArchive(clip: Clip, player: Playback?, start: Long,
                                   catalog: Map<String,String>): Pair<BulletArchive,Long> {
    val archive = remember(clip.cid,catalog) { BulletArchive(catalog) }
    val position = player?.takeIf { it.ready }?.position ?: start
    val duration = player?.duration?.takeIf { it > 0 } ?: (clip.duration * 1000L)
    val count = bulletSegmentCount(if (duration > 0) duration else position + 1)
    val segment = bulletSegment(position).coerceAtMost(count)
    val request by rememberUpdatedState(Triple(segment,count,archive.expanded))
    LaunchedEffect(archive,archive.retry) {
        if (clip.cid <= 0 || clip.live) return@LaunchedEffect
        // Reprioritize after the in-flight request finishes. Opening the list never duplicates it.
        snapshotFlow { request }.conflate().collect { plan ->
            archive.load(clip.cid,plan.first,plan.second,plan.third) { request == plan }
        }
    }
    return archive to count
}
