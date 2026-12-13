package ink.tooru.bicobico.data

import ink.tooru.bicobico.content.currentBullet
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class FeedTimelineTest {
    @Test fun exactEndDoesNotRequestAPhantomSegment() {
        assertEquals(1L,bulletSegmentCount(0))
        assertEquals(1L,bulletSegmentCount(360000))
        assertEquals(2L,bulletSegmentCount(360001))
        assertEquals(13L,bulletSegmentCount(4506000))
        assertEquals(2L,bulletSegment(360000))
        assertEquals(listOf(2L),pendingSegments(3,2,false,emptySet()))
    }

    @Test fun selectedSegmentFirstThenFillTheGapsOnce() {
        assertEquals(listOf(4L),pendingSegments(4,6,false,setOf(2L)))
        assertEquals(listOf(4L,1L,3L,6L),pendingSegments(4,6,true,setOf(2L,5L)))
        assertEquals(listOf(1L,3L),pendingSegments(2,3,true,setOf(2L)))
        assertTrue(pendingSegments(2,2,true,setOf(1L,2L)).isEmpty())
    }

    @Test fun rowsSurvivePrependingAndIdenticalMessagesRemainSeparate() {
        val late = mergeBullets(emptyList(),2,listOf(Bullet(360100,"好"),Bullet(360100,"好")))
        val more = mergeBullets(late,1,listOf(Bullet(5000,"早")))
        val all = mergeBullets(more,3,listOf(Bullet(360050,"交错"),Bullet(720100,"末尾")))
        assertEquals(5,all.map { it.rowKey }.distinct().size)
        assertEquals(late,all.subList(2,4))
        assertEquals(listOf(5000L,360050L,360100L,360100L,720100L),all.map { it.ms })
        assertEquals(3,currentBullet(all,360100))
        assertSame(all,mergeBullets(all,4,emptyList()))
    }

    private val feed = Destination(Shelf.FEED)
    private val space = Destination(Shelf.SPACE,42)
    private val cached = Page(emptyList(),"next")

    @Test fun refreshRateAndPaginationAreIndependent() = runBlocking {
        var time = 100L
        val pages = DynamicPages { time }
        pages.load(feed,null,false) { cached }
        time += 1499
        assertSame(cached,pages.load(feed,null,true) { error("rapid refresh") })
        time++
        val update = Page(emptyList(),"new")
        assertSame(update,pages.load(feed,null,true) { update })
        pages.load(feed,"new",false) { Page(emptyList()) }
        time += 29999
        assertSame(update,pages.load(feed,null,false) { error("tab reopen") })
        assertNull(pages.cached(space))
        time++
        assertSame(cached,pages.load(feed,null,false) { cached })
    }

    @Test fun rejectionPreservesContentAndCooldownBlocksRepeatedRequests() = runBlocking {
        var time = 100L
        val pages = DynamicPages { time }
        pages.load(feed,null,false) { cached }
        time += 31000
        val rejected = runCatching { pages.load(feed,null,true) { throw FeedLimited(30000) } }
        assertTrue(rejected.exceptionOrNull() is FeedLimited)
        time += 10000
        assertSame(cached,pages.load(space,null,true) { cached })
        val denied = runCatching { pages.load(feed,"next",true) { error("early retry") } }
        assertTrue((denied.exceptionOrNull() as FeedLimited).localWait)
        assertEquals(20000L,(denied.exceptionOrNull() as FeedLimited).waitMs)
        assertSame(cached,pages.cached(feed))
        time += 20000
        val update = Page(emptyList())
        assertSame(update,pages.load(feed,null,true) { update })
    }

    @Test fun concurrentLoadsShareOneResultAndAccountChangeDiscardsOldRequests() = runBlocking {
        val pages = DynamicPages { 10L }
        var calls = 0
        val readers = List(3) { async { pages.load(feed,null,false) { calls++; yield(); cached } } }
        readers.awaitAll().forEach { assertSame(cached,it) }
        assertEquals(1,calls)
        val late = runCatching { pages.load(space,null,false) { pages.clear(); cached } }
        assertTrue(late.exceptionOrNull() is CancellationException)
        assertNull(pages.cached(space))
        assertNull(pages.cached(feed))
    }

    @Test fun creatorCacheIsBounded() = runBlocking {
        val pages = DynamicPages { 10L }
        for (i in 1L..9L) pages.load(Destination(Shelf.SPACE,i),null,false) { cached }
        assertNull(pages.cached(Destination(Shelf.SPACE,1)))
        assertSame(cached,pages.cached(Destination(Shelf.SPACE,9)))
    }

    @Test fun rateLimitResponsesBackOffAndRetryExactlyOnce() = runBlocking {
        assertNull(feedLimit(200,null))
        assertNull(feedLimit(-101,null))
        assertEquals(2000L,feedLimit(-352,"2")?.waitMs)
        assertEquals(10000L,feedLimit(-412,null)?.waitMs)
        assertEquals(90000L,feedLimit(429,"90")?.waitMs)
        var now = 0L
        val pages = DynamicPages { now }
        var calls = 0
        val result = loadFeedWithRetry({ now += it.waitMs }) {
            pages.load(feed,null,true) {
                if (++calls == 1) throw feedLimit(412,"45")!!
                cached
            }
        }
        assertSame(cached,result)
        assertEquals(2,calls)
        assertEquals(45000L,now)
    }

    @Test fun repeatedLimitsDoNotCreateARetryLoop() = runBlocking {
        var calls = 0
        val failure = runCatching {
            loadFeedWithRetry({}) { calls++; throw FeedLimited(30000) }
        }
        assertTrue(failure.exceptionOrNull() is FeedLimited)
        assertEquals(2,calls)
        val longWait = runCatching {
            loadFeedWithRetry({ error("must not sleep") }) { calls++; throw FeedLimited(120000) }
        }
        assertTrue(longWait.exceptionOrNull() is FeedLimited)
        assertEquals(3,calls)
    }

    @Test fun cooldownOnCreatorFeedDoesNotBlockMainFeed() = runBlocking {
        val pages = DynamicPages { 100L }
        runCatching { pages.load(space,null,true) { throw feedLimit(429,"80")!! } }
        val deferred = runCatching {
            pages.load(space.copy(id = 2),null,true) { error("same endpoint") }
        }.exceptionOrNull() as FeedLimited
        assertEquals(429,deferred.code)
        assertEquals(80000L,deferred.waitMs)
        assertTrue(deferred.localWait)
        assertSame(cached,pages.load(feed,null,true) { cached })
    }

    @Test fun repeatedRejectionBacksOffAndSuccessResetsDelay() = runBlocking {
        var now = 0L
        val pages = DynamicPages { now }
        suspend fun reject(): Long {
            val failed = runCatching { pages.load(feed,null,true) { throw feedLimit(412,null)!! } }
            return (failed.exceptionOrNull() as FeedLimited).waitMs.also { now += it }
        }
        assertEquals(10000L,reject())
        assertEquals(30000L,reject())
        assertEquals(60000L,reject())
        pages.load(feed,null,true) { cached }
        now += 2000
        assertEquals(10000L,reject())
        assertEquals(45000L,feedLimit(412,"Thu, 1 Jan 1970 00:00:45 GMT",0L)?.waitMs)
    }

    @Test fun revisitingWhileFirstPageIsInFlightSharesTheRequest() = runBlocking {
        val pages = DynamicPages { 1L }
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val abandoned = launch {
            pages.load(feed,null,false) { started.complete(Unit); finish.await(); cached }
            fail("old screen received a stale update")
        }
        started.await()
        abandoned.cancel()
        val reopened = async { pages.load(feed,null,false) { error("duplicate load") } }
        finish.complete(Unit)
        abandoned.join()
        assertSame(cached,reopened.await())
        for (i in 1L..10L) pages.load(space.copy(id=i),null,false) { Page(emptyList()) }
        assertSame(cached,pages.cached(feed))
    }
}
