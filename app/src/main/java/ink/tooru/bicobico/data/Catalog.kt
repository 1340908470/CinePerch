package ink.tooru.bicobico.data

import org.json.JSONArray
import org.json.JSONObject

enum class Channel(val label: String) {
    HOME("推荐"), LIVE("直播"), HOT("热门"), SERIES("番剧"), CINEMA("影视"), FEED("动态"), MINE("我的")
}

data class Clip(
    val title: String, val author: String, val cover: String, val bvid: String = "",
    val aid: Long = 0, val cid: Long = 0, val room: Long = 0, val episode: Long = 0,
    val duration: Long = 0, val views: Long = 0, val info: String = "", val tag: String = "",
    val mid: Long = 0, val danmaku: Long? = null, val season: Long = 0,
    val cinema: Boolean = false, val face: String = "", val audience: String = "", val badge: String = "",
    val explicitPart: Boolean = false, val seasonType: Int = 0, val historyMs: Long? = null, val recommendationTrack: String? = null,
    val viewedAt: Long = 0, val localHistory: Boolean = false,
    val linkTitles: Map<String,String> = emptyMap(),
    val videoAspect: Float? = null
) {
    val live get() = room > 0
    val key = when {
        live -> "room:$room"
        episode > 0 -> "ep:$episode"
        season > 0 -> "ss:$season"
        else -> "$bvid:$cid"
    }
    val page get() = when {
        live -> "https://live.bilibili.com/$room"
        episode > 0 -> "https://www.bilibili.com/bangumi/play/ep$episode"
        season > 0 -> "https://www.bilibili.com/bangumi/play/ss$season"
        bvid.isBlank() && aid > 0 -> "https://www.bilibili.com/video/av$aid"
        else -> "https://www.bilibili.com/video/$bvid"
    }
}

data class CreatorPlaylist(val title: String, val videos: List<Clip>)

/** A UGC collection belongs to the uploader. Pages within an episode stay on the left. */
internal fun creatorPlaylist(archive: JSONObject, current: Clip): CreatorPlaylist? {
    val season = archive.optJSONObject("ugc_season") ?: return null
    val clips = season.optJSONArray("sections").objects().flatMap { section ->
        section.optJSONArray("episodes").objects().mapNotNull { entry ->
            val arc = entry.optJSONObject("arc") ?: entry
            val bv = entry.str("bvid").ifBlank { arc.str("bvid") }
            val title = entry.str("title").ifBlank { arc.str("title") }
            if (!bv.startsWith("BV") || title.isBlank()) return@mapNotNull null
            val author = arc.optJSONObject("author") ?: arc.optJSONObject("owner")
            val stat = arc.optJSONObject("stat")
            Clip(title,author?.str("name").orEmpty().ifBlank { current.author },
                arc.str("pic").ifBlank { season.str("cover") }.secureUrl(),bvid = bv,
                aid = entry.optLong("aid",arc.optLong("aid")),cid = entry.optLong("cid"),
                mid = author?.optLong("mid")?.takeIf { it > 0 } ?: current.mid,
                views = stat?.optLong("view") ?: 0L,duration = arc.optLong("duration"),
                danmaku = stat?.optLong("danmaku",-1)?.takeIf { it >= 0 })
        }
    }.distinctBy { it.bvid }
    if (clips.size < 2 || clips.none { it.bvid == current.bvid }) return null
    return CreatorPlaylist(season.str("title").ifBlank { "视频合集" },clips)
}

data class Comment(
    val author: String, val message: String, val likes: Long = 0,
    val id: Long = 0, val avatar: String = "", val level: Int? = null,
    val timestamp: Long = 0, val location: String = "", val count: Int = 0,
    val preview: List<Comment> = emptyList(), val vip: Boolean = false, val mid: Long = 0,
    val floor: Long? = null, val emotes: Map<String,String> = emptyMap(),
    val mentions: Map<String,Long> = emptyMap(), val liked: Boolean = false,
    val chatKey: String = "", val arrival: Long = 0, val chatSequence: Long = 0,
    val pinned: Boolean = false, val pictures: List<Picture> = emptyList(),
    val linkTitles: Map<String,String> = emptyMap()
)

data class CommentPage(val items: List<Comment>, val total: Int?, val more: Boolean)

