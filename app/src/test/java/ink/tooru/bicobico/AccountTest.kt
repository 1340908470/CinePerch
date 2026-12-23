package ink.tooru.bicobico.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountTest {
    @Test fun separateViewingDataForGuestAndAccounts() {
        assertEquals("local_viewing", viewingPreferences(0))
        assertNotEquals(viewingPreferences(0), viewingPreferences(7))
        assertNotEquals(viewingPreferences(5), viewingPreferences(7))
    }

    @Test fun qrStatesRequireConfirmation() {
        assertEquals(ScanStatus.Waiting, scanStatus(86101))
        assertEquals(ScanStatus.Confirm, scanStatus(86090))
        assertEquals(ScanStatus.Expired, scanStatus(86038))
        assertEquals(ScanStatus.Done, scanStatus(0))
        assertThrows(ServiceError::class.java) { scanStatus(-1) }
    }

    @Test fun validatesAccountBeforeSaving() {
        assertThrows(SignedOut::class.java) { profile(JSONObject("""{"isLogin":false,"mid":1}""")) }
        val p = profile(JSONObject("""{"isLogin":true,"mid":8123456789,"uname":"用户",
            "level_info":{"current_level":5},"money":9.5,"face":"//image.example/head"}"""))
        assertEquals(8123456789L, p.id)
        assertEquals("https://image.example/head", p.face)
        assertEquals(5, p.level)
        assertEquals(9.5, p.coins, .001)
    }

    @Test fun historyAndFavoritesOpenCorrectContent() {
        val entry = archive(JSONObject("""{"history":{"oid":123,"bvid":"BVabc","cid":44361256549},
            "title":"视频","author_name":"UP"}"""))
        assertEquals("BVabc:44361256549", entry?.clip?.key)
        val favorite = archive(JSONObject("""{"bvid":"BV123","upper":{"name":"UP"}}"""))
        assertEquals("UP", favorite?.clip?.author)
        assertNull(archive(JSONObject("""{"title":"已失效"}""")))
    }

    @Test fun dynamicVideoOpensNativelyAndTextHasAPublicLink() {
        val post = JSONObject("""{"id_str":"123456789","modules":{"module_author":{"name":"UP"},
            "module_dynamic":{"desc":{"text":"图文"},"major":{"archive":{"bvid":"BV123","title":"投稿"}}}}}""")
        assertEquals("BV123", dynamic(post)?.clip?.bvid)
        assertEquals("BV123", dynamic(post)?.post?.feedVideo?.bvid)
        post.getJSONObject("modules").getJSONObject("module_dynamic").remove("major")
        assertNull(dynamic(post)?.post?.feedVideo)
        assertEquals("图文", dynamic(post)?.title)
        assertEquals("https://t.bilibili.com/123456789", dynamic(post)?.link)
    }

    @Test fun timelineKeepsTextAndMediaOnReposts() {
        val json = JSONObject("""{
            "id_str":"10000000000000000001",
            "modules":{"module_author":{"name":"甲","face":"//example.org/avatar","pub_ts":123},
                "module_stat":{"comment":{"count":10},"like":{"count":0}},
                "module_dynamic":{"desc":{"text":"我的看法"},"major":{"draw":{"items":[
                    {"src":"//example.org/a","width":800,"height":400},{"src":"https://example.org/b"}]}}}},
            "orig":{"id_str":"22","modules":{"module_author":{"name":"乙"},
                "module_dynamic":{"desc":{"text":"投稿配文"},"major":{"archive":{
                    "bvid":"BV123","title":"视频标题","duration_text":"03:10"}}}}}
        }""")
        val post = requireNotNull(dynamic(json)?.post)
        assertTrue(PostFilter.FORWARD.accepts(post))
        assertTrue(PostFilter.PICTURES.accepts(post))
        assertFalse(PostFilter.VIDEO.accepts(post))
        assertTrue(PostFilter.VIDEO.accepts(requireNotNull(post.original)))
        assertEquals("我的看法", post.text)
        assertEquals("https://example.org/avatar", post.avatar)
        assertEquals(2, post.pictures.size)
        assertEquals(2f, post.pictures.first().aspect, .01f)
        assertEquals(10L, post.comments)
        assertEquals(0L, post.likes)
        assertNull(post.shares)
        assertEquals("投稿配文", post.original?.text)
        assertEquals("乙", post.original?.author)
        assertEquals("BV123", post.original?.video?.bvid)
        assertSame(post.original?.video,post.feedVideo)
        assertEquals("03:10", post.original?.duration)
    }

    @Test fun opusKeepsPicturesAndArticleText() {
        val post = dynamic(JSONObject("""{"id_str":"12","modules":{"module_author":{"name":"UP"},
            "module_dynamic":{"major":{"opus":{"title":"图文","summary":{"text":"正文"},
            "pics":[{"url":"//example.org/a"},{"url":""}]}}}}}"""))?.post
        assertTrue(PostFilter.ARTICLE.accepts(requireNotNull(post)))
        assertEquals("正文", post.text)
        assertEquals("图文", post.article)
        assertEquals("https://example.org/a", post.pictures.single().url)
    }

    @Test fun seriesDynamicOpensEpisode() {
        val entry = dynamic(JSONObject("""{"id_str":"123","type":"DYNAMIC_TYPE_PGC",
          "modules":{"module_author":{"mid":88,"name":"更新"},
          "module_dynamic":{"major":{"pgc":{"epid":52,"title":"第七集"}}}}}"""))
        assertEquals(52L, entry?.clip?.episode)
        assertEquals(52L, entry?.post?.feedVideo?.episode)
        assertTrue(PostFilter.SERIES.accepts(requireNotNull(entry?.post)))
        assertEquals(88L, entry?.post?.mid)
    }
}
