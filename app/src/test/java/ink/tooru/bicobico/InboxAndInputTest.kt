package ink.tooru.bicobico.data

import ink.tooru.bicobico.content.canVisitCreator
import ink.tooru.bicobico.content.creatorWindowTag
import ink.tooru.bicobico.content.windowName
import ink.tooru.bicobico.content.CREATOR_WINDOW
import ink.tooru.bicobico.content.PLAYER_WINDOW
import ink.tooru.bicobico.content.timelineRatio
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InboxAndInputTest {
    private val peer = Message("甲",9,"","",0,conversation=9)
    private val me = Profile(7,"乙","",1,"",0.0)

    @Test fun profileWindowsAreSeparateFromPlaybackAndStablePerCreator() {
        assertNotEquals(PLAYER_WINDOW,CREATOR_WINDOW)
        assertNotEquals("active",creatorWindowTag(9))
        assertEquals(creatorWindowTag(9),creatorWindowTag(9))
        assertNotEquals(creatorWindowTag(9),creatorWindowTag(10))
        assertNotEquals(creatorWindowTag(9),creatorWindowTag(4294967305L))
        assertTrue(runCatching { creatorWindowTag(0) }.isFailure)
    }

    @Test fun windowNamesUseHumanReadableDetailsAndSafeTruncation() {
        assertEquals("CinePerch",windowName("CinePerch"))
        assertEquals("用户主页",windowName("用户主页","  "))
        assertEquals("用户主页 · 作者甲",windowName("用户主页","作者甲"))
        assertEquals("播放器 · 第一集 上",windowName("播放器"," 第一集\n  上 "))
        assertEquals("直播 · " + "🎶".repeat(63) + "…",windowName("直播","🎶".repeat(65)))
    }

    @Test fun onlyCurrentCreatorIsInert() {
        assertFalse(canVisitCreator(9,9))
        assertFalse(canVisitCreator(0,9))
        assertTrue(canVisitCreator(8,9))
        assertTrue(canVisitCreator(7,0))
    }

    @Test fun sessionBodyRestoresPicturesAuthorsAndInlineEmoji() {
        val raw = JSONObject("""{"has_more":1,"e_infos":[{"text":"[笑]","url":"//i0.hdslb.com/a.png","gif_url":"//i0.hdslb.com/a.gif"}],
            "messages":[{"sender_uid":7,"timestamp":22,"msg_seqno":12,"msg_type":2,
            "content":{"url":"https://message.biliimg.com/i.png","width":400,"height":200}},
            {"sender_uid":9,"timestamp":11,"msg_seqno":11,"msg_type":1,"content":{"content":"你好[笑]"}}]}""")
        val page = chatPage(raw,peer,me,null)
        assertEquals(11L,page.next)
        assertEquals("甲",page.items.first().author)
        assertEquals("https://i0.hdslb.com/a.gif",page.items.first().emotes["[笑]"])
        assertEquals("我",page.items.last().author)
        assertEquals(2f,page.items.last().pictures.single().aspect,0f)
        assertNull(chatPage(raw,peer,me,11).next)
    }

    @Test fun withdrawnContentCannotBeRenderedAndMediaStaysOnBili() {
        val j = JSONObject().put("msg_type",2).put("msg_status",1)
            .put("content","""{"url":"https://i0.hdslb.com/a.png","title":"old text"}""")
        val msg = chatMessage(j,peer,me,emptyMap())
        assertTrue(msg.pictures.isEmpty() && "old" !in msg.text)
        j.put("msg_status",0).put("content","""{"url":"https://biliimg.com.invalid/foo.png"}""")
        assertTrue(chatMessage(j,peer,me,emptyMap()).pictures.isEmpty())
    }

    @Test fun cardsAndSystemNotificationsOpenFullText() {
        val card = chatMessage(JSONObject().put("msg_type",11)
            .put("content","""{"title":"测试","bvid":"BV1234567890","cover":"//i0.hdslb.com/1.jpg","attach_msg":{"content":"说明"}}"""),peer,me,emptyMap())
        assertEquals("BV1234567890",card.bvid)
        assertEquals("测试\n说明",card.text)
        assertEquals(1,card.pictures.size)
        val system = inboxItems(JSONObject("""{"system_notify_list":[{"title":"标题","content":{"web":"正文"},"time_at":"2025-01-01 12:30:00"}]}"""),Inbox.SYSTEM).single()
        assertEquals("标题\n正文",system.text)
        assertTrue(system.time > 0)
    }
    @Test fun commentsCarryTheirOwnQuoteAndImage() {
        val row = inboxItems(JSONObject("""{"items":[{"user":{"nickname":"甲","mid":9},
            "item":{"source_content":"正文","root_reply_content":"原话","pictures":[{"img_src":"//i0.hdslb.com/b.png"}],
            "emote":{"[笑]":{"url":"//i0.hdslb.com/a.png"}}}}]}"""),Inbox.REPLY).single()
        assertEquals("原话",row.quote)
        assertEquals(1,row.pictures.size)
        assertEquals("https://i0.hdslb.com/a.png",row.emotes["[笑]"])
    }
    @Test fun multiCardMessagesKeepEveryTitleAndTarget() {
        val json = JSONObject("""{"msg_type":16,"content":{"main_title":"精选","sub_cards":[
            {"field1":"第一条","field2":"简介","cover_url":"//i0.hdslb.com/1.jpg","jump_url":"https://www.bilibili.com/video/BV1234567890"},
            {"field1":"第二条","cover_url":"//i0.hdslb.com/2.jpg"}]}}""")
        val message = chatMessage(json,peer,me,emptyMap())
        assertEquals("精选",message.text)
        assertEquals(listOf("第一条","第二条"),message.cards.map { it.title })
        assertEquals("BV1234567890",message.cards.first().bvid)
        assertEquals("https://i0.hdslb.com/2.jpg",message.cards.last().cover)
        assertTrue(message.cards.last().bvid.isEmpty())
    }

    @Test fun timelineKeepsThumbOffsetAndClampsDrag() {
        assertEquals(.5f,timelineRatio(55f,55f,.5f,100f,10f),.001f)
        assertEquals(.75f,timelineRatio(75f,55f,.5f,100f,10f),.001f)
        assertEquals(0f,timelineRatio(-40f,55f,.5f,100f,10f),0f)
        assertEquals(1f,timelineRatio(101f,55f,.5f,100f,10f),0f)
        assertEquals(.25f,timelineRatio(30f,30f,.5f,100f,10f),.001f)
    }
}
