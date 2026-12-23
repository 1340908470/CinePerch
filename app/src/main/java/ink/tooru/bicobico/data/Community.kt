package ink.tooru.bicobico.data

import org.json.JSONArray
import org.json.JSONObject

enum class SeriesSort(val label: String, val type: Int, val order: Int) {
    HOT("人气榜", 1, 2), NEW("最近更新", 1, 0), SCORE("高分榜", 1, 4), DOMESTIC("国创", 4, 2), FREE("免费",1,2)
}

internal fun seasonCards(items: JSONArray?) = items.objects().mapNotNull { item ->
    val season = item.optLong("season_id")
    if (season <= 0 || item.str("title").isBlank()) return@mapNotNull null
    val label = item.str("progress").ifBlank { item.str("index_show") }
        .ifBlank { item.optJSONObject("new_ep")?.str("index_show").orEmpty() }
        .ifBlank { item.str("subTitle") }
    val score = item.str("score").toDoubleOrNull()?.takeIf { it > 0 }?.let { "${it} 分" }
    Clip(item.str("title"),label,item.str("cover").secureUrl(),season = season,
        tag = item.str("order").ifBlank { score.orEmpty() },badge = item.str("badge"),
        cinema = item.optInt("season_type") in setOf(2,3,5,7))
}.distinctBy { it.season }

internal data class CreatorCard(val name: String, val avatar: String, val signature: String, val fans: Long,
    val videos: Long, val following: Boolean,val follows: Long = 0,val likes: Long = 0,val level: Int = 0,
    val banner: String = "",val verified: String = "")

internal suspend fun Account.creator(mid: Long): CreatorCard {
    val data = read("/x/web-interface/card?mid=$mid&photo=true")
    val c = data.getJSONObject("card")
    return CreatorCard(c.str("name"), c.str("face").secureUrl(), c.str("sign"),
        c.optLong("fans"), data.optLong("archive_count"), data.optBoolean("following"),c.optLong("attention"),
        data.optLong("like_num"),c.optJSONObject("level_info")?.optInt("current_level") ?: 0,
        data.optJSONObject("space")?.str("l_img")?.secureUrl().orEmpty(),
        c.optJSONObject("Official")?.str("title").orEmpty())
}

internal suspend fun Account.comments(oid: Long, page: Int, newest: Boolean, root: Long, type: Int): CommentPage {
    val endpoint = if (root == 0L) "reply?sort=${if (newest) 0 else 2}" else "reply/reply?root=$root"
    return commentPage(read("/x/v2/$endpoint&type=$type&oid=$oid&pn=$page&ps=20"),page,thread = root != 0L)
}

internal fun likeFields(oid: Long, type: Int, rpid: Long, like: Boolean): Map<String,String> {
    require(oid > 0 && type > 0 && rpid > 0)
    return mapOf("oid" to oid.toString(), "type" to type.toString(), "rpid" to rpid.toString(),
        "action" to if (like) "1" else "0")
}

internal fun commentFields(aid: Long, message: String, root: Long, parent: Long, type: Int = 1): Map<String,String> {
    require(aid > 0 && message.isNotBlank() && message.length <= 1000 && (parent == 0L) == (root == 0L))
    return mapOf("type" to type.toString(), "oid" to aid.toString(), "message" to message.trim(),
        "root" to root.toString(), "parent" to parent.toString(), "plat" to "1")
}

internal suspend fun Account.relation(mid: Long, act: Int) {
    require(mid > 0 && mid != user?.id && act in setOf(1, 2, 5, 6))
    submit("/x/relation/modify", mapOf("fid" to mid.toString(), "act" to act.toString(), "re_src" to "11"))
    if (act == 5 || act == 6) blocked(mid,act == 5)
}

internal suspend fun Account.later(aid: Long, remove: Boolean) {
    require(aid > 0)
    if (remove) submit("/x/v2/history/toview/v2/dels", mapOf("resources" to aid.toString()))
    else submit("/x/v2/history/toview/add", mapOf("aid" to aid.toString()))
    watchLaterIds = if (remove) watchLaterIds - aid else watchLaterIds + aid
}