private fun parseComment(j: JSONObject, preview: Boolean, root: JSONObject? = null): Comment? {
    val content = j.optJSONObject("content") ?: return null
    val text = content.str("message")
    val pictures = content.optJSONArray("pictures").objects().mapNotNull { image ->
        val url = image.str("img_src").ifBlank { image.str("url") }.ifBlank { image.str("src") }.secureUrl()
        if (url.isEmpty()) return@mapNotNull null
        val w = image.optInt("img_width",image.optInt("width"))
        val h = image.optInt("img_height",image.optInt("height"))
        Picture(url,if (w > 0 && h > 0) w.toFloat()/h else 1f)
    }
    if (text.isBlank() && pictures.isEmpty()) return null
    val member = j.optJSONObject("member")
    val children = if (preview) j.optJSONArray("replies").objects().mapNotNull { parseComment(it, false, j) }
        else emptyList()
    val mentions = buildMap {
        fun add(name: String, mid: Long) {
            val label = "@"+name.removePrefix("@")
            if (name.isNotBlank() && mid > 0 && text.contains(label)) put(label,mid)
        }
        root?.optJSONObject("member")?.let { add(it.str("uname"),it.optLong("mid").takeIf { id -> id > 0 } ?: root.optLong("mid")) }
        content.optJSONArray("members").objects().forEach { add(it.str("uname"),it.optLong("mid")) }
        content.optJSONObject("at_name_to_mid")?.let { mapping ->
            mapping.keys().forEach { name -> add(name,mapping.optLong(name)) }
        }
    }
    return Comment(member?.str("uname").orEmpty(), text, j.optLong("like"), j.optLong("rpid"),
        member?.str("avatar")?.secureUrl().orEmpty(),
        member?.optJSONObject("level_info")?.optInt("current_level", -1)?.takeIf { it >= 0 },
        j.optLong("ctime"), j.optJSONObject("reply_control")?.str("location").orEmpty(),
        maxOf(j.optInt("rcount"), children.size), children, member?.optJSONObject("vip")?.optInt("vipStatus") == 1,
        j.optLong("mid").takeIf { it > 0 } ?: member?.optLong("mid") ?: 0,
        j.optLong("floor").takeIf { it > 0 },
        content.optJSONObject("emote")?.let { entries ->
            entries.keys().asSequence().mapNotNull { key ->
                val url = entries.optJSONObject(key)?.str("url")?.secureUrl().orEmpty()
                if (url.isEmpty() || key.isBlank()) null else key to url
            }.toMap()
        }.orEmpty(),mentions,j.optInt("action",j.optJSONObject("reply_control")?.optInt("action") ?: 0) == 1,
        pictures = pictures, linkTitles = content.linkTitles())
}

private fun JSONObject.linkTitles(): Map<String,String> {
    val jumps = optJSONObject("jump_url") ?: return emptyMap()
    return buildMap {
        jumps.keys().forEach { key ->
            val entry = jumps.optJSONObject(key) ?: return@forEach
            val title = entry.str("title").ifBlank { entry.str("title_v2") }.trim()
            if (title.isNotEmpty() && title != key) put(key,title)
        }
    }
}

internal fun commentPage(data: JSONObject, page: Int, thread: Boolean = false): CommentPage {
    val meta = data.optJSONObject("page")
    val raw = data.optJSONArray("replies").objects()
    val count = meta?.optInt("count", -1)?.takeIf { it >= 0 }
    val total = meta?.optInt("acount", -1)?.takeIf { it >= 0 } ?: count
    val more = raw.isNotEmpty() && (count == null || page * meta.optInt("size", 20).coerceAtLeast(1) < count)
    val root = data.optJSONObject("root")
    val firstPage = page == 1 && !thread && root == null
    val top = if (firstPage) buildList {
        addAll(data.optJSONArray("top_replies").objects())
        data.optJSONObject("upper")?.optJSONObject("top")?.let { add(it) }
        data.optJSONObject("top")?.let { block ->
            block.optJSONObject("upper")?.let { add(it) }
            block.optJSONObject("admin")?.let { add(it) }
            if (block.has("content")) add(block)
        }
        addAll(raw.filter {
            val control = it.optJSONObject("reply_control")
            control?.optBoolean("is_up_top") == true || control?.optInt("is_up_top") == 1
        })
    } else emptyList()
    val seen = mutableSetOf<Long>()
    val items = buildList {
        for (pin in top) {
            val item = parseComment(pin,true) ?: continue
            if (item.id > 0 && seen.add(item.id)) add(item.copy(pinned = true))
        }
        for (row in raw) {
            val item = parseComment(row,true,root) ?: continue
            if (item.id == 0L || seen.add(item.id)) add(item)
        }
    }
    return CommentPage(items,total,more)
}

