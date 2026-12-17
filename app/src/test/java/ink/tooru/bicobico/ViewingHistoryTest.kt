package ink.tooru.bicobico.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ViewingHistoryTest {
    @Test fun feedRequiresActualPlayTimeAcrossPauseAndSeek() {
        val time = FeedWatchTime()
        val clock = ProgressClock()
        val saved = mutableListOf<Long>()
        val sent = mutableListOf<Long>()
        fun checkpoint(now: Long, playing: Boolean, position: Long) {
            clock.update(playing,false,position,now,!playing,{ saved.add(it) },{ sent.add(it) },
                enabled = time.allows(5,playing,now))
        }
        checkpoint(0,true,62000)
        checkpoint(2000,false,99000)
        checkpoint(30000,true,99000)
        checkpoint(32999,true,101999)
        assertTrue(saved.isEmpty() && sent.isEmpty())
        checkpoint(33000,false,102000)
        assertEquals(listOf(102000L),saved)
        assertEquals(listOf(102L),sent)
    }

    @Test fun feedSuppressionCoversEndAndCloseForBothHistoryDestinations() {
        for (minimum in listOf(-1,5)) {
            val time = FeedWatchTime()
            val clock = ProgressClock()
            val failWrite: (Long) -> Unit = { fail("Unexpected history write") }
            clock.update(true,false,1000,0,false,failWrite,failWrite,time.allows(minimum,true,0))
            val end = if (minimum < 0) 60000L else 4999L
            clock.update(false,true,end,end,true,failWrite,failWrite,time.allows(minimum,false,end))
        }
        assertTrue(FeedWatchTime().allows(0,true,0))
    }

    private val video = Clip("测试","作者","","BVabc",aid=12,cid=34,duration=130,
        historyMs=61500,viewedAt=100)
    private fun cloud(clip: Clip) = Entry(clip.title,clip.author,clip.cover,clip)
    private fun merged(remote: List<Clip>,local: List<Clip>) =
        mergeViewingHistory(remote.map(::cloud),local).map { requireNotNull(it.clip) }

    @Test fun datedRecordsSurviveRestartAndCloudCanLag() {
        val ep = video.copy(episode=7,season=88,seasonType=4,historyMs = -1)
        assertEquals(listOf(video,ep),readRecent(recentJson(listOf(video,ep))))
        val result = merged(emptyList(),listOf(video))
        assertTrue(result.single().explicitPart)
        assertTrue(result.single().canUploadHistory())
        assertEquals(61L,result.single().reportSeconds)
        assertEquals(-1L,ep.reportSeconds)
    }

    @Test fun cloudPaginationAndLocalRewindsUseLatestViewNotLargestPosition() {
        val part = video.copy(cid=45,viewedAt=104,historyMs=2000)
        val another = video.copy(bvid="BVdef",viewedAt=103)
        val stale = video.copy(viewedAt=80,historyMs=91000)
        val rows = merged(listOf(video,another,stale),listOf(part,video))
        assertEquals(listOf(45L,34L),rows.map { it.cid })
        assertEquals(2000L,rows.first().historyMs)
        assertEquals(another,rows.last())
        val newer = video.copy(viewedAt=105)
        assertEquals(newer,merged(listOf(newer),listOf(part)).single())
    }

    @Test fun matchesWholeSecondBackendProgressAndCompletedViews() {
        val row = archive(JSONObject("""{"title":"云端","view_at":100,"progress":61,
            "history":{"bvid":"BVabc","cid":34,"oid":12,"business":"archive"}}"""))!!.clip!!
        assertEquals(100L,row.viewedAt)
        assertEquals(row,merged(listOf(row),listOf(video)).single())
        assertFalse(merged(listOf(row.copy(historyMs=-1000)),listOf(video.copy(historyMs=-1))).single().localHistory)
    }

    @Test fun undatedLegacyItemsAreVisibleWithoutReplacingNewerCloudEntries() {
        val legacy = readRecent("""[{"title":"旧记录","bvid":"BVabc","cid":34}]""").single()
        assertEquals(video,merged(listOf(video),listOf(legacy)).single())
        assertEquals(legacy.title,merged(emptyList(),listOf(legacy)).single().title)
        assertFalse(legacy.copy(localHistory=true).canUploadHistory())
    }

    @Test fun differentEpisodesAndLiveRoomsDoNotCollapseOrUploadAsOrdinaryVideo() {
        val episodes = listOf(video.copy(episode=1),video.copy(episode=2))
        val room = video.copy(room=42)
        val rows = merged(listOf(room.copy(viewedAt=99)),episodes + room)
        assertEquals(3,rows.size)
        assertFalse(rows.single { it.live }.canUploadHistory())
        assertFalse(video.canUploadHistory())
    }

    @Test fun closingAPausedVideoDoesNotMakeItsOldPositionNewer() {
        val clock = ProgressClock()
        val local = mutableListOf<Long>()
        clock.update(true,false,1234,1000,false,{ local.add(it) },{})
        clock.update(false,false,3100,3000,true,{ local.add(it) },{})
        clock.update(false,false,3100,90000,true,{ local.add(it) },{})
        assertEquals(listOf(1234L,3100L),local)
    }

    @Test fun shortPlaybackIsReportedAndNetworkRetriesAreBounded() {
        val sent = mutableListOf<Long>()
        val clock = ProgressClock()
        for (i in 0L..3L) clock.update(true,false,i*1000,i*1000,false,{},{ sent.add(it) })
        assertEquals(listOf(1L),sent)
        clock.update(false,false,3100,3100,true,{},{ sent.add(it) })
        assertEquals(listOf(1L,3L),sent)
        assertEquals(3000L,historyRetryDelay(IOException(),0))
        assertEquals(12000L,historyRetryDelay(IOException(),1))
        assertNull(historyRetryDelay(IOException(),2))
        assertNull(historyRetryDelay(ServiceError("拒绝"),0))
        assertNull(historyRetryDelay(SignedOut(),0))
    }
}
