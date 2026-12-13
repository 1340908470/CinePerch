package ink.tooru.bicobico.data

import ink.tooru.bicobico.player.*
import ink.tooru.bicobico.content.VideoFraming
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProgressAndSpaceTest {
    private val a = Clip("A","UP","",bvid="BVabc",aid=24,cid=11,duration=100,mid=48)
    private val b = a.copy(cid=12,title="B")
    private val detail = Detail(a,listOf(a,b))

    @Test fun playerUsesMillisecondsAndSeasonStatusUsesSeconds() {
        assertEquals(Bookmark(12,23005),playerBookmark(JSONObject("""{"last_play_time":23005,"last_play_cid":"12"}""")))
        assertEquals(Bookmark(12,0),playerBookmark(JSONObject("""{"lastplaytime":0,"lastplaycid":12}""")))
        assertNull(playerBookmark(JSONObject("""{"last_play_cid":12}""")))
        assertNull(playerBookmark(JSONObject()))
        assertEquals(Bookmark(0,24000,15),seasonBookmark(JSONObject("""{"progress":{"last_ep_id":15,"last_time":24}}""")))
    }
    @Test fun explicitlySelectedPartDoesNotTakeAnotherPartsPosition() {
        val selected = resumePoint(a.copy(explicitPart=true),detail,Bookmark(12,9000),12) { 22000 }
        assertEquals(a,selected.first.clip)
        assertEquals(22000L,selected.second)
    }
    @Test fun cloudCanRewindAndChangeParts() {
        val selection = resumePoint(a.copy(cid=0),detail,Bookmark(12,32000),11) { 60000 }
        assertEquals(b,selection.first.clip)
        assertEquals(32000L,selection.second)
        assertEquals(0L,resumePoint(a,detail,Bookmark(11,-1),12) { 31000 }.second)
        assertEquals(0L,resumePoint(a,detail,Bookmark(11,99000),12) { 31000 }.second)
    }
    @Test fun offlineLookupUsesResolvedPart() {
        val selection = resumePoint(a.copy(cid=0),detail,null,12) { if (it.key == b.key) 36000 else 500 }
        assertEquals(b,selection.first.clip)
        assertEquals(36000L,selection.second)
        assertEquals(0L,resumePoint(a.copy(room=1),detail,null,12) { 14000 }.second)
    }
    @Test fun seasonRestoresEpisodeUnlessExplicitlyOpened() {
        val one = a.copy(episode=101,season=40)
        val two = b.copy(episode=102,season=40)
        val episodes = Detail(one,listOf(one,two))
        val remote = Bookmark(0,24000,102)
        assertEquals(two,resumePoint(one.copy(episode=0),episodes,remote,0) { 0 }.first.clip)
        assertEquals(0L,resumePoint(one,episodes,remote,0) { 0 }.second)
    }
    @Test fun reportsUseSecondsAndCorrectContentType() {
        assertEquals(mapOf("bvid" to "BVabc","cid" to "11","played_time" to "9","type" to "3"),heartbeat(a,9))
        val season = heartbeat(a.copy(episode=4,season=22,seasonType=5),-1)
        assertEquals(listOf("4","4","22","5","-1"),listOf("type","epid","sid","sub_type","played_time").map { season[it] })
        assertTrue(runCatching { heartbeat(a.copy(room=2),6) }.isFailure)
    }
    @Test fun clockSkipsUnstartedClipsAndDeduplicatesPauseDispose() {
        val clock = ProgressClock()
        val saved = mutableListOf<Long>()
        val sent = mutableListOf<Long>()
        fun tick(ms: Long,playing: Boolean = true,done: Boolean = false) =
            clock.update(playing,done,ms,ms,!playing,{ saved.add(it) },{ sent.add(it) })
        tick(2000,false)
        assertTrue(sent.isEmpty() && saved.isEmpty())
        tick(1000); tick(2000); tick(6000); tick(15999)
        assertEquals(listOf(1000L,6000L,15999L),saved)
        assertEquals(listOf(1L),sent)
        tick(16000); tick(19000,false); tick(19000,false); tick(20100); tick(24000,false,true)
        assertEquals(listOf(1L,16L,19L,-1L),sent)
        assertEquals(0L,saved.last())
    }
    @Test fun fitAndCropAreCenteredAndDontPersist() {
        val frame = VideoFraming()
        frame.ratio = PictureRatio.CLASSIC
        frame.fit = PictureFit.CROP
        assertEquals(PictureRatio.AUTO,VideoFraming().ratio)
        assertEquals(PictureFit.FIT,VideoFraming().fit)
        assertEquals(VideoRect(height=.75f),videoRect(16f/9,4f/3,PictureFit.FIT))
        assertEquals(VideoRect(u=.75f),videoRect(16f/9,4f/3,PictureFit.CROP))
        assertEquals(VideoRect(v=.5625f),videoRect(9f/16,1f,PictureFit.CROP))
        assertEquals(VideoRect(),videoRect(9f/16,1f,PictureFit.STRETCH))
        assertEquals(VideoRect(),videoRect(Float.NaN,1f,PictureFit.CROP))
    }
    @Test fun stereoSeparationIsBoundedWhenZoomedOrCropped() {
        for (fit in PictureFit.entries) for (width in listOf(.4f,.75f,1.2f,2.5f)) {
            val rect = videoRect(2.4f,1f,fit)
            val factor = projectionScale(width,rect)
            val separation = width*rect.width/rect.u*stereoDisparity(.75f,false)*factor
            assertTrue(factor in 0f..1f)
            assertTrue(separation <= .007501f)
        }
    }
    @Test fun spaceAdvancesEmptyPagesAndStopsRepeatedCursors() = runBlocking {
        var count = 0
        val page = readSpacePosts(45,"") {
            assertEquals("45",it["host_mid"])
            count++
            if (it["offset"] == "") JSONObject("""{"offset":"next","load_next":true}""")
            else JSONObject("""{"offset":"next","load_next":true,"items":[
                {"id_str":"431","modules":{"module_author":{"mid":45,"name":"up"},"module_dynamic":{"desc":{"text":"hello"}}}},
                {"id_str":"432","modules":{"module_author":{"mid":99},"module_dynamic":{}}}]}""")
        }
        assertEquals(2,count)
        assertEquals("hello",page.entries.single().post?.text)
        assertNull(page.next)
    }
    @Test fun individualSpaceRejectionDoesNotSuppressAllCreators() = runBlocking {
        val pages = DynamicPages { 100L }
        val creator = Destination(Shelf.SPACE,12)
        runCatching { pages.load(creator,null,false) { throw feedLimit(412,null)!! } }
        val result = Page(emptyList())
        assertSame(result,pages.load(creator.copy(id=15),null,false) { result })
        assertTrue(runCatching { pages.load(creator,null,true) { result } }.exceptionOrNull() is FeedLimited)
    }
    @Test fun feedbackPreservesServerTrackingAndOnlyAcceptsValidReasons() {
        val clip = a.copy(recommendationTrack="example")
        assertEquals("example",feedbackFields(clip,1)["track_id"])
        assertEquals("4",feedbackFields(clip,4)["reason_id"])
        assertEquals("24",feedbackFields(clip,4)["id"])
        assertTrue(runCatching { feedbackFields(a,1) }.isFailure)
        assertTrue(runCatching { feedbackFields(clip,2) }.isFailure)
    }
}
