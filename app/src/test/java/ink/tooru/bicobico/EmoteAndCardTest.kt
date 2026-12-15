package ink.tooru.bicobico.content

import ink.tooru.bicobico.data.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EmoteAndCardTest {
    @Test fun repeatedEmotesKeepTimeLinksAndUnknownText() {
        val text = "[笑哭]啊[笑哭] 00:23 [未知]"
        val icons = bulletEmotes(text,mapOf("[笑哭]" to "face","[doge]" to "unused"))
        assertEquals(mapOf("[笑哭]" to "face"),icons)
        val items = overlayItems(Bullet(0,text,emotes = icons),30000)
        assertEquals(listOf("[笑哭]","[笑哭]","00:23"),items.map { text.substring(it.range) })
        assertEquals(23000L,items.last().time?.millis)
    }

    @Test fun liveMetadataOverridesCatalogAndKeepsSingleImageMessages() {
        val extra = JSONObject("""{"emots":{"[笑哭]":{"url":"//i0.hdslb.com/live.png"}}}""")
        val meta = JSONArray().put(15,JSONObject().put("extra",extra.toString()))
        val info = JSONArray().put(meta).put("[笑哭]")
        val msg = liveMessage(JSONObject().put("cmd","DANMU_MSG").put("info",info))!!
        assertEquals("https://i0.hdslb.com/live.png",bulletEmotes(msg.message,
            mapOf("[笑哭]" to "fallback"),msg.emotes)["[笑哭]"])
        val row = historicalChat(JSONObject("""{"text":"点赞","emoticon":{"url":"//i0.hdslb.com/up.png"}}"""))!!
        assertEquals("https://i0.hdslb.com/up.png",row.emotes["点赞"])
    }

    @Test fun wholeImageOverridesNestedTimeAndEmoteMarkers() {
        val text = "00:01[赞]"
        val items = overlayItems(Bullet(0,text,emotes = mapOf("[赞]" to "small",text to "full")),2000)
        assertEquals("full",items.single().image)
        assertEquals(text.indices,items.single().range)
    }

    @Test fun shareLinksFollowTheContentType() {
        val clip = Clip("","","",aid = 8)
        assertEquals("https://www.bilibili.com/video/av8",clip.page)
        assertEquals("https://live.bilibili.com/42",clip.copy(room = 42).page)
        assertEquals("房间号 42",clip.copy(room = 42).cardId)
        assertEquals("https://www.bilibili.com/bangumi/play/ss9",clip.copy(season = 9).page)
        assertEquals("https://www.bilibili.com/bangumi/play/ep3",clip.copy(episode = 3,season = 9).page)
    }

    @Test fun dynamicAndSubmissionUseTheirOwnDestinations() {
        val video = Clip("投稿","作者","",bvid = "BV1234567890")
        val post = Post("42","作者","face","",0,"","正文",emptyList(),video,"","",null,1,2,3,4,"",false)
        assertEquals("https://t.bilibili.com/42",post.link)
        assertEquals("正文\n投稿",post.cardText)
        val upload = post.copy(id = "upload:${video.bvid}")
        assertEquals(video.page,upload.link)
        assertEquals("face",upload.cardClip.face)
    }
}
