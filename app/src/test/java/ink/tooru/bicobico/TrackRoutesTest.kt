package ink.tooru.bicobico.player

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class TrackRoutesTest {
    private class Reply(val route: Int) : AutoCloseable {
        val closed = CountDownLatch(1)
        override fun close() = closed.countDown()
    }

    @Test fun slowAudioLosesAndDoesNotChangeVideoOrLeakTheLateConnection() {
        val routes = StreamRoutes()
        val late = Reply(0)
        val release = CountDownLatch(1)
        val winner = routes.audio.open(2,15) { route ->
            if (route == 0) {
                release.await(3,TimeUnit.SECONDS)
                late
            } else Reply(route)
        }
        release.countDown()
        assertEquals(1,winner.route)
        assertTrue(late.closed.await(2,TimeUnit.SECONDS))
        assertEquals(1L,winner.closed.count)
        assertEquals(1,routes.audio.open(2,request = ::Reply).route)
        assertEquals(0,routes.video.open(2,request = ::Reply).route)
        routes.audio.failed(1,2)
        assertEquals(0,routes.audio.open(2,request = ::Reply).route)
    }

    @Test fun fastPrimaryDoesNotStartBackup() {
        val requests = mutableListOf<Int>()
        TrackRoutes().open(3,5000) { requests.add(it); Reply(it) }
        assertEquals(listOf(0),requests)
    }

    @Test fun immediateFailureAdvancesWithoutWaitingAndExhaustionPreservesError() {
        val routes = TrackRoutes()
        val seen = mutableListOf<Int>()
        try {
            routes.open<Reply>(3,5000) { seen.add(it); throw IOException("failed $it") }
            fail("Expected error")
        } catch (e: IOException) {
            assertEquals("failed 2",e.message)
        }
        assertEquals(listOf(0,1,2),seen)
    }
}