internal fun tagNames(tags: JSONArray?) = tags.objects().map { it.str("tag_name").trim() }
    .filter(String::isNotEmpty).distinct()

data class VideoInfo(
    val title: String = "", val avatar: String = "", val published: Long = 0,
    val danmaku: Long? = null, val likes: Long? = null, val coins: Long? = null,
    val favorites: Long? = null, val shares: Long? = null, val replies: Long? = null,
    val tags: List<String> = emptyList(), val coinLimit: Int = 2
)

internal fun videoInfo(j: JSONObject): VideoInfo {
    val stats = j.optJSONObject("stat")
    fun count(key: String) = stats?.optLong(key, -1)?.takeIf { it >= 0 }
    return VideoInfo(j.str("title"), j.optJSONObject("owner")?.str("face")?.secureUrl().orEmpty(),
        j.optLong("pubdate"), count("danmaku"), count("like"), count("coin"), count("favorite"),
        count("share"), count("reply"),coinLimit = if (j.optInt("copyright") == 2) 1 else 2)
}
internal fun danmakuFields(clip: Clip, message: String, progress: Long, now: Long): Map<String,String> {
    val body = message.trim()
    require(body.isNotEmpty())
    val fields = mapOf("msg" to body,"mode" to "1","fontsize" to "25","color" to "16777215")
    if (clip.live) return fields + mapOf("roomid" to clip.room.toString(),"rnd" to (now/1000L).toString(),
        "bubble" to "0","room_type" to "0","jumpfrom" to "0","reply_mid" to "0","reply_type" to "0")
    require(clip.cid > 0 && (clip.bvid.isNotBlank() || clip.aid > 0))
    val video = if (clip.bvid.isNotBlank()) "bvid" to clip.bvid else "aid" to clip.aid.toString()
    return fields + mapOf(video,"type" to "1","oid" to clip.cid.toString(),"pool" to "0",
        "progress" to progress.coerceAtLeast(0).toString(),"rnd" to (now*1000L).toString())
}

data class Bullet(val ms: Long, val text: String, val rowKey: Long = 0L,
                  val emotes: Map<String,String> = emptyMap())
data class Detail(val clip: Clip, val parts: List<Clip> = emptyList(), val info: VideoInfo = VideoInfo(),
    val playlist: CreatorPlaylist? = null, val episodeMarks: Map<Long,List<VideoMark>> = emptyMap())
data class Stream(val url: String, val quality: Int, val options: List<Int>, val length: Long,
    val audio: String? = null, val width: Int = 0, val height: Int = 0, val labels: Map<Int,String> = emptyMap(),
    val videoBackup: List<String> = emptyList(), val audioBackup: List<String> = emptyList(),
    val marks: List<VideoMark> = emptyList())

internal fun qualityLabel(q: Int) = when (q) {
    127 -> "8K"
    126 -> "杜比视界"
    125 -> "HDR"
    120 -> "4K"
    116 -> "1080P 60帧"
    112 -> "1080P 高码率"
    80 -> "1080P"
    74 -> "720P 60帧"
    64 -> "720P"
    32 -> "480P"
    16 -> "360P"
    6 -> "240P"
    else -> "默认"
}

internal fun JSONObject.mediaUrl() = str("baseUrl").ifBlank { str("base_url") }.secureUrl()

internal fun JSONObject.backups(): List<String> {
    val list = optJSONArray("backupUrl") ?: optJSONArray("backup_url") ?: return emptyList()
    return (0 until list.length()).map { list.optString(it).secureUrl() }
        .filter { it.isNotBlank() && it != mediaUrl() }.distinct().take(3)
}

internal fun dashStream(data: JSONObject, requested: Int): Stream? {
    val dash = data.optJSONObject("dash") ?: return null
    val video = dash.optJSONArray("video").objects().filter { it.optInt("id") > 0 && it.mediaUrl().isNotEmpty() }
    val qualities = video.map { it.optInt("id") }.distinct().sortedDescending()
    if (qualities.isEmpty()) return null
    val selected = qualities.firstOrNull { it <= requested } ?: qualities.last()
    val track = video.filter { it.optInt("id") == selected }.minBy {
        when (it.optInt("codecid")) { 7 -> 0; 12 -> 1; else -> 2 }
    }
    val audio = dash.optJSONArray("audio").objects().filter { it.mediaUrl().isNotEmpty() }
        .maxByOrNull { it.optInt("bandwidth") } ?: return null
    val labels = data.optJSONArray("support_formats").objects().associate {
        it.optInt("quality") to it.str("new_description").ifBlank { it.str("display_desc") }
    }.filterValues { it.isNotBlank() }
    return Stream(track.mediaUrl(),selected,qualities,0,audio.mediaUrl(),track.optInt("width"),track.optInt("height"),labels,track.backups(),audio.backups())
}
class ServiceError(message: String) : Exception(message)

