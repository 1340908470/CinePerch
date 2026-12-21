package ink.tooru.bicobico.player

import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.EmptyCoroutineContext

// Owned by one stream. Audio and video backup lists need not have matching hosts.
internal class StreamRoutes {
    val audio = TrackRoutes()
    val video = TrackRoutes()
}

internal class TrackRoutes {
    private val preferred = AtomicInteger(-1)
    fun prefer(index: Int) { preferred.set(index) }
    fun failed(index: Int, count: Int) {
        preferred.compareAndSet(index,(index + 1) % count)
    }

    // At most two opens in flight. A late response must never replace the winner or leak its socket.
    fun <T : AutoCloseable> open(count: Int, delayMs: Long = 650, order: List<Int> = (0 until count).toList(),
                                 request: (Int) -> T): T {
        if (count == 1) return request(0)
        val first = preferred.get().takeIf { it in order } ?: order.first()
        val ranked = listOf(first) + (order - first)
        val replies = LinkedBlockingQueue<Result<Pair<Int,T>>>()
        var finished = false
        var launched = 0
        var pending = 0
        fun launch() {
            val index = ranked[launched++]
            pending++
            Dispatchers.IO.dispatch(EmptyCoroutineContext) {
                val result = runCatching { index to request(index) }
                synchronized(replies) {
                    if (!finished) {
                        replies.add(result)
                        return@dispatch
                    }
                }
                result.getOrNull()?.second?.let { runCatching { it.close() } }
            }
        }
        try {
            launch()
            while (true) {
                val reply = if (pending == 1 && launched < count)
                    replies.poll(delayMs,TimeUnit.MILLISECONDS) else replies.take()
                if (reply == null) {
                    launch()
                    continue
                }
                pending--
                val winner = reply.getOrNull()
                if (winner != null) {
                    preferred.set(winner.first)
                    return winner.second
                }
                val error = requireNotNull(reply.exceptionOrNull())
                if (error !is IOException || (pending == 0 && launched == count)) throw error
                if (launched < count) launch()
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Track open cancelled")
        } finally {
            synchronized(replies) { finished = true }
            for (reply in replies) reply.getOrNull()?.second?.let { runCatching { it.close() } }
        }
    }
}
