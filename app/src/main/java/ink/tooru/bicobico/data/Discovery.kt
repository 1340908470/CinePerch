package ink.tooru.bicobico.data

import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

internal const val LIVE_API = "https://api.live.bilibili.com"
internal const val LIVE_FOLLOW = "/xlive/web-ucenter/user/following"
internal const val LIVE_PLAY = "/xlive/web-room/v2/index/getRoomPlayInfo"
internal const val LIVE_INDEX = "/xlive/web-interface/v1/index/getList"
internal const val LIVE_HOME = "推荐"
internal const val LIVE_FOLLOWED = "我的关注"

internal fun liveGroups(data: JSONObject): Map<String,List<Clip>> {
    val groups = linkedMapOf<String,MutableList<Clip>>()
    val featured = rooms(data.optJSONArray("recommend_room_list")).toMutableList()
    for (module in data.optJSONArray("room_list").objects()) {
        val title = module.optJSONObject("module_info")?.str("title").orEmpty()
        val items = rooms(module.optJSONArray("list"))
        if (items.isEmpty()) continue
        if (title.isBlank() || title.contains("推荐")) featured.addAll(items)
        else groups.getOrPut(title) { mutableListOf() }.addAll(items)
    }
    // Interleave sections so the first screen never consists entirely of one category.
    val mixed = groups.values.flatMap { list -> list.withIndex() }.sortedBy { it.index }.map { it.value }
    return linkedMapOf(LIVE_HOME to (featured + mixed).distinctBy { it.room }) +
        groups.mapValues { (_,items) -> items.distinctBy { it.room } }
}

internal suspend fun Account.liveDirectory(): Map<String,List<Clip>> {
    val data = liveRead(LIVE_INDEX,"platform=web")
    return liveGroups(data).also {
        if (it[LIVE_HOME].isNullOrEmpty()) throw ServiceError("暂时没有可用的直播推荐")
    }
}

internal suspend fun Account.followedLive(page: Int): List<Clip> {
    if (user == null) throw ServiceError("登录后可查看正在直播的关注主播")
    val data = liveRead(LIVE_FOLLOW,"page=$page&page_size=30&ignoreRecord=1&hit_ab=true")
    return rooms(data.optJSONArray("list")).distinctBy { it.room }
}

internal fun liveQualityLabel(q: Int) = when(q) {
    80 -> "流畅"
    150 -> "高清"
    250 -> "超清"
    400 -> "蓝光"
    10000 -> "原画"
    15000 -> "蓝光 HDR"
    20000 -> "4K"
    30000 -> "杜比"
    else -> "自动"
}

internal fun liveStream(data: JSONObject): Stream? {
    val play = data.optJSONObject("playurl_info")?.optJSONObject("playurl") ?: return null
    val labels = play.optJSONArray("g_qn_desc").objects().associate { it.optInt("qn") to it.str("desc") }
    val choices = mutableListOf<Stream>()
    val formats = play.optJSONArray("stream").objects().filter { it.str("protocol_name") == "http_hls" }
        .flatMap { it.optJSONArray("format").objects() }.sortedBy { it.str("format_name") != "ts" }
    for (format in formats) {
        for (codec in format.optJSONArray("codec").objects().sortedBy { it.str("codec_name") != "avc" }) {
            if (codec.str("codec_name") !in listOf("avc","hevc")) continue
            val base = codec.str("base_url")
            val urls = codec.optJSONArray("url_info").objects().mapNotNull { info ->
                val host = info.str("host").secureUrl()
                if (host.isBlank() || base.isBlank()) null else host + base + info.str("extra")
            }.distinct()
            val qn = codec.optInt("current_qn")
            if (urls.isEmpty() || qn <= 0) continue
            val accepted = codec.optJSONArray("accept_qn") ?: JSONArray()
            val options = ((0 until accepted.length()).map { accepted.optInt(it) } + qn)
                .filter { it > 0 }.distinct().sortedDescending()
            choices.add(Stream(urls.first(),qn,options,0,labels = options.associateWith {
                labels[it].orEmpty().ifBlank { liveQualityLabel(it) }
            },videoBackup = urls.drop(1)))
        }
    }
    val first = choices.firstOrNull() ?: return null
    return first.copy(videoBackup = (first.videoBackup + choices.drop(1).filter { it.quality == first.quality }
        .map { it.url }).distinct().take(3))
}

internal suspend fun Account.livePlayback(room: Long, quality: Int): Stream {
    val fields = mapOf("room_id" to room.toString(),"protocol" to "0,1","format" to "0,1,2",
        "codec" to "0,1","qn" to quality.toString(),"platform" to "web","ptype" to "8","web_location" to "444.8")
    val query = webQuery(fields) ?: fields.entries.joinToString("&") { it.key + "=" + it.value }
    val data = try { liveRead(LIVE_PLAY,query) }
        catch (e: CancellationException) { throw e }
        catch (e: SignedOut) { throw e }
        catch (_: java.io.IOException) { null }
    if (data?.optInt("live_status",1) == 0) throw ServiceError("主播暂未开播")
    data?.let { liveStream(it) }?.let { return it }
    val legacy = liveRead("/room/v1/Room/playUrl","cid=$room&platform=h5&quality=$quality")
    val urls = legacy.optJSONArray("durl").objects().map { it.str("url").secureUrl() }.filter(String::isNotBlank)
    if (urls.isEmpty()) throw ServiceError("直播间暂未提供可播放的线路")
    val actual = legacy.optInt("current_qn",legacy.optInt("current_quality",quality))
    return Stream(urls.first(),actual,listOf(actual),0,labels = mapOf(actual to liveQualityLabel(actual)),
        videoBackup = urls.drop(1))
}

internal enum class CinemaCategory(val label: String,val index: Int) {
    ALL("全部",102), MOVIE("电影",2), TV("电视剧",5), DOCUMENTARY("纪录片",3), SHOW("综艺",7), FOLLOW("我的追剧",-1)
}

internal data class FilterOption(val id: String,val label: String)
internal data class CinemaFilter(val field: String,val label: String,val values: List<FilterOption>)

internal fun cinemaFilters(data: JSONObject): List<CinemaFilter> = buildList {
    val order = data.optJSONArray("order").objects().map { FilterOption(it.str("field"),it.str("name")) }
    if (order.isNotEmpty()) add(CinemaFilter("order","排序",order))
    for (item in data.optJSONArray("filter").objects()) {
        val field = item.str("field")
        if (!field.matches(Regex("[a-z_]+"))) continue
        val values = item.optJSONArray("values").objects().map { FilterOption(it.str("keyword"),it.str("name")) }
            .filter { it.id.isNotEmpty() && it.label.isNotEmpty() }
        if (values.isNotEmpty()) add(CinemaFilter(field,item.str("name"),values))
    }
}

internal suspend fun Account.cinemaPage(category: CinemaCategory, filters: Map<String,String>, page: Int): List<Clip> {
    val data = if (category == CinemaCategory.FOLLOW) {
        val me = user ?: throw ServiceError("登录后可查看我的追剧")
        get("/x/space/bangumi/follow/list?type=2&vmid=${me.id}&pn=$page&ps=24")
    } else {
        val params = (mapOf("order" to "2") + filters).entries.joinToString("&") {
            it.key + "=" + URLEncoder.encode(it.value,"UTF-8")
        }
        read("/pgc/season/index/result?index_type=${category.index}&type=0&sort=0&page=$page&pagesize=24&$params")
    }
    return seasonCards(data.optJSONArray("list")).map { it.copy(cinema = true) }
}