fun timeLabel(seconds: Long): String {
    val n = seconds.coerceAtLeast(0)
    return buildString(8) {
        if (n >= 3600) append(n / 3600).append(':')
        val minutes = n / 60 % 60
        if (minutes < 10) append('0')
        append(minutes).append(':')
        if (n % 60 < 10) append('0')
        append(n % 60)
    }
}

private fun compactCount(n: Long, unit: Long, suffix: Char): String {
    val tenths = n / (unit / 10) + if (n % (unit / 10) >= unit / 20) 1 else 0
    return "${tenths / 10}.${tenths % 10}$suffix"
}

fun countLabel(n: Long) = when {
    n >= 100_000_000 -> compactCount(n,100_000_000,'亿')
    n >= 10_000 -> compactCount(n,10_000,'万')
    else -> n.toString()
}

fun String.secureUrl() = when {
    startsWith("//") -> "https:$this"
    startsWith("http://") -> "https://" + removePrefix("http://")
    startsWith("https://") -> this
    else -> ""
}

internal fun JSONArray?.objects() = if (this == null) emptyList()
    else (0 until length()).mapNotNull { optJSONObject(it) }

internal fun JSONObject.str(field: String) = optString(field).takeUnless { it == "null" }.orEmpty()

internal fun JSONObject.videoAspect(): Float? {
    val size = optJSONObject("dimension") ?: return null
    val w = size.optInt("width")
    val h = size.optInt("height")
    if (w <= 0 || h <= 0) return null
    val rotate = size.optInt("rotate")
    val swap = rotate == 1 || rotate == 3 || kotlin.math.abs(rotate % 180) == 90
    return if (swap) h.toFloat()/w else w.toFloat()/h
}

internal fun video(j: JSONObject): Clip? {
    val id = j.str("bvid")
    if (!id.startsWith("BV") || j.str("goto") !in listOf("", "av")) return null
    return Clip(j.str("title"), j.optJSONObject("owner")?.str("name").orEmpty(),
        j.str("pic").secureUrl(), id, j.optLong("aid", j.optLong("id")), j.optLong("cid"),
        duration = j.optLong("duration"), views = j.optJSONObject("stat")?.optLong("view") ?: 0,
        info = j.str("desc"), linkTitles = j.linkTitles(), tag = j.str("tname"), mid = j.optJSONObject("owner")?.optLong("mid") ?: 0,
        videoAspect = j.videoAspect(),
        danmaku = j.optJSONObject("stat")?.optLong("danmaku", -1)?.takeIf { it >= 0 })
}

internal fun rooms(data: JSONArray?) = data.objects().mapNotNull {
    val id = it.optLong("roomid",it.optLong("room_id"))
    if (id <= 0 || it.optInt("live_status",1) != 1 || it.optInt("is_ad") == 1) return@mapNotNull null
    val watched = it.optJSONObject("watched_show")?.str("text_small").orEmpty().ifBlank { it.str("text_small") }
    Clip(it.str("title").ifBlank { it.str("uname")+"的直播间" },it.str("uname"),
        it.str("cover").ifBlank { it.str("room_cover") }.ifBlank { it.str("keyframe") }.secureUrl(),
        room = id,views = it.optLong("online"),tag = it.str("area_v2_name").ifBlank { it.str("area_name") },
        mid = it.optLong("uid",it.optLong("mid")),face = it.str("face").secureUrl(),audience = watched)
}

internal data class AirDay(val date: String, val today: Boolean, val weekday: Int, val entries: List<AirEntry>)
internal data class AirEntry(val clip: Clip, val time: String, val released: Boolean)

