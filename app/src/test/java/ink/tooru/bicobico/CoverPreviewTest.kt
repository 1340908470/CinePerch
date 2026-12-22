package ink.tooru.bicobico.content

import androidx.compose.ui.unit.IntOffset
import ink.tooru.bicobico.data.Clip
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CoverPreviewTest {
    @Test fun samplesStayWithinFirstSheetAndLimitRetainedFrames() {
        assertTrue(previewSamples(1).isEmpty())
        assertEquals(listOf(0,1),previewSamples(2))
        assertEquals(listOf(0,19,39,59,79,99),previewSamples(100))
    }

    @Test fun thumbnailSamplingRejectsInvalidOrOversizedGif() {
        val gif = "GIF89a".toByteArray()
        assertTrue(smallGif(gif + byteArrayOf(0,2,0,3)))
        assertFalse(smallGif(gif + byteArrayOf(0,64,0,64)))
        assertFalse(smallGif(gif))
        assertFalse(smallGif("RIFF1234WEBP".toByteArray()))
    }

    private val video = Clip("","","","BVabc",cid = 23)
    private fun sheet() = JSONObject("""{"image":["//i.example.com/1.jpg"],"index":[0,0,2,4,6]}""")

    @Test fun oneOwnerAndLateExitCannotStopNewItem() {
        val first = PreviewFocus()
        val second = PreviewFocus()
        first.hover(true)
        first.focus(false)
        assertTrue(first.active)
        second.focus(true)
        assertFalse(first.active)
        first.hover(false)
        assertTrue(second.active)
        second.release()
        assertFalse(second.active)
    }

    @Test fun onlyContinuousStationaryFocusCanFinishDwell() = runBlocking {
        val focus = PreviewFocus()
        focus.hover(true)
        val entered = focus.generation
        focus.placed(IntOffset.Zero)
        focus.hover(true)
        focus.placed(IntOffset.Zero)
        assertEquals(entered,focus.generation)
        focus.placed(IntOffset(0,24))
        val scrolling = focus.generation
        assertNotEquals(entered,scrolling)
        focus.hover(false)
        focus.hover(true)
        val current = focus.generation
        assertNotEquals(scrolling,current)
        val results = listOf(entered,scrolling,current).map { async { focus.awaitDwell(it) } }
        yield()
        assertTrue(results.none { it.isCompleted })
        assertEquals(listOf(false,false,true),results.awaitAll())
        focus.release()
    }

    @Test fun quickExitCancelsBeforeNetworkWork() = runBlocking {
        val focus = PreviewFocus()
        focus.hover(true)
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            if (focus.awaitDwell(focus.generation)) fail("preview started too soon")
        }
        focus.hover(false)
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
    }

    @Test fun explicitPartNeedsOnlyOneReadAndPreservesCid() = runBlocking {
        val requests = mutableListOf<String>()
        val grid = video.previewGrid { requests += it; sheet() }!!
        assertEquals(listOf("/x/player/videoshot?bvid=BVabc&cid=23&index=1"),requests)
        assertEquals(4,grid.firstSheetCount)
        assertEquals("https://i.example.com/1.jpg",grid.url(0))
        assertNull(grid.url(1))
    }

    @Test fun missingCidUsesFirstPageAndRestrictsPreviewToOneSheet() = runBlocking {
        val grid = video.copy(cid = 0).previewGrid { path ->
            when (path) {
                "/x/web-interface/view?bvid=BVabc" -> JSONObject("""{"pages":[{"cid":7},{"cid":8}]}""")
                "/x/player/videoshot?bvid=BVabc&cid=7&index=1" -> sheet().put("img_x_len",2).put("img_y_len",1)
                else -> error(path)
            }
        }
        assertEquals(2,grid!!.firstSheetCount)
    }

    @Test fun seasonSkipsTrailersAndEpisodeKeepsExactIdentity() = runBlocking {
        val season = Clip("","","",season = 12)
        val episodes = JSONObject("""{"episodes":[{"id":1,"badge":"预告","aid":1,"cid":10},
            {"id":2,"aid":2,"cid":20},{"id":3,"aid":3,"cid":30}]}""")
        for ((id,expected) in listOf(0L to 2,3L to 3,4L to null)) {
            val result = season.copy(episode = id).previewGrid { path ->
                if (path.startsWith("/pgc/view/web/season?")) episodes else {
                    assertNotNull(expected)
                    assertEquals("/x/player/videoshot?aid=$expected&cid=${expected}0&index=1",path)
                    sheet()
                }
            }
            assertEquals(expected != null,result != null)
        }
    }

    @Test fun unavailableOrLiveVideoKeepsCover() = runBlocking {
        assertNull(video.copy(room = 5).previewGrid { error("live") })
        assertNull(Clip("","","").previewGrid { error("no id") })
        assertNull(video.previewGrid { JSONObject() })
        assertNull(video.previewGrid { JSONObject("""{"image":["//i.example.com/a"],"index":[0,0]}""") })
        assertNull(video.previewGrid { JSONObject("""{"image":["file:///tmp"],"index":[0,1]}""") })
    }
}
