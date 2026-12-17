package ink.tooru.bicobico.data

import org.junit.Assert.*
import org.junit.Test

class WatchQueueTest {
    private fun video(id: Int, seconds: Long = 600) =
        Clip("片 $id","作者","",bvid = "BV$id",cid = id.toLong(),duration = seconds,mid = id.toLong())
    private val range = WatchFilter(10,20)
    private val a = video(1)
    private val b = video(2)
    private val c = video(3,900)

    @Test fun inclusiveSecondsAndUnknownDuration() {
        val times = listOf(0L,599,600,1199,1200,1201)
        assertEquals(listOf(600L,1199,1200),times.filter(range::matches))
        assertTrue(WatchFilter().matches(0))
        assertFalse(WatchFilter(20,10).valid)
        assertFalse(WatchFilter(maxMinutes = 0).valid)
        assertTrue(WatchFilter(10).matches(2000))
        assertTrue(WatchFilter(maxMinutes = 10).matches(50))
    }

    @Test fun durationAloneDeterminesEligibility() {
        val sameTitle = b.copy(title = a.title,duration = 599)
        val differentTitle = c.copy(title = "游戏原声",duration = 1200)
        val queue = WatchQueue(range).append(listOf(a,sameTitle,differentTitle))
        assertEquals(listOf(a,differentTitle),queue.upcoming)
    }

    @Test fun queueKeepsPositionAndRestoresFilteredCandidates() {
        val q = WatchQueue(range).append(listOf(a,b,c,a.copy(cid = 77))).start()
        assertEquals(listOf(b,c),q.upcoming)
        val filtered = q.copy(filter = WatchFilter(15,20))
        assertEquals(a,filtered.current)
        assertEquals(c,filtered.next().current)
        assertEquals(a,filtered.next().previous().current)
        assertEquals(listOf(b,c),filtered.copy(filter = range).upcoming)
        assertEquals(q,q.next().previous())
        assertEquals(q,q.append(listOf(a,c)))
    }

    @Test fun emptyQueuesCanRecoverAndRespectBlocks() {
        val q = WatchQueue(range).append(listOf(video(4,1),a.copy(room = 3),b.copy(season = 4))).start()
        assertNull(q.current)
        assertSame(q,q.next())
        val fresh = q.append(listOf(a,b,c.copy(recommendationTrack = "x")))
            .visible(setOf("mid:1"),setOf(c.key)).start()
        assertEquals(b,fresh.current)
        assertTrue(fresh.upcoming.isEmpty())
        assertEquals(4L,q.copy(filter = WatchFilter()).start().current?.mid)
    }
}
