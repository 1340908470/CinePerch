package ink.tooru.bicobico.data

import org.json.JSONObject

internal enum class Shelf(val label: String) {
    SPACE("我的动态"), MESSAGES("我的消息"), SETTINGS("设置"), PROFILE("个人主页"), BLOCKED("黑名单"), HISTORY("观看历史"), FAVORITES("我的收藏"), LATER("稍后再看"),
    SERIES("我的追番"), FOLLOWING("我的关注"), FANS("我的粉丝"), LOCAL("本机历史"), FEED("关注动态")
}
internal data class Destination(val shelf: Shelf, val id: Long = 0, val title: String = shelf.label)
internal data class Entry(val title: String, val subtitle: String, val image: String,
    val clip: Clip? = null, val destination: Destination? = null, val link: String? = null,
    val post: Post? = null)
internal data class Page(val entries: List<Entry>, val next: String? = null, val notice: String? = null)

private fun JSONObject.ownerName() = optJSONObject("upper")?.str("name")
    ?: optJSONObject("owner")?.str("name") ?: str("author_name")

internal fun archive(j: JSONObject): Entry? {
    val history = j.optJSONObject("history")
    val bvid = history?.str("bvid") ?: j.str("bvid")
    val episode = history?.optLong("epid") ?: 0
    val room = if (history?.str("business") == "live") history.optLong("oid") else 0
    if (!bvid.startsWith("BV") && episode <= 0 && room <= 0) return null
    val clip = Clip(j.str("title"), j.ownerName(), j.str("cover").ifBlank { j.str("pic") }.secureUrl(),
        bvid, aid = history?.optLong("oid") ?: j.optLong("aid", j.optLong("id")),
        viewedAt = if (history != null) j.optLong("view_at") else 0,
        explicitPart = history != null, historyMs = if (history != null && j.has("progress")) j.optLong("progress")*1000 else null,
        cid = history?.optLong("cid") ?: j.optLong("cid"), episode = episode, room = room,
        duration = j.optLong("duration"), views = j.optJSONObject("stat")?.optLong("view") ?: j.optJSONObject("cnt_info")?.optLong("play") ?: 0,
        mid = (j.optJSONObject("upper") ?: j.optJSONObject("owner"))?.optLong("mid") ?: j.optLong("author_mid"),
        danmaku = (j.optJSONObject("stat") ?: j.optJSONObject("cnt_info"))?.optLong("danmaku", -1)?.takeIf { it >= 0 })
    return Entry(clip.title, clip.author, clip.cover, clip)
}

data class Picture(val url: String, val aspect: Float)
internal data class Post(
    val id: String, val author: String, val avatar: String, val time: String, val timestamp: Long,
    val action: String, val text: String, val pictures: List<Picture>, val video: Clip?,
    val duration: String, val article: String, val original: Post?,
    val shares: Long?, val comments: Long?, val likes: Long?,
    val mid: Long, val type: String, val opus: Boolean, val commentId: Long = 0, val commentType: Int = 0,
    val emotes: Map<String,String> = emptyMap()
) {
    val submission get() = id.startsWith("upload:")
    val feedVideo get() = video ?: original?.video
    val link get() = if (submission) video?.page.orEmpty() else "https://t.bilibili.com/$id"
}

