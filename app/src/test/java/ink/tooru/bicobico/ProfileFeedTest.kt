package ink.tooru.bicobico.data

import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProfileFeedTest {
    private val host = 42L
    private val target = Destination(Shelf.SPACE,host)
    private fun card(mid: Long = host,id: String = "93") = JSONObject()
        .put("id_str",id)
        .put("modules",JSONObject()
            .put("module_author",JSONObject().put("mid",mid).put("name","作者"))
            .put("module_dynamic",JSONObject().put("desc",JSONObject().put("text","文字动态"))))
    private val real = Page(listOf(requireNotNull(dynamic(card()))),"first:offset")
    private val uploads = Page(listOf(Submission(Clip("视频","作者","",bvid="BV22",mid=host),
        111,"介绍",1).asDynamic("")),"2")

    @Test fun scopeAndServerIssuedContextAreRestrictedToTheProfileApis() {
        val all = followingUrl(0,null)
        val author = followingUrl(host,"a+b/c= :&")
        assertEquals("all",all.queryParameter("type"))
        assertNull(all.queryParameter("host_mid"))
        assertEquals("42",author.queryParameter("host_mid"))
        assertNull(author.queryParameter("type"))
        assertEquals("a+b/c= :&",author.queryParameter("offset"))
        val first = spaceFields(host,"")
        assertEquals("",first["offset"])
        assertEquals("42",first["host_mid"])
        assertEquals(first["web_location"],JSONObject(first.getValue("x-bili-device-req-json")).getString("spmid"))
        assertEquals(author.queryParameter("features"),first["features"])
        assertTrue(isProfileEndpoint(author))
        val path = "/x/polymer/web-dynamic/v1/feed/space"
        assertTrue(isProfileEndpoint("https://api.bilibili.com$path".toHttpUrl()))
        for (origin in listOf("http://api.bilibili.com","https://api.bilibili.com.invalid",
                "https://api.bilibili.com:8080","https://i0.hdslb.com"))
            assertFalse(isProfileEndpoint("$origin$path".toHttpUrl()))
        assertFalse(isProfileEndpoint("https://api.bilibili.com/x/player/playurl".toHttpUrl()))
        assertTrue(isProfileEndpoint("https://api.bilibili.com/x/web-interface/wbi/search/type".toHttpUrl()))
        assertFalse(isProfileEndpoint("https://api.bilibili.com.invalid/x/web-interface/wbi/search/type".toHttpUrl()))
        val data = JSONObject().put("b_3","a-3").put("b_4","b-4").put("extra","bad")
        assertEquals("buvid3=a-3; buvid4=b-4",webClientCookies(data))
        data.put("b_3","bad; other=value").put("b_4","bad\r\n")
        assertEquals("",webClientCookies(data))
    }

    @Test fun filteredOrEmptyPagesContinueWithoutLoadNextAcrossBothSources() = runBlocking {
        for (space in listOf(true,false)) {
            val calls = mutableListOf<String>()
            val page = readPostPages(host,"",space) { cursor ->
                calls += cursor
                when (cursor) {
                    "" -> JSONObject().put("items",JSONArray()).put("has_more",true).put("offset","a")
                    "a" -> JSONObject().put("items",JSONArray().put(card(44))).put("has_more",1).put("offset","b")
                    "b" -> JSONObject().put("items",JSONArray().put(card()).put(card()))
                        .put("has_more",true).put("offset","c")
                    else -> error("unneeded page")
                }
            }
            assertEquals(listOf("","a","b"),calls)
            assertEquals("93",page.entries.single().post?.id)
            assertEquals("c",page.next)
        }
    }

    @Test fun followingFeedAdvancesByOffsetAndStopsAtTheLastPage() = runBlocking {
        val calls = mutableListOf<String>()
        suspend fun load(cursor: String) = readPostPages(0L,cursor,false) { offset ->
            calls += offset
            val id = when (offset) {
                "" -> "1"
                "after-1" -> "2"
                "after-2" -> "3"
                else -> error("unexpected offset")
            }
            JSONObject().put("items",JSONArray().put(card(id = id)))
                .put("has_more",id != "3").put("offset","after-$id")
        }
        val first = load("")
        val second = load(requireNotNull(first.next))
        val last = load(requireNotNull(second.next))
        assertEquals(listOf("","after-1","after-2"),calls)
        assertEquals(listOf("1","2","3"),listOf(first,second,last).map { it.entries.single().post?.id })
        assertNull(last.next)
    }

    @Test fun missingPayloadOrACursorCycleCannotBecomeACachedEmptyProfile() = runBlocking {
        for (payload in listOf(JSONObject(),JSONObject().put("items",JSONArray().put(JSONObject())),
                JSONObject().put("items",JSONArray()).put("has_more",true).put("offset","repeat"))) {
            val error = runCatching { readSpacePosts(host,"repeat") { payload } }.exceptionOrNull()
            assertTrue(error is ServiceError)
        }
        assertEquals(Page(emptyList()),readSpacePosts(host,"") { JSONObject().put("has_more",false) })
    }

    @Test fun noUnnecessaryRequestsAndRefreshAlwaysReturnsToTheSpaceSource() = runBlocking {
        val offsets = mutableListOf<String>()
        suspend fun page(next: String?) = loadProfilePage(next,true,null,
            { offsets += it; real },{ error("unexpected following request") },{ error("unexpected uploads") })
        val first = page(null)
        page(first.next)
        page(null)
        assertEquals(listOf("","first:offset",""),offsets)
        assertEquals("space:first:offset",first.next)
        assertEquals(real.entries,first.entries)
    }

    @Test fun validEmptyProfileCanShowVideoSubmissionsWithoutConsultingFollowing() = runBlocking {
        val first = loadProfilePage(null,false,null,{ Page(emptyList()) },{ error("following") },{ uploads })
        assertTrue(first.entries.single().post!!.submission)
        assertNull(first.notice)
        val next = loadProfilePage(first.next,false,first,{ error("wrong source") },{ error("wrong source") },
            { page -> assertEquals(2,page); Page(emptyList()) })
        assertNull(next.next)
    }

    @Test fun rejectedSpaceKeepsTheCorrectFallbackCursorAndAvoidsRetryingAllSources() = runBlocking {
        var time = 50L
        val pages = DynamicPages { time }
        val first = pages.load(target,null,false) {
            loadProfilePage(null,true,null,{ throw FeedLimited(10000) },{ real },{ error("uploads") })
        }
        assertNotNull(first.notice)
        assertEquals("author:first:offset",first.next)
        time += 2200
        assertSame(first,pages.load(target,null,true) { error("cooldown") })
        val next = pages.load(target,first.next,false) {
            loadProfilePage(first.next,true,first,{ error("space") },
                { assertEquals("first:offset",it); real.copy(next=null) },{ error("uploads") })
        }
        assertEquals(real.entries,next.entries)
        assertSame(first,pages.load(target,null,true) { error("pagination cleared space cooldown") })
        time += 10000
        val fresh = pages.load(target,null,true) {
            loadProfilePage(null,true,first,{ real },{ error("following") },{ error("uploads") })
        }
        assertNull(fresh.notice)
        assertEquals("space:first:offset",fresh.next)
    }

    @Test fun neverReplaceNativePostsWithAnArchiveDuringErrors() = runBlocking {
        val pages = DynamicPages { 0L }
        val cause = FeedLimited(10000)
        val failure = runCatching { loadProfilePage(null,true,real,
            { throw cause },{ error("following") },{ error("uploads") }) }.exceptionOrNull()
        assertSame(cause,failure)
        val fallback = pages.load(target,null,false) {
            loadProfilePage(null,false,null,{ throw cause },{ error("guest") },{ uploads })
        }
        assertEquals("uploads:2",fallback.next)
        assertNotNull(fallback.notice)
        assertSame(fallback,pages.cached(target))
    }

    @Test fun respectServerWaitAuthenticationAndCancellationBeforeAnyFallback() = runBlocking {
        for (e in listOf(FeedLimited(30000,429),FeedLimited(9000,412,serverDelay=true),SignedOut(),CancellationException())) {
            val error = runCatching {
                loadProfilePage(null,true,null,{ throw e },{ error("following") },{ error("uploads") })
            }.exceptionOrNull()
            assertSame(e,error)
        }
    }

    @Test fun aSlowProfileDoesNotStallOtherWindowsOrTheMainFeed() = runBlocking {
        val pages = DynamicPages { 1L }
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val delayed = async {
            pages.load(target,null,false) { started.complete(Unit); finish.await(); real }
        }
        started.await()
        try {
            withTimeout(1000L) {
                assertSame(uploads,pages.load(target.copy(id=43),null,false) { uploads })
                assertSame(real,pages.load(Destination(Shelf.FEED),null,false) { real })
            }
        } finally { finish.complete(Unit) }
        assertSame(real,delayed.await())
    }
}
