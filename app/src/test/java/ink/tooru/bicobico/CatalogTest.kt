package ink.tooru.bicobico.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CatalogTest {
    @Test fun mixedFeedKeepsVideoAnd64BitIds() {
        val item = JSONObject("""{"bvid":"BV123","goto":"av","title":"标题","id":117766845694773,"cid":44361256549,"pic":"//img.example/a.jpg","owner":{"name":"UP"}}""")
        val clip = requireNotNull(video(item))
        assertEquals(117766845694773L, clip.aid)
        assertEquals("https://img.example/a.jpg", clip.cover)
        assertEquals("BV123:44361256549", clip.key)
        assertNull(video(item.put("goto", "live")))
    }

    @Test fun historyKeepsDistinctPartsAndRooms() {
        val base = Clip("A","B","", "BV12", cid = 42L)
        val entries = listOf(base, base.copy(cid = 43), base.copy(room = 42), base.copy(episode = 42))
        assertEquals(entries, readRecent(recentJson(entries)))
        assertEquals(4, entries.distinctBy { it.key }.size)
        assertTrue(readRecent("broken").isEmpty())
    }

    @Test fun streamUsesOnlyReturnedQualityRange() {
        val result = stream(JSONObject("""{"durl":[{"url":"https://example.org/video"}],"quality":32,"accept_quality":[80,64,32,16]}"""), false)
        assertEquals(listOf(32,16),result.options)
        assertEquals(32,result.quality)
    }

    @Test(expected = ServiceError::class) fun multiPartIsNeverSilentlyTruncated() {
        stream(JSONObject("""{"durl":[{"url":"https://example.org/1"},{"url":"https://example.org/2"}]}"""),false)
    }

    @Test fun timelineExcludesUnreleasedEpisodes() {
        val entries = seriesCalendar(JSONArray("""[{"episodes":[{"episode_id":32,"published":0},{"episode_id":28,"published":1}]}]"""))
        assertEquals(28L,entries.single().entries.single().clip.episode)
    }

    @Test fun scheduleKeepsUpcomingAndAvoidsRepeatingASeason() {
        val day = seriesCalendar(JSONArray("""[{"date":"12-12","is_today":1,"episodes":[
            {"season_id":7,"episode_id":5,"published":1,"pub_time":"12:00"},
            {"season_id":7,"episode_id":6,"published":1,"pub_time":"12:00"},
            {"season_id":8,"episode_id":8,"published":0,"pub_time":"19:00"}]}]""")).single()
        assertTrue(day.today)
        assertEquals(2,day.entries.size)
        assertEquals(6L,day.entries.first().clip.episode)
        assertFalse(day.entries.last().released)
        assertEquals(0L,day.entries.last().clip.episode)
    }

    @Test fun formatsElapsedTime() {
        assertEquals("00:00",timeLabel(-1))
        assertEquals("01:01",timeLabel(61))
        assertEquals("1:01:01",timeLabel(3661))
    }

    @Test fun commentPageKeepsRepliesAndSeparateTotals() {
        val data = JSONObject("""{
            "page":{"count":21,"acount":180,"size":20},
            "replies":[{"rpid":123456789012,"member":{"uname":"甲","avatar":"//img.example/a",
              "level_info":{"current_level":6}},"reply_control":{"location":"IP属地：浙江"},
              "content":{"message":"主评论"},"rcount":12,"like":91,
              "replies":[{"rpid":32,"member":{"uname":"乙"},"content":{"message":"回复"}}]}]
        }""")
        val result = commentPage(data, 1)
        val entry = result.items.single()
        assertEquals(180, result.total)
        assertTrue(result.more)
        assertFalse(commentPage(data, 2).more)
        assertEquals(123456789012L, entry.id)
        assertEquals("https://img.example/a", entry.avatar)
        assertEquals(6, entry.level)
        assertEquals("IP属地：浙江", entry.location)
        assertEquals(12, entry.count)
        assertEquals("回复", entry.preview.single().message)
    }

    @Test fun keepsAllTagsWithoutRepeatingOrInventingValues() {
        val tags = JSONArray()
        repeat(15) { tags.put(JSONObject().put("tag_name", "标签$it")) }
        tags.put(JSONObject().put("tag_name", " 标签3 ")).put(JSONObject.NULL).put(JSONObject())
        assertEquals((0..14).map { "标签$it" }, tagNames(tags))
        val info = videoInfo(JSONObject("""{"title":"完整标题","stat":{"like":0,"reply":123,"coin":-1}}"""))
        assertEquals("完整标题", info.title)
        assertEquals(0L, info.likes)
        assertNull(info.coins)
        assertNull(info.shares)
        assertEquals(123L, info.replies)
    }
}