private fun parsePost(j: JSONObject, quoted: Boolean = false): Post? {
    val id = j.str("id_str").takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } } ?: return null
    val modules = j.optJSONObject("modules") ?: return null
    val author = modules.optJSONObject("module_author") ?: return null
    val body = modules.optJSONObject("module_dynamic") ?: return null
    val major = body.optJSONObject("major")
    val by = author.str("name")
    val archive = major?.optJSONObject("archive")
    val video = archive?.takeIf { it.str("bvid").startsWith("BV") }?.let {
        Clip(it.str("title"), by, it.str("cover").secureUrl(), it.str("bvid"), aid = it.optLong("aid"), mid = author.optLong("mid"))
    }
    val pgc = major?.optJSONObject("pgc")
    val episode = pgc?.takeIf { it.optLong("epid") > 0 }?.let {
        Clip(it.str("title"), by, it.str("cover").secureUrl(), episode = it.optLong("epid"))
    }
    val pictures = major?.optJSONObject("draw")?.optJSONArray("items").objects().mapNotNull {
        val url = it.str("src").secureUrl().ifBlank { return@mapNotNull null }
        Picture(url, it.optInt("width", 1).coerceAtLeast(1).toFloat() / it.optInt("height", 1).coerceAtLeast(1))
    }
    val stats = modules.optJSONObject("module_stat")
    fun metric(key: String) = stats?.optJSONObject(key)?.optLong("count", -1)?.takeIf { it >= 0 }
    val original = if (quoted) null else j.optJSONObject("orig")?.let { parsePost(it, true) }
    val caption = body.optJSONObject("desc")?.str("text").orEmpty()
        .ifBlank { major?.optJSONObject("opus")?.optJSONObject("summary")?.str("text").orEmpty() }
    val article = major?.optJSONObject("article")?.str("title")
        ?: major?.optJSONObject("opus")?.str("title").orEmpty()
    val images = pictures.ifEmpty {
        major?.optJSONObject("opus")?.optJSONArray("pics").objects().mapNotNull {
            val url = it.str("url").secureUrl().ifBlank { return@mapNotNull null }
            Picture(url, it.optInt("width", 1).coerceAtLeast(1).toFloat() / it.optInt("height", 1).coerceAtLeast(1))
        }
    }
    return Post(id, by, author.str("face").secureUrl(), author.str("pub_time"), author.optLong("pub_ts"),
        author.str("pub_action"), caption, images, video ?: episode, archive?.str("duration_text").orEmpty(),
        article, original, metric("forward"), metric("comment"), metric("like"),
        author.optLong("mid"), j.str("type"), major?.has("opus") == true,
        j.optJSONObject("basic")?.optLong("comment_id_str") ?: 0,
        j.optJSONObject("basic")?.optInt("comment_type") ?: 0,
        (body.optJSONObject("desc") ?: major?.optJSONObject("opus")?.optJSONObject("summary"))
            ?.optJSONArray("rich_text_nodes").objects().mapNotNull { node ->
                val emote = node.optJSONObject("emoji") ?: return@mapNotNull null
                val name = node.str("text").ifBlank { emote.str("text") }
                val url = emote.str("icon_url").secureUrl()
                if (name.isBlank() || url.isBlank()) null else name to url
            }.toMap())
}

internal enum class PostFilter(val label: String) {
    ALL("全部"), VIDEO("投稿"), PICTURES("图文"), SERIES("番剧"), ARTICLE("专栏"), FORWARD("转发");

    fun accepts(post: Post) = when (this) {
        ALL -> true
        VIDEO -> post.video?.bvid?.isNotBlank() == true
        PICTURES -> post.pictures.isNotEmpty() || post.type in listOf("DYNAMIC_TYPE_DRAW", "DYNAMIC_TYPE_WORD")
        SERIES -> post.type in listOf("DYNAMIC_TYPE_PGC", "DYNAMIC_TYPE_PGC_UNION") || (post.video?.episode ?: 0) > 0
        ARTICLE -> post.type == "DYNAMIC_TYPE_ARTICLE" || post.article.isNotBlank()
        FORWARD -> post.original != null || post.type == "DYNAMIC_TYPE_FORWARD"
    }
}

internal suspend fun Account.postDetail(post: Post): Post {
    if (post.submission) return post
    val item = read("/x/polymer/web-dynamic/v1/detail?id=${post.id}&features=itemOpusStyle").getJSONObject("item")
    val full = parsePost(item)?.takeIf { it.id == post.id } ?: return post
    return full.copy(
        text = if (full.text.length >= post.text.length) full.text else post.text,
        pictures = if (full.pictures.size >= post.pictures.size) full.pictures else post.pictures,
        video = full.video ?: post.video, original = full.original ?: post.original,
        article = full.article.ifBlank { post.article }
    )
}

internal fun dynamic(j: JSONObject): Entry? {
    val post = parsePost(j) ?: return null
    return Entry(post.video?.title ?: post.text.ifBlank { post.article.ifBlank { "查看动态" } },
        listOf(post.author, post.duration).filter { it.isNotBlank() }.joinToString(" · "),
        post.video?.cover ?: post.pictures.firstOrNull()?.url ?: post.avatar,
        clip = post.video, link = if (post.video == null) post.link else null, post = post)
}

internal fun Submission.asDynamic(avatar: String): Entry {
    val post = Post(id = "upload:${clip.bvid}",author = clip.author,avatar = avatar,time = "",
        timestamp = published,action = "投稿了视频",text = description,pictures = emptyList(),
        video = clip,duration = if (clip.duration > 0) timeLabel(clip.duration) else "",
        article = "",original = null,shares = null,comments = replies,likes = null,mid = clip.mid,
        type = "DYNAMIC_TYPE_AV",opus = false,commentId = clip.aid,commentType = 1)
    return Entry(clip.title,clip.author,clip.cover,clip,post = post)
}