internal enum class Inbox(val label: String, val path: String) {
    REPLY("回复我的","reply"), AT("@我","at"), LIKE("收到的赞","like"), SYSTEM("系统通知","sys_msg"), PRIVATE("私信","private")
}
internal suspend fun Account.unread(): Int {
    val j = get("/x/msgfeed/unread?platform=web&build=0&mobi_app=web")
    val social = listOf("reply","at","like","sys_msg","up").sumOf { j.optInt(it).coerceAtLeast(0) }
    val privateCount = try {
        val d = messageData("https://api.vc.bilibili.com/session_svr/v1/session_svr/single_unread")
        d.optInt("follow_unread") + d.optInt("unfollow_unread")
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { 0 }
    return social + privateCount
}

internal fun feedbackFields(clip: Clip,reason: Int): Map<String,String> {
    require(reason in setOf(1,4) && clip.aid > 0 && clip.mid > 0 && clip.recommendationTrack != null)
    return mapOf("app_id" to "100","platform" to "5","from_spmid" to "","spmid" to "333.1007.0.0",
        "goto" to "av","id" to clip.aid.toString(),"mid" to clip.mid.toString(),
        "track_id" to clip.recommendationTrack,"feedback_page" to "1","reason_id" to reason.toString())
}

internal fun recommendationPath(index: Int, more: Boolean): String {
    val type = when { more -> 4; index == 0 -> 0; else -> 3 }
    return "/x/web-interface/index/top/feed/rcmd?ps=20&plat=1&feed_version=V1" +
        "&fresh_type=$type&fresh_idx=$index&fresh_idx_1h=$index"
}

internal suspend fun Account.recommendations(index: Int, more: Boolean): List<Clip> {
    val path = recommendationPath(index,more)
    val personal = user != null
    val data = if (personal) get(path) else read(path)
    val cards = data.optJSONArray("item").objects().mapNotNull { item ->
        video(item)?.copy(recommendationTrack = item.str("track_id").ifBlank { data.str("track_id") })
    }.distinctBy { it.key }
    android.util.Log.i("CinePerch","Recommendations signedIn=$personal index=$index more=$more count=${cards.size}")
    if (cards.isEmpty() && !more) throw ServiceError("暂时没有推荐内容，请重试")
    return cards
}

internal fun mergePage(channel: Channel, page: Int, previous: List<Clip>, incoming: List<Clip>,
                       index: PageIndex<Clip,String> = PageIndex { it.key }): List<Clip> = when {
    page > 1 -> index.append(previous,incoming)
    channel == Channel.HOME -> (incoming.asSequence() + previous.asSequence()).distinctBy { it.key }.take(200).toList()
    else -> incoming.distinctBy { it.key }
}

internal suspend fun Account.contributions(mid: Long,page: Int,order: String): List<Clip> =
    submissions(mid,page,order).map { it.clip }

internal data class Submission(val clip: Clip, val published: Long, val description: String, val replies: Long?)

internal suspend fun Account.submissions(mid: Long,page: Int,order: String): List<Submission> {
    val params = mapOf("mid" to mid.toString(),"pn" to page.toString(),"ps" to "30","order" to order,
        "tid" to "0","platform" to "web","web_location" to "333.1387","order_avoided" to "true")
    val query = profileQuery(params)
    val data = read("/x/space/wbi/arc/search?$query")
    return data.optJSONObject("list")?.optJSONArray("vlist").objects().mapNotNull { v ->
        val bv = v.str("bvid").takeIf { it.startsWith("BV") } ?: return@mapNotNull null
        val clip = Clip(v.str("title"),v.str("author"),v.str("pic").secureUrl(),bv,aid = v.optLong("aid"),mid = mid,
            views = v.optLong("play"),danmaku = v.optLong("video_review"),
            duration = v.str("length").split(':').fold(0L) { sum,n -> sum*60+(n.toLongOrNull() ?: 0L) })
        Submission(clip,v.optLong("created"),v.str("description"),v.optLong("comment",-1).takeIf { it >= 0 })
    }
}
