package ink.tooru.bicobico.data

import android.content.SharedPreferences
import ink.tooru.bicobico.content.VideoPreview
import ink.tooru.bicobico.content.SingleOpener
import ink.tooru.bicobico.content.WatchFeed
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class FeedPreviewTest {
    private fun clip(id: Int) = Clip("","","","BV$id",cid = id.toLong())

    @Test fun singleOpenReusesDetailsAndIgnoresSupersededClicks() = runBlocking {
        val opener = SingleOpener()
        val slow = CompletableDeferred<Detail>()
        opener.open(this,clip(1),{ slow.await() }) { fail("stale selection") }
        yield()
        var requests = 0
        val result = CompletableDeferred<VideoPreview?>()
        opener.open(this,clip(2),{ requests++; Detail(it.copy(videoAspect = 9f/16)) }) { result.complete(it) }
        val preview = result.await()!!
        assertEquals(9f/16,preview.aspect)
        assertEquals(2L,preview.await()!!.clip.cid)
        assertEquals(1,requests)
        assertNull(opener.loading.value)
        assertTrue(slow.complete(Detail(clip(1))))
    }

    @Test fun slowSingleLookupContinuesInPlayer() = runBlocking {
        val opener = SingleOpener()
        val slow = CompletableDeferred<Detail>()
        val opened = CompletableDeferred<VideoPreview?>()
        var requests = 0
        opener.open(this,clip(1),{ requests++; slow.await() }) { opened.complete(it) }
        val preview = kotlinx.coroutines.withTimeout(3000) { opened.await()!! }
        assertNull(preview.aspect)
        assertNull(opener.loading.value)
        slow.complete(Detail(clip(1).copy(videoAspect = 4f/3)))
        assertEquals(4f/3,preview.await()!!.clip.videoAspect)
        assertEquals(1,requests)
    }

    @Test fun singleOpenSkipsLookupForKnownDimensionsAndLive() = runBlocking {
        val opener = SingleOpener()
        var opened = 0
        for (item in listOf(clip(1).copy(videoAspect = 4f/3),clip(2).copy(room = 42L))) {
            opener.open(this,item,{ error("unexpected lookup") }) { assertNull(it); opened++ }
        }
        assertEquals(2,opened)
    }

    private fun feed(vararg clips: Clip): WatchFeed {
        val prefs = Proxy.newProxyInstance(javaClass.classLoader,arrayOf(SharedPreferences::class.java)) { _,_,args ->
            args[1]
        } as SharedPreferences
        return WatchFeed(Channel.HOME,0,1,clips.toList(),prefs)
    }

    @Test fun dimensionsAreOrientedAndNeverInferredFromTheCover() {
        fun aspect(w: Int,h: Int,r: Int) = video(JSONObject("""{"bvid":"BV1","dimension":{
            "width":$w,"height":$h,"rotate":$r}}"""))!!.videoAspect
        assertEquals(16f/9,aspect(1920,1080,0))
        assertEquals(9f/16,aspect(1080,1920,0))
        assertEquals(9f/16,aspect(1920,1080,1))
        assertEquals(9f/16,aspect(1920,1080,270))
        assertNull(aspect(0,1080,0))
        assertNull(video(JSONObject("""{"bvid":"BV1","pic":"cover","pic_width":16,"pic_height":9}"""))!!.videoAspect)
    }

    @Test fun knownSizeNeedsNoRequest() = runBlocking {
        val b = clip(2).copy(videoAspect = .5f)
        val feed = feed(clip(1),b,clip(3))
        var requests = 0
        feed.prepareNext(this,b) { requests++; Detail(it) }
        yield()
        assertEquals(0,requests)
        feed.advance()
        assertNull(feed.currentPreview)
        assertEquals(.5f,feed.queue.current?.videoAspect)
    }

    @Test fun jumpingOverPreparedVideoKeepsItsSizeForTheCorrectSelection() = runBlocking {
        val b = clip(2)
        val c = clip(3).copy(videoAspect = 16f/9)
        val feed = feed(clip(1),b,c)
        feed.prepareNext(this,b) { Detail(it.copy(videoAspect = 9f/16)) }
        yield()
        feed.advance(c)
        assertNull(feed.currentPreview)
        assertEquals(16f/9,feed.queue.current?.videoAspect)
        feed.advance()
        assertEquals(b,feed.queue.current)
        assertEquals(9f/16,feed.currentPreview?.aspect)
    }

    @Test fun inFlightDetailIsTransferredOnceAndClearedOnBack() = runBlocking {
        val b = clip(2)
        val feed = feed(clip(1),b,clip(3))
        val response = CompletableDeferred<Detail>()
        var calls = 0
        feed.prepareNext(this,b) { calls++; response.await() }
        yield()
        feed.advance()
        val preview = checkNotNull(feed.currentPreview)
        assertNull(preview.aspect)
        val detail = Detail(b.copy(videoAspect = 9f/16))
        response.complete(detail)
        assertSame(detail,preview.await())
        assertEquals(9f/16,preview.aspect)
        assertEquals(1,calls)
        feed.back()
        assertNull(feed.currentPreview)
    }

    @Test fun failedOrCancelledPreviewLeavesForegroundFreeToLoad() = runBlocking {
        val failed = VideoPreview(this,clip(1)) { throw java.io.IOException() }
        assertNull(failed.await())
        val cancelled = VideoPreview(this,clip(2)) { Detail(it) }
        cancelled.cancel()
        assertNull(cancelled.await())
    }
}
