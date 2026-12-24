package ink.tooru.bicobico.data

import org.json.JSONObject
import java.net.URLEncoder

import ink.tooru.bicobico.domain.model.*

private fun String.plain() = replace(Regex("<[^>]*>"),"").replace("&amp;","&")
    .replace("&lt;","<").replace("&gt;",">").replace("&quot;","\"").trim()

internal fun searchResults(data: JSONObject,kind: SearchKind,page: Int): Results {
    val rows = data.optJSONArray("result").objects()
    val hits = rows.mapNotNull { r ->
        val title = r.str("title").plain()
        when (kind) {
            SearchKind.USER -> {
                val id = r.optLong("mid")
                if (id <= 0) null else SearchHit(null,id,r.str("uname").plain(),r.str("upic").secureUrl(),
                    "${countLabel(r.optLong("fans"))} 粉丝    ${r.optLong("videos")} 投稿")
            }
            SearchKind.LIVE -> {
                val room = r.optLong("roomid")
                if (room <= 0) null else SearchHit(Clip(title,r.str("uname").plain(),
                    r.str("user_cover").ifBlank { r.str("cover") }.secureUrl(),room = room,
                    views = r.optLong("online"),mid = r.optLong("uid")))
            }
            SearchKind.SERIES,SearchKind.FILM -> {
                val season = r.optLong("season_id")
                if (season<=0) null else SearchHit(Clip(title,r.str("index_show").ifBlank { r.str("styles") },
                    r.str("cover").secureUrl(),season = season,cinema = kind == SearchKind.FILM,tag = r.str("season_type_name")))
            }
            SearchKind.VIDEO -> {
                val bv = r.str("bvid")
                if (!bv.startsWith("BV")) null else SearchHit(Clip(title,r.str("author").plain(),r.str("pic").secureUrl(),
                    bv,aid = r.optLong("aid"),mid = r.optLong("mid"),views = r.optLong("play"),
                    duration = r.str("duration").split(':').fold(0L) { sum,n -> sum*60+(n.toLongOrNull() ?: 0) },
                    danmaku = r.optLong("video_review")))
            }
        }
    }.distinctBy { it.key }
    return Results(hits,rows.isNotEmpty() && page < data.optInt("numPages",if (rows.size>=20) page+1 else page))
}

internal interface SearchRepository {
    suspend fun lookup(term: String,kind: SearchKind,page: Int,order: String): Results
}

internal class RemoteSearchRepository(private val account: Account) : SearchRepository {
    override suspend fun lookup(term: String,kind: SearchKind,page: Int,order: String): Results = with(account) {
        // A complete BV number already identifies one video. Use the same detail lookup as playback.
        if (kind == SearchKind.VIDEO && Regex("BV[0-9A-Za-z]{10}").matches(term.trim())) {
            if (page != 1) return@with Results(emptyList(),false)
            val clip = Bili.details(Clip("","","",term.trim())).clip
            return@with Results(listOf(SearchHit(clip)),false)
        }
        val params = mutableMapOf("keyword" to term.trim(),"search_type" to kind.api,"page" to page.toString(),
            "page_size" to "20","platform" to "pc","web_location" to "1430654")
        if (kind == SearchKind.VIDEO && order.isNotEmpty()) params["order"] = order
        // Guest sessions have no saved navigation context when a voice search is the first action.
        val query = profileQuery(params)
        searchResults(read("/x/web-interface/wbi/search/type?$query"),kind,page)
    }
}

internal suspend fun Account.suggestions(term: String): List<String> {
    val data = read("/x/web-interface/suggest?term="+URLEncoder.encode(term,"UTF-8")+"&highlight=0")
    return data.optJSONObject("result")?.optJSONArray("tag").objects()
        .map { it.str("value").ifBlank { it.str("name") }.plain() }.filter { it.isNotBlank() }.distinct().take(9)
}
