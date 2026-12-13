package ink.tooru.bicobico.data

import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DiscoveryTest {
    @Test fun roomDirectoryDeduplicatesAndSkipsOffline() {
        val groups = liveGroups(JSONObject("""{"recommend_room_list":[{"roomid":1,"title":"A"}],
            "room_list":[{"module_info":{"title":"推荐直播"},"list":[{"roomid":1}]},
            {"module_info":{"title":"音乐"},"list":[{"room_id":3,"room_cover":"//image",
            "area_name":"唱歌","mid":8,"uname":"演唱者","watched_show":{"text_small":"3万"}},
            {"roomid":4,"live_status":0},{"roomid":3},{"roomid":2,"is_ad":1}]}]}"""))
        assertEquals(listOf(1L,3L),groups.getValue(LIVE_HOME).map { it.room })
        val clip = groups.getValue("音乐").single()
        assertEquals(8L,clip.mid)
        assertEquals("唱歌",clip.tag)
        assertEquals("3万",clip.audience)
        assertEquals("https://image",clip.cover)
    }

    @Test fun hlsUsesActualQualityAndKeepsOnlyAvailableTracks() {
        val input = JSONObject("""{"playurl_info":{"playurl":{"g_qn_desc":[{"qn":400,"desc":"蓝光"},
            {"qn":20000,"desc":"4K"}],"stream":[{"protocol_name":"http_hls","format":[
            {"format_name":"ts","codec":[{"codec_name":"avc","current_qn":400,"accept_qn":[80,400,400],
            "base_url":"/stream.m3u8","url_info":[{"host":"//first","extra":"?a=1"},{"host":"https://next"}]}]}]}]}}}""")
        val stream = liveStream(input)!!
        assertEquals(400,stream.quality)
        assertEquals(listOf(400,80),stream.options)
        assertEquals("流畅",stream.labels[80])
        assertEquals("https://first/stream.m3u8?a=1",stream.url)
        assertEquals(listOf("https://next/stream.m3u8"),stream.videoBackup)
        assertNull(liveStream(JSONObject()))
    }

    @Test fun cinemaKeepsCategoryAndDynamicFilterValues() {
        val filters = cinemaFilters(JSONObject("""{"order":[{"name":"最近更新","field":"0"}],
            "filter":[{"field":"release_date","name":"年份","values":[{"keyword":"[2020,2021)","name":"2020"}]}]}"""))
        assertEquals(listOf("order","release_date"),filters.map { it.field })
        assertEquals("[2020,2021)",filters.last().values.single().id)
        val film = seasonCards(JSONArray("""[{"title":"电影","season_id":1,"season_type":2,"badge":"会员","score":9.2}]""")).single()
        assertTrue(readRecent(recentJson(listOf(film))).single().cinema)
        assertEquals("9.2 分",film.tag)
        assertEquals("会员",film.badge)
    }

    @Test fun livePacketHandlesBatchesAndDoesNotRepeatPreviousMessages() {
        val one = chatPacket(5,"""{"cmd":"DANMU_MSG","info":[[0,1,2,3,100],"你好",[4,"甲"]]}""".encodeToByteArray(),0)
        val two = chatPacket(5,"""{"cmd":"DANMU_MSG:4","info":[[0,1,2,3,101],"再见",[4,"甲"]]}""".encodeToByteArray(),0)
        val out = ByteArrayOutputStream()
        DeflaterOutputStream(out).use { it.write(one + two) }
        val chats = mutableListOf<Comment>()
        readChatPackets(chatPacket(2,byteArrayOf()) + chatPacket(5,out.toByteArray(),2)) { _, json ->
            liveMessage(json)?.let(chats::add)
        }
        assertEquals(listOf("你好","再见"),chats.map { it.message })
        assertEquals(4L,chats.first().mid)
        val old = mergeChat(emptyList(),chats,3000)
        assertSame(old,mergeChat(old,chats,8000))
        assertTrue(old.last().arrival > old.first().arrival)
        readChatPackets(one.copyOf(18)) { _,_ -> fail("Truncated packet") }
    }

    @Test fun heartbeatResponseIsNotMistakenForChat() {
        val ops = mutableListOf<Int>()
        readChatPackets(chatPacket(3,byteArrayOf(0,0,0,1)) + chatPacket(8,"""{"code":0}""".encodeToByteArray())) { op,_ ->
            ops.add(op)
        }
        assertEquals(listOf(3,8),ops)
    }

    @Test fun modernLiveSenderAndHistoryShareIdentity() {
        val user = JSONObject("""{"uid":8,"base":{"name":"作者","face":"//photo"}}""")
        val context = JSONObject().put("user",user).put("extra",JSONObject().put("id_str","123").toString())
        val info = JSONArray().put(JSONArray().put(15,context)).put("测试")
        val chat = liveMessage(JSONObject().put("cmd","DANMU_MSG").put("info",info))!!
        val history = historicalChat(JSONObject().put("text","测试").put("id_str","123").put("user",user))!!
        assertEquals("作者",chat.author)
        assertEquals("https://photo",chat.avatar)
        assertEquals(1,mergeChat(emptyList(),listOf(chat,history),5000).size)
        assertNull(liveMessage(JSONObject().put("cmd","ROOM_CHANGE")))
    }
}
