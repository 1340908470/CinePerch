package ink.tooru.bicobico.player

import java.io.EOFException
import java.io.IOException
import java.util.concurrent.CompletableFuture
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.EmptyCoroutineContext

internal interface RangeInput : AutoCloseable {
    val index: Int
    val total: Long
    val length: Long
    fun read(out: ByteArray, offset: Int, length: Int): Int
}

private val byteRange = Regex("""bytes (\d+)-(\d+)/(\d+)""",RegexOption.IGNORE_CASE)

internal fun rangeTotal(status: Int, header: String?, position: Long, length: Long): Long {
    if (status == 200 && position == 0L) return length
    val match = header?.let { byteRange.matchEntire(it.trim()) } ?: return -1
    val start = match.groupValues[1].toLongOrNull() ?: return -1
    val end = match.groupValues[2].toLongOrNull() ?: return -1
    val total = match.groupValues[3].toLongOrNull() ?: return -1
    return if (status == 206 && start == position && end in start until total &&
        (length < 0 || end-start+1 == length)) total else -1
}

// A candidate owns a live connection and the bytes already consumed by the probe.
// Only the loader thread can promote it. A cancelled/late probe closes its own input.
internal class CdnReader(
    private val track: CdnTrack, initial: RangeInput, start: Long,
    private val open: (Int,Long) -> RangeInput,
    private val switched: (RangeInput) -> Unit,
    private val clock: () -> Long = ::cdnNow,
    private val launch: (() -> Unit) -> Unit = { Dispatchers.IO.dispatch(EmptyCoroutineContext,it) }
) : AutoCloseable {
    private class Candidate(val input: RangeInput, val start: Long, val bytes: ByteArray,
                            val size: Int, val bps: Long, val baseline: Long, val reason: RouteReason)
    var active = initial
        private set
    private val end = if (initial.length >= 0) start + initial.length else initial.total
    private var position = start
    private val tail = ByteArray(2048)
    private var kept = 0
    private var buffered: Candidate? = null
    private var pending: CompletableFuture<Candidate?>? = null
    private val policy = SlowRoutePolicy()
    private var cursor = 0
    private var bytes = 0L
    private var elapsed = 0L
    private var bps = -1L
    private var last = clock()

    private fun probe(now: Long) {
        if (pending != null || track.preference != CDN_AUTO || track.urls.size < 2 ||
            active.total <= 0 || kept < 512 || end-position < 16384) return
        val why = policy.check(now,track.health,bps,track.bitrate) ?: return
        val choices = track.order() - active.index
        val index = choices[cursor++ % choices.size]
        val from = position - kept
        val total = active.total
        val baseline = bps
        val future = CompletableFuture<Candidate?>()
        pending = future
        policy.probed(now,false)
        launch {
            if (future.isDone) return@launch
            var candidate: RangeInput? = null
            try {
                val begin = clock()
                val input = open(index,from)
                candidate = input
                if (input.total != total || input.length != end-from) throw IOException("Incompatible range")
                val data = ByteArray(minOf(256 * 1024L,input.length).toInt())
                var n = 0
                while (n < data.size && !future.isDone) {
                    val count = input.read(data,n,data.size-n)
                    if (count <= 0) break
                    n += count
                    if (clock()-begin >= 1500) break
                }
                val rate = n * 8000L / (clock()-begin).coerceAtLeast(1)
                if (future.complete(Candidate(input,from,data,n,rate,baseline,why))) candidate = null
            } catch (_: Exception) {
                if (future.complete(null)) {
                    track.penalize(index)
                    track.rejected(index,-1)
                }
            } finally {
                runCatching { candidate?.close() }
            }
        }
    }

    private fun promote(now: Long) {
        val future = pending ?: return
        if (!future.isDone) return
        pending = null
        val next = future.getNow(null) ?: return
        val used = position-next.start
        val health = track.health
        val required = track.bitrate * health.speed
        val reference = maxOf(bps,next.baseline)
        val faster = if (reference < 0) next.bps >= required.coerceAtLeast(1f)
            else next.bps > reference * 1.2 && (next.bps >= required || next.bps > reference * 2)
        // While the candidate was loading, the old connection continued to deliver data.
        // Match the trailing bytes at the *current* cursor before handing off.
        val valid = used in kept.toLong() until next.size.toLong() &&
            (0 until kept).all { tail[it] == next.bytes[used.toInt()-kept+it] }
        if (!health.active || health.bufferedMs >= 8000 || !valid || !faster ||
            (next.reason == RouteReason.STALL && health.waitingSince == null)) {
            track.rejected(next.input.index,next.bps)
            runCatching { next.input.close() }
            return
        }
        val old = active
        track.penalize(old.index)
        active = next.input
        buffered = next
        track.opened(active.index,next.reason)
        switched(active)
        policy.probed(now,true)
        elapsed = 0
        bytes = 0
        bps = next.bps
        track.sample(active.index,bps,now)
        runCatching { old.close() }
    }

    fun read(out: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (position == end) return -1
        val begin = clock()
        promote(begin)
        val prefix = buffered
        val n = if (prefix != null) {
            val from = (position-prefix.start).toInt()
            val count = minOf(length,prefix.size-from)
            prefix.bytes.copyInto(out,offset,from,from+count)
            if (from+count == prefix.size) buffered = null
            count
        } else {
            if (begin-last > 1500) {
                bytes = 0
                elapsed = 0
                bps = -1
            }
            probe(begin)
            val readStart = clock()
            val count = active.read(out,offset,length)
            last = clock()
            if (count < 0 && position < end) throw EOFException("Incomplete DASH range")
            if (count > 0) {
                bytes += count
                elapsed += (last-readStart).coerceAtLeast(0)
                if (elapsed >= 1000 || bytes >= 1024 * 1024) {
                    bps = bytes * 8000 / elapsed.coerceAtLeast(1)
                    track.sample(active.index,bps,last)
                    bytes = 0
                    elapsed = 0
                }
            }
            count
        }
        if (n > 0) {
            position += n
            val copy = minOf(n,tail.size)
            val keep = minOf(kept,tail.size-copy)
            if (keep > 0) tail.copyInto(tail,0,kept-keep,kept)
            out.copyInto(tail,keep,offset+n-copy,offset+n)
            kept = keep+copy
        }
        return n
    }

    override fun close() {
        pending?.let { if (!it.complete(null)) runCatching { it.getNow(null)?.input?.close() } }
        pending = null
        active.close()
    }
}
