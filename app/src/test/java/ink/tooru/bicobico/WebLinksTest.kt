package ink.tooru.bicobico.content

import org.junit.Assert.*
import org.junit.Test

class WebLinksTest {
    @Test fun shareUsesCommentTitlesAndPreservesSurroundingText() = kotlinx.coroutines.runBlocking {
        val calls = mutableListOf<String>()
        val text = commentCardText("看 b23.tv/abc，example.org！\nexample.org 或 example.net。",
            mapOf("https://b23.tv/abc" to "视频标题")) { url ->
            calls.add(url)
            if (url == "https://example.org") " 网页标题 " else null
        }
        assertEquals("看 视频标题，网页标题！\n网页标题 或 example.net。", text)
        assertEquals(listOf("https://example.org", "https://example.net"), calls)
    }

    @Test fun displayedTitleNeverReplacesOriginalAddress() {
        val raw = "b23.tv/AbCd?a=1&b=%2F#part"
        val link = webLinks(raw).single()
        assertEquals("视频标题",link.label(" 视频标题 "))
        assertEquals(raw,link.label(null))
        assertEquals(raw,link.label(" "))
        assertEquals(raw,link.original)
        assertEquals("https://$raw",link.url)
    }

    @Test fun readsTitlesWithoutSubstitutingRedirects() {
        val url = "https://b23.tv/abc"
        val content = org.json.JSONObject("""{"message":"$url","jump_url":{"$url":{"title":"示例视频","jump_url":"https://example.com"}}}""")
        val data = org.json.JSONObject().put("replies",org.json.JSONArray().put(org.json.JSONObject().put("content",content)))
        val comment = ink.tooru.bicobico.data.commentPage(data,1).items.single()
        assertEquals("示例视频",comment.linkTitles[url])
        assertEquals(url,comment.message)
        val video = ink.tooru.bicobico.data.video(content.put("bvid","BV123").put("desc",url))!!
        assertEquals("示例视频",video.linkTitles[url])
    }

    @Test fun pageTitleIsOptional() {
        assertEquals("视频 标题",htmlTitle("<TITLE lang='zh'> 视频\n标题 </TITLE>"))
        assertNull(htmlTitle("<title>  </title>"))
        assertNull(htmlTitle("<html>无标题</html>"))
    }

    @Test fun excludesPrivatePreviewDestinations() {
        for (ip in listOf("127.0.0.1","10.1.2.3","169.254.1.2","192.168.0.1","100.64.0.1","::1","fd00::1")) {
            assertFalse(publicAddress(java.net.InetAddress.getByName(ip)))
        }
        assertTrue(publicAddress(java.net.InetAddress.getByName("1.1.1.1")))
    }

    @Test fun preservesSourceRangesAndFullTargets() {
        val body = "看这里：https://b23.tv/AbC，或 www.example.com/a?t=01:23&v=2#part。\nbilibili.com"
        val links = webLinks(body)
        assertEquals(listOf("https://b23.tv/AbC","www.example.com/a?t=01:23&v=2#part","bilibili.com"),
            links.map { body.substring(it.range) })
        assertEquals("https://www.example.com/a?t=01:23&v=2#part",links[1].url)
    }

    @Test fun handlesBracketsAndRepeatedLinks() {
        val url = "http://example.org:8080/wiki/Foo_(bar)"
        assertEquals(listOf(url,url),webLinks("($url), $url!").map { it.url })
    }

    @Test fun leavesAdjacentEmotesOutsideTheLink() {
        val body = "地址:https://b23.tv/abc[点赞] 01:23"
        assertEquals("https://b23.tv/abc",body.substring(webLinks(body).single().range))
    }

    @Test fun skipsOtherSchemesEmailsAndTimestamps() {
        assertTrue(webLinks("ftp://example.org a@b23.tv 01:23 [点赞] 1.2.3").isEmpty())
    }
}