internal fun seriesCalendar(days: JSONArray?): List<AirDay> = days.objects().map { day ->
    val entries = day.optJSONArray("episodes").objects().mapNotNull { row ->
        val season = row.optLong("season_id")
        val episode = row.optLong("episode_id")
        val released = row.optInt("published") == 1 && episode > 0
        if (!released && season <= 0) return@mapNotNull null
        val clip = Clip(row.str("title"),row.str("pub_index"),
            row.str("cover").ifBlank { row.str("ep_cover") }.secureUrl(),
            episode = if (released) episode else 0, season = season, tag = "番剧")
        AirEntry(clip,row.str("pub_time"),released)
    }.groupBy { if (it.clip.season > 0) "ss:${it.clip.season}" else it.clip.key }
        .values.map { group -> group.lastOrNull { it.released } ?: group.first() }.sortedBy { it.time }
    AirDay(day.str("date"),day.optInt("is_today") == 1,day.optInt("day_of_week"),entries)
}

internal fun streamCandidates(data: JSONObject): List<String> {
    val first = data.optJSONArray("durl")?.optJSONObject(0) ?: return emptyList()
    val backups = first.optJSONArray("backup_url") ?: first.optJSONArray("backupUrl")
    return buildList {
        add(first.str("url").secureUrl())
        if (backups != null) for (i in 0 until backups.length()) add(backups.optString(i).secureUrl())
    }.filter { it.isNotBlank() }.distinct().take(4)
}

internal fun stream(data: JSONObject, live: Boolean): Stream {
    val links = data.optJSONArray("durl").objects()
    if (!live && links.size > 1) throw ServiceError("当前片源包含多个分段，暂时无法播放")
    val url = streamCandidates(data).firstOrNull().orEmpty()
    if (url.isBlank()) throw ServiceError("当前内容没有可用的播放源")
    val quality = data.optInt("quality")
    val choices = data.optJSONArray("accept_quality")
    val available = (0 until (choices?.length() ?: 0)).map { choices!!.optInt(it) }
        .filter { it > 0 && it <= quality }
    return Stream(url, quality, (available + quality).distinct(), links.first().optLong("size"))
}

internal fun recentJson(items: List<Clip>) = JSONArray().apply {
    items.take(50).forEach { put(clipJson(it)) }
}.toString()

internal fun clipJson(c: Clip) = JSONObject().apply {
        put("title",c.title); put("author",c.author); put("cover",c.cover); put("bvid",c.bvid)
        put("aid",c.aid); put("cid",c.cid); put("room",c.room); put("episode",c.episode)
        put("mid",c.mid); put("danmaku",c.danmaku); put("season",c.season); put("cinema",c.cinema)
        put("duration",c.duration); put("views",c.views)
        put("view_at",c.viewedAt); put("history_ms",c.historyMs); put("season_type",c.seasonType)
}

internal fun readRecent(json: String) = runCatching {
    JSONArray(json).objects().map(::readClip)
}.getOrDefault(emptyList())

internal fun readClip(it: JSONObject) =
        Clip(it.str("title"),it.str("author"),it.str("cover"),it.str("bvid"),it.optLong("aid"),
            it.optLong("cid"),it.optLong("room"),it.optLong("episode"),it.optLong("duration"),it.optLong("views"),
            mid = it.optLong("mid"), danmaku = it.optLong("danmaku", -1).takeIf { n -> n >= 0 }, season = it.optLong("season"), cinema = it.optBoolean("cinema"),
            viewedAt = it.optLong("view_at"),seasonType = it.optInt("season_type"),historyMs = if (it.has("history_ms")) it.optLong("history_ms") else null)


/** Bilibili web playback uses the two public image names returned by the navigation API. */
internal fun videoQuery(params: Map<String,String>, images: JSONObject, timestamp: Long): String? {
    fun stem(name: String) = images.str(name).substringAfterLast('/').substringBefore('.')
    val pair = stem("img_url") + stem("sub_url")
    if (pair.length < 64) return null
    val order = intArrayOf(46,47,18,2,53,8,23,32,15,50,10,31,58,3,45,35,
        27,43,5,49,33,9,42,19,29,28,14,39,12,38,41,13)
    val salt = buildString { order.forEach { append(pair[it]) } }
    val query = (params + ("wts" to timestamp.toString())).toSortedMap().entries.joinToString("&") {
        val value = it.value.filterNot { c -> c in "!'()*" }
        it.key + "=" + java.net.URLEncoder.encode(value,"UTF-8").replace("+","%20")
    }
    val digest = java.security.MessageDigest.getInstance("MD5").digest((query+salt).encodeToByteArray())
    return query + "&w_rid=" + digest.joinToString("") { "%02x".format(it) }
}
