package ink.tooru.bicobico.data

import ink.tooru.bicobico.player.normalizeDepth
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class CommunityTest {
    @Test fun dashShowsPlayableTracksAndSelectsAvcWithSeparateAudio() {
        val data = JSONObject("""{"accept_quality":[127,120,80,64,32],
          "dash":{"video":[{"id":120,"baseUrl":"https://cdn/4k","codecid":12},
             {"id":80,"base_url":"//cdn/hevc","codecid":12},
             {"id":80,"baseUrl":"https://cdn/avc","codecid":7,"width":1920,"height":1080},
             {"id":64,"baseUrl":"//cdn/720"}],
            "audio":[{"bandwidth":20,"base_url":"//cdn/low"},{"bandwidth":100,"baseUrl":"//cdn/audio"}]}}""")
        val result = dashStream(data,80)!!
        assertEquals(80,result.quality)
        assertEquals(listOf(120,80,64),result.options)
        assertEquals("https://cdn/avc",result.url)
        assertEquals("https://cdn/audio",result.audio)
        assertEquals(1080,result.height)
        assertEquals(120,dashStream(data,127)?.quality)
        assertEquals(64,dashStream(data,32)?.quality)
        data.getJSONObject("dash").remove("audio")
        assertNull(dashStream(data,80))
    }

    @Test fun recommendationsDistinguishStartRefreshAndPagination() {
        assertTrue(recommendationPath(0,false).contains("fresh_type=0&fresh_idx=0"))
        assertTrue(recommendationPath(1,false).contains("fresh_type=3&fresh_idx=1"))
        assertTrue(recommendationPath(2,true).contains("fresh_type=4&fresh_idx=2"))
    }

    @Test fun refreshPrependsDeduplicatedCardsAndPagingAppends() {
        val old = Clip("旧", "", "", bvid = "BV1")
        val updated = old.copy(title = "更新")
        val incoming = old.copy(bvid = "BV2")
        val rest = old.copy(bvid = "BV3")
        val previous = listOf(old,rest)
        val next = listOf(incoming,updated)
        assertEquals(listOf(incoming,updated,rest),mergePage(Channel.HOME,1,previous,next))
        assertEquals(listOf(old,rest,incoming),mergePage(Channel.HOME,2,previous,next))
        assertEquals(next,mergePage(Channel.SERIES,1,previous,next))
    }

    @Test fun sourcesOnlyUseReturnedMediaLinksInOrder() {
        val body = JSONObject("""{"durl":[{"url":"//host/a","backup_url":["https://host/a","file:///x","https://other/b"]}]}""")
        assertEquals(listOf("https://host/a","https://other/b"),streamCandidates(body))
    }

    @Test fun seriesIsUniquePerSeasonAndCanOpenWithoutAnEpisode() {
        val cards = seasonCards(JSONArray("""[
            {"season_id":3,"title":"作品甲","index_show":"更新至12话","badge":"会员","order":"9.5分"},
            {"season_id":3,"title":"作品甲","index_show":"更新至11话"},
            {"season_id":4,"title":"作品乙"},{"title":"无效"}]"""))
        assertEquals(listOf("ss:3","ss:4"),cards.map { it.key })
        assertEquals("会员",cards.first().badge)
        assertEquals("更新至12话", cards.first().author)
        assertEquals("9.5分",cards.first().tag)
    }

    @Test fun cardPreservesAuthorAndCountsAcrossLocalHistory() {
        val item = video(JSONObject("""{"bvid":"BVtest","title":"测试","owner":{"name":"UP","mid":8765432100},
          "stat":{"view":456,"danmaku":33}}"""))!!
        assertEquals(8765432100L,item.mid)
        assertEquals(33L,item.danmaku)
        assertEquals(item,readRecent(recentJson(listOf(item))).single())
        assertNull(readRecent("""[{"title":"旧条目","bvid":"BVabc"}]""").single().danmaku)
        val favorite = archive(JSONObject("""{"bvid":"BVabc","upper":{"mid":456},"cnt_info":{"play":123,"danmaku":2}}"""))!!.clip!!
        assertEquals(123L,favorite.views)
        assertEquals(456L,favorite.mid)
        assertEquals(2L,favorite.danmaku)
    }

    @Test fun nestedCommentKeepsRootSeparateFromReplyTarget() {
        val top = commentFields(4,"  评论  ",0,0)
        assertEquals("评论",top["message"])
        assertEquals("0",top["parent"])
        val nested = commentFields(4,"回复",5000000000,6000000000,17)
        assertEquals("5000000000",nested["root"])
        assertEquals("6000000000",nested["parent"])
        assertEquals("17",nested["type"])
        assertThrows(IllegalArgumentException::class.java) { commentFields(1," ",0,0) }
        assertThrows(IllegalArgumentException::class.java) { commentFields(1,"x",0,1) }
    }

    @Test fun forwardedPostKeepsOriginalDestinationAndCommentTarget() {
        val post = dynamic(JSONObject("""{"id_str":"1234","basic":{"comment_id_str":"9876543210","comment_type":17},
          "modules":{"module_author":{"mid":4},"module_dynamic":{}},
          "orig":{"id_str":"2222","modules":{"module_author":{"mid":6},"module_dynamic":{"desc":{"text":"原文"}}}}}"""))!!.post!!
        assertEquals("2222",post.original?.id)
        assertEquals(6L,post.original?.mid)
        assertEquals(9876543210L,post.commentId)
        assertEquals(17,post.commentType)
    }

    @Test fun inboxParsesReplyAndLikeGroups() {
        val reply = inboxItems(JSONObject("""{"items":[{"user":{"mid":9,"nickname":"甲"},
            "item":{"source_content":"内容","uri":"https://www.bilibili.com/video/BV1234567890"},"reply_time":10}]}"""),Inbox.REPLY).single()
        assertEquals("BV1234567890",reply.bvid)
        assertEquals(9L,reply.mid)
        assertEquals("内容",reply.text)
        val like = inboxItems(JSONObject("""{"total":{"items":[{"users":[{"nickname":"乙","mid":11}]}]}}"""),Inbox.LIKE)
        assertEquals("乙",like.single().author)
    }

    @Test fun protobufHandlesUnknownFieldsZeroTimeAndUnorderedItems() {
        val data = byteArrayOf(10,8,16,0x96.toByte(),1,24,1,58,1,65, 34,2,8,1, 10,3,58,1,66)
        assertEquals(listOf(Bullet(0,"B"),Bullet(150,"A")),decodeSegment(data))
        assertThrows(IllegalArgumentException::class.java) { decodeSegment(byteArrayOf(10,120,1)) }
        assertThrows(IllegalArgumentException::class.java) { decodeSegment(byteArrayOf(10,2,58,6)) }
    }

    @Test fun depthNormalizesInverseDistanceAndNoSignalIsFlat() {
        val map = ByteBuffer.allocate(3)
        val history = FloatArray(3)
        normalizeDepth(floatArrayOf(4f,6f,8f),history,false,map)
        assertArrayEquals(byteArrayOf(0,128.toByte(),255.toByte()),map.array())
        normalizeDepth(floatArrayOf(1f,1f,Float.NaN),history,false,map)
        assertTrue(map.array().all { (it.toInt() and 255) == 128 })
        normalizeDepth(floatArrayOf(0f,.6f,1f),history,true,map)
        assertEquals(.552f,history[1],.001f)
    }
}
