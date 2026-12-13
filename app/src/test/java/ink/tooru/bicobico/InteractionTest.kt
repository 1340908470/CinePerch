package ink.tooru.bicobico.data

import ink.tooru.bicobico.content.seekTarget
import ink.tooru.bicobico.content.tagKeyword
import ink.tooru.bicobico.content.isDoubleTap
import ink.tooru.bicobico.content.previewIndex
import ink.tooru.bicobico.domain.model.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InteractionTest {
    @Test fun seekUsesShortDurationAndClampsLongVideos() {
        assertEquals(0L,seekTarget(1000L,-1f,2000L))
        assertEquals(1750L,seekTarget(1250L,.25f,2000L))
        assertEquals(180000L,seekTarget(0L,1f,600000L))
        assertEquals(90000L,seekTarget(50000L,1f,90000L))
    }

    @Test fun replyEmotesAndRealFloorArePreserved() {
        val data = JSONObject("""{"replies":[{"floor":25,"content":{"message":"Hi[笑]","emote":{"[笑]":{"url":"//i.example.io/1.png"}}},
            "replies":[{"content":{"message":"[笑]","emote":{"[笑]":{"url":"https://example.org/2"}}}}]}]}""")
        val comment = commentPage(data,1).items.single()
        assertEquals(25L,comment.floor)
        assertEquals("https://i.example.io/1.png",comment.emotes["[笑]"])
        assertNull(comment.preview.single().floor)
        assertEquals("https://example.org/2",comment.preview.single().emotes["[笑]"])
    }

    @Test fun searchFromTagStripsDelimitersAndPreservesTheActualPhrase() {
        assertEquals("探险",tagKeyword("#探险"))
        assertEquals("空间 视频",tagKeyword("  ＃ # 空间 视频 # ＃  "))
        assertEquals("A+B",tagKeyword("A+B"))
        assertEquals("",tagKeyword(" # ＃ "))
    }

    @Test fun searchStripsHighlightsWithoutRemovingNamesAndDurations() {
        val data = JSONObject("""{"numPages":2,"result":[{"title":"<em>相机</em>&amp;镜头","bvid":"BVxxx","author":"小明","duration":"1:02:06","mid":98,"play":102,"video_review":7}]}""")
        val page = searchResults(data,SearchKind.VIDEO,1)
        val item = requireNotNull(page.entries.single().clip)
        assertEquals("相机&镜头",item.title)
        assertEquals(3726L,item.duration)
        assertEquals(7L,item.danmaku)
        assertEquals(98L,item.mid)
        assertTrue(page.more)
        assertFalse(searchResults(data,SearchKind.VIDEO,2).more)
    }

    @Test fun searchOpensTheCorrespondingNativeTarget() {
        val data = JSONObject("""{"result":[{"mid":119,"roomid":42,"season_id":15,"uname":"<em>作者</em>"}]}""")
        assertEquals("creator:119",searchResults(data,SearchKind.USER,1).entries.single().key)
        assertEquals("room:42",searchResults(data,SearchKind.LIVE,1).entries.single().key)
        assertEquals("ss:15",searchResults(data,SearchKind.SERIES,1).entries.single().key)
        assertEquals("ss:15",searchResults(data,SearchKind.FILM,1).entries.single().key)
    }

    @Test fun richDynamicEmoteAndCommentStayTogether() {
        val entry = dynamic(JSONObject("""{"id_str":"987","basic":{"comment_id_str":"123","comment_type":17},
            "modules":{"module_author":{"name":"UP"},"module_dynamic":{"desc":{"text":"[爱心]",
            "rich_text_nodes":[{"text":"[爱心]","emoji":{"icon_url":"//img.example.org/heart"}}]}}}}"""))
        val post = requireNotNull(entry?.post)
        assertEquals(123L,post.commentId)
        assertEquals(17,post.commentType)
        assertEquals("https://img.example.org/heart",post.emotes["[爱心]"])
    }

    @Test fun creatorPlaylistUsesOnlyDistinctVideosInUploaderOrder() {
        val current = Clip("标题","作者","","BV2",cid = 265)
        val data = JSONObject("""{"ugc_season":{"title":"系列","sections":[
            {"episodes":[{"title":"一","bvid":"BV1","arc":{"stat":{"view":34}}}]},
            {"episodes":[{"title":"二","bvid":"BV2","cid":2},{"title":"一 P2","bvid":"BV1"}]}]}}""")
        val list = requireNotNull(creatorPlaylist(data,current))
        assertEquals("系列",list.title)
        assertEquals(listOf("BV1","BV2"),list.videos.map { it.bvid })
        assertEquals(34L,list.videos.first().views)
        assertNull(creatorPlaylist(data,current.copy(bvid = "BVother")))
        assertNull(creatorPlaylist(JSONObject("""{"pages":[{},{}],"Related":[{},{}]}"""),current))
        assertNull(creatorPlaylist(JSONObject("""{"ugc_season":{"sections":[{"episodes":[
            {"title":"二","bvid":"BV2"},{"title":"二","bvid":"BV2"}]}]}}"""),current))
    }

    @Test fun danmakuTargetsThePlayingPartOrRoom() {
        val clip = Clip("标题","作者","","BV1",cid = 202)
        val fields = danmakuFields(clip," 测试 ",15478L,1234000)
        assertEquals("15478",fields["progress"])
        assertEquals("202",fields["oid"])
        assertEquals("测试",fields["msg"])
        assertEquals("BV1",fields["bvid"])
        val live = danmakuFields(clip.copy(room = 42),"文字",1000L,1234000)
        assertEquals("42",live["roomid"])
        assertFalse("oid" in live || "progress" in live)
        assertThrows(IllegalArgumentException::class.java) { danmakuFields(clip,"   ",0L,1234000) }
    }

    @Test fun previewIndexHandlesDuplicateZeroAndSparseFrames() {
        for (points in listOf("[0,0,5,11,20]","[0,5,11,20]")) {
            val frames = org.json.JSONArray(points)
            assertEquals(0,previewIndex(frames,4999))
            assertEquals(1,previewIndex(frames,5000))
            assertEquals(2,previewIndex(frames,19999))
            assertEquals(3,previewIndex(frames,600000))
        }
    }

    @Test fun doubleTapRequiresTwoNearbyDistinctTaps() {
        assertTrue(isDoubleTap(230,12f,8f))
        assertFalse(isDoubleTap(10,0f,8f))
        assertFalse(isDoubleTap(500,0f,8f))
        assertFalse(isDoubleTap(240,61f,8f))
    }

    @Test fun uploadsFillEmptySpacesAndUseTheirVideoDiscussion() {
        val clip = Clip("作品","作者","",bvid = "BV22",mid = 7,aid = 77,duration = 65)
        val card = Submission(clip,1234L,"简介",4).asDynamic("avatar")
        val post = requireNotNull(mergeSpace(listOf(card,card)).single().post)
        assertTrue(post.submission)
        assertTrue(PostFilter.VIDEO.accepts(post))
        assertEquals(77L,post.commentId)
        assertEquals(1,post.commentType)
        assertEquals(clip.page,post.link)
        assertEquals("avatar",post.avatar)
    }

    @Test fun uploadedVideoAndRealDynamicMergeAcrossPagesByBvid() {
        val clip = Clip("作品","作者","",bvid = "BV22",mid = 7,aid = 77)
        val card = Submission(clip,100L,"简介",4).asDynamic("")
        val native = card.copy(post = card.post!!.copy(id = "109",commentId = 8000,commentType = 17))
        val text = Entry("图文","作者","",post = native.post!!.copy(id = "111",video = null,timestamp = 120L))
        val result = mergeSpace(listOf(card,text,native,text))
        assertEquals(listOf("111","109"),result.map { it.post?.id })
        assertEquals(8000L,result.last().post?.commentId)
        assertEquals(result,mergeSpace(listOf(native,card,text)))
    }
}
