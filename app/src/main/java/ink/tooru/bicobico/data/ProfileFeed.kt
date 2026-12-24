package ink.tooru.bicobico.data

import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject

// Desktop web feed card format. Keep the main feed and creator filter mutually exclusive.
private const val FEED_FEATURES =
    "itemOpusStyle,listOnlyfans,opusBigCover,onlyfansVote,decorationCard,onlyfansAssetsV2," +
    "forwardListHidden,ugcDelete,onlyfansQaCard,commentsNewVersion,avatarAutoTheme,sunflowerStyle," +
    "cardsEnhance,eva3CardOpus,eva3CardVideo,eva3CardComment,eva3CardVote,eva3CardUser"

internal fun followingUrl(host: Long, cursor: String?) =
    "https://api.bilibili.com/x/polymer/web-dynamic/v1/feed/all".toHttpUrl().newBuilder().apply {
        if (host > 0) addQueryParameter("host_mid",host.toString()) else addQueryParameter("type","all")
        addQueryParameter("features",FEED_FEATURES)
        if (!cursor.isNullOrEmpty()) addQueryParameter("offset",cursor)
    }.build()

internal fun spaceFields(host: Long, cursor: String) = mapOf(
    "host_mid" to host.toString(), "offset" to cursor, "features" to FEED_FEATURES,
    "platform" to "web", "web_location" to "333.1387", "timezone_offset" to "-480",
    "x-bili-device-req-json" to """{"platform":"web","device":"pc","spmid":"333.1387"}"""
)

internal fun isProfileEndpoint(url: HttpUrl): Boolean =
    url.isHttps && url.host == "api.bilibili.com" && url.port == 443 && when (url.encodedPath) {
        "/x/polymer/web-dynamic/v1/feed/space", "/x/polymer/web-dynamic/v1/feed/all",
        "/x/space/wbi/arc/search", "/x/web-interface/wbi/search/type" -> true
        else -> false
    }

internal fun webClientCookies(data: JSONObject): String =
    listOf("b_3" to "buvid3","b_4" to "buvid4").mapNotNull { (key,name) ->
        val value = data.str(key)
        if (value.length !in 1..256 || value.any { it !in '!'..'~' || it in ",;\\\"" }) null
        else "$name=$value"
    }.joinToString("; ")

private fun JSONObject.enabled(key: String) = optBoolean(key) || optInt(key) == 1

/** A page can contain only removed cards or cards outside an author's filter.
 * Advance using has_more even when the service does not send a load_next flag. */
internal suspend fun readPostPages(
    host: Long, initial: String, space: Boolean, fetch: suspend (String) -> JSONObject
): Page {
    var cursor = initial
    val visited = mutableSetOf<String>()
    val entries = mutableListOf<Entry>()
    while (true) {
        visited += cursor
        val data = fetch(cursor)
        val raw = data.optJSONArray("items")
        val advance = data.enabled("load_next")
        val more = data.enabled("has_more") || advance
        if (raw == null && !more && !data.has("has_more"))
            throw ServiceError("动态数据不完整，请稍后刷新")
        val incoming = raw.objects().mapNotNull(::dynamic)
        entries += incoming.filter { host == 0L || it.post?.mid == host || (space && it.post?.mid == 0L) }
        val next = data.str("offset").takeIf { more && it.isNotBlank() && it != "-1" && it !in visited }
        if (next == null || visited.size >= 4 || (!advance && entries.isNotEmpty())) {
            if (entries.isEmpty() && next == null && (more || raw != null && raw.length() > 0 && incoming.isEmpty()))
                throw ServiceError("动态列表暂未加载完整，请稍后刷新")
            return Page(entries.distinctBy { it.post?.id },next)
        }
        cursor = next
    }
}

internal suspend fun readSpacePosts(host: Long, initial: String, fetch: suspend (Map<String,String>) -> JSONObject) =
    readPostPages(host,initial,true) { fetch(spaceFields(host,it)) }

internal suspend fun Account.followingPosts(host: Long, initial: String) =
    readPostPages(host,initial,false) { cursor ->
        val url = followingUrl(host,cursor)
        read(url.encodedPath + "?" + url.encodedQuery)
    }

// Cursors never leave this process. Keep the source explicit so returning to a
// profile, appending and refreshing cannot send a cursor to the wrong service.
private fun Page.fromSource(source: String, hint: String? = null) =
    copy(next = next?.let { "$source:$it" }, notice = hint)

private suspend fun attemptProfile(action: suspend () -> Page): Result<Page> = try {
    Result.success(action())
} catch (e: CancellationException) { throw e }
catch (e: SignedOut) { throw e }
catch (e: FeedLimited) {
    if (e.serverDelay || e.code == 429) throw e
    Result.failure(e)
} catch (e: Exception) { Result.failure(e) }

internal suspend fun loadProfilePage(
    cursor: String?, signedIn: Boolean, previous: Page?,
    space: suspend (String) -> Page, following: suspend (String) -> Page,
    uploads: suspend (Int) -> Page
): Page {
    val followHint = "空间暂未更新，正在显示这位用户的关注动态"
    val uploadHint = "空间暂未更新，正在显示视频投稿"
    if (cursor != null) {
        val value = cursor.substringAfter(':')
        return when (cursor.substringBefore(':')) {
            "space" -> space(value).fromSource("space")
            "author" -> following(value).fromSource("author",followHint)
            "uploads" -> uploads(value.toInt()).fromSource("uploads",previous?.notice)
            else -> throw ServiceError("请刷新动态列表")
        }
    }
    val result = attemptProfile { space("") }
    val posts = result.getOrNull()
    if (posts != null && (posts.entries.isNotEmpty() || posts.next != null)) return posts.fromSource("space")
    val failure = result.exceptionOrNull()
    // Keep the real discussion and its cursor on refresh failure. Never downgrade
    // an already loaded profile to an upload list.
    if (failure != null && previous?.entries?.any { it.post?.submission == false } == true) throw failure

    val author = if (failure != null && signedIn) attemptProfile { following("") }.getOrNull() else null
    val fallback = if (author != null && author.entries.isNotEmpty()) {
        author.fromSource("author",followHint)
    } else {
        val archives = attemptProfile { uploads(1) }
        val videos = archives.getOrNull()
        if (videos == null || videos.entries.isEmpty()) {
            failure?.let { throw it }
            archives.exceptionOrNull()?.let { throw it }
            return Page(emptyList())
        }
        videos.fromSource("uploads",if (failure == null) null else uploadHint)
    }
    if (failure is FeedLimited)
        throw FeedLimited(failure.waitMs,failure.code,fallback,serverDelay = failure.serverDelay)
    return fallback
}

internal suspend fun Account.spaceFeed(host: Long, cursor: String?, target: Destination): Page {
    val session = revision
    fun checkSession() { if (session != revision) throw CancellationException() }
    return loadProfilePage(cursor,user != null,dynamicPages.cached(target),
        space = { offset ->
            readSpacePosts(host,offset) { fields ->
                checkSession()
                val query = profileQuery(fields)
                checkSession()
                read("/x/polymer/web-dynamic/v1/feed/space?$query")
            }
        },
        following = { offset -> checkSession(); followingPosts(host,offset) },
        uploads = { page ->
            checkSession()
            val videos = submissions(host,page,"pubdate")
            val avatar = user?.takeIf { it.id == host }?.face.orEmpty()
            Page(videos.map { it.asDynamic(avatar) },(page+1).toString().takeIf { videos.size >= 30 })
        }
    ).also { checkSession() }
}