internal fun mergeSpace(entries: List<Entry>): List<Entry> {
    // Prefer the server's post and its own discussion over a card from the archive list.
    val nativeVideos = entries.mapNotNull { it.post?.takeIf { p -> !p.submission }?.video?.bvid }.toSet()
    return entries.filterNot { it.post?.submission == true && it.clip?.bvid in nativeVideos }
        .distinctBy { it.post?.id }.sortedByDescending { it.post?.timestamp ?: 0L }
}

internal suspend fun Account.library(target: Destination, cursor: String?): Page {
    val me = user ?: if (target.shelf == Shelf.SPACE && target.id > 0) Profile(0, "", "", 0, "", 0.0) else throw SignedOut()
    val page = cursor?.toIntOrNull() ?: 1
    fun next(size: Int) = if (size >= 20) (page + 1).toString() else null
    return when (target.shelf) {
        Shelf.HISTORY -> {
            val data = get("/x/web-interface/history/cursor?ps=20" + cursor.orEmpty())
            val list = data.optJSONArray("list").objects()
            val after = data.optJSONObject("cursor")
            val token = if (after != null && list.isNotEmpty() && after.optLong("view_at") > 0)
                "&max=${after.optLong("max")}&view_at=${after.optLong("view_at")}&business=${after.str("business")}" else null
            Page(list.mapNotNull(::archive), token?.takeUnless { it == cursor })
        }
        Shelf.LATER -> {
            val entries = get("/x/v2/history/toview").optJSONArray("list").objects().mapNotNull(::archive)
            watchLaterIds = entries.mapNotNull { it.clip?.aid }.toSet()
            Page(entries)
        }
        Shelf.FAVORITES -> if (target.id == 0L) {
            val folders = get("/x/v3/fav/folder/created/list-all?up_mid=${me.id}").optJSONArray("list").objects()
            Page(folders.map { folder ->
                val title = folder.str("title")
                Entry(title, "${folder.optInt("media_count")} 个收藏", folder.str("cover").secureUrl(),
                    destination = Destination(Shelf.FAVORITES, folder.getLong("id"), title))
            })
        } else {
            val data = get("/x/v3/fav/resource/list?media_id=${target.id}&pn=$page&ps=20")
            val videos = data.optJSONArray("medias").objects()
            Page(videos.mapNotNull(::archive), if (data.optBoolean("has_more")) (page + 1).toString() else null)
        }
        Shelf.SERIES -> {
            val data = get("/x/space/bangumi/follow/list?type=1&vmid=${me.id}&pn=$page&ps=20")
            val series = data.optJSONArray("list").objects()
            Page(series.mapNotNull { item ->
                val title = item.str("title")
                val image = item.str("cover").secureUrl()
                val episode = item.optJSONObject("new_ep")?.optLong("id") ?: 0L
                val season = item.optLong("season_id")
                if (episode <= 0 && season <= 0) return@mapNotNull null
                Entry(title, item.str("progress").ifBlank { "查看番剧" }, image,
                    clip = Clip(title, "最新一集", image, episode = episode, season = season))
            }, next(series.size))
        }
        Shelf.FOLLOWING, Shelf.FANS, Shelf.BLOCKED -> {
            val type = if (target.shelf == Shelf.FANS) "followers" else "followings"
            val path = if (target.shelf == Shelf.BLOCKED) "/x/relation/blacks?pn=$page&ps=20&re_version=0"
                else "/x/relation/$type?vmid=${me.id}&pn=$page&ps=20"
            val people = get(path).optJSONArray("list").objects()
            Page(people.map { person ->
                val name = person.str("uname")
                Entry(name, person.str("sign").ifBlank { "暂无签名" },
                    person.str("face").secureUrl(), destination = Destination(Shelf.SPACE, person.getLong("mid"), name))
            }, next(people.size))
        }
        Shelf.SPACE -> spaceFeed(target.id.takeIf { it > 0 } ?: me.id,cursor,target)
        Shelf.FEED -> followingPosts(target.id,cursor.orEmpty())
        Shelf.LOCAL, Shelf.MESSAGES, Shelf.SETTINGS, Shelf.PROFILE -> Page(emptyList())
    }
}
