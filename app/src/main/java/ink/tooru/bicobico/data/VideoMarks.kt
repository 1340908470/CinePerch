package ink.tooru.bicobico.data

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.roundToLong

enum class MarkSource(val label: String) { UP("UP 主"), OFFICIAL("官方"), COMMUNITY("空降助手") }
enum class MarkKind(val label: String, val category: String = "") {
    CHAPTER("章节"), POINT("看点"),
    INTRO("片头","intro"), OUTRO("片尾","outro"), SPONSOR("推广","sponsor"),
    SELF("自我推广","selfpromo"), INTERACTION("互动","interaction"), RECAP("回顾","preview"),
    FILLER("闲聊","filler"), MUSIC("非音乐片段","music_offtopic"), HIGHLIGHT("高光","poi_highlight"),
    FULL("全片标签");

    val credits get() = this == INTRO || this == OUTRO
}

// Half-open media milliseconds. Point markers and full-video tags are never skip candidates.
data class VideoMark(val source: MarkSource, val kind: MarkKind, val start: Long, val end: Long,
                     val title: String = kind.label) {
    val skippable get() = source != MarkSource.UP && kind != MarkKind.HIGHLIGHT && kind != MarkKind.FULL
    operator fun contains(ms: Long) = ms >= start && ms < end
}

private fun ms(seconds: Double): Long? =
    seconds.takeIf { it.isFinite() && it >= 0 && it <= Int.MAX_VALUE }?.let { (it*1000).roundToLong() }

internal fun parseChapters(data: JSONObject): List<VideoMark> {
    val points = data.optJSONArray("view_points").objects()
        .mapNotNull { point -> ms(point.optDouble("from"))?.let { it to point } }
        .sortedBy { it.first }
    return points.mapIndexed { index, (start, point) ->
        val kind = if (point.optInt("type") == 2) MarkKind.POINT else MarkKind.CHAPTER
        val end = ms(point.optDouble("to"))?.takeIf { it > start }
            ?: points.getOrNull(index+1)?.first?.takeIf { it > start } ?: Long.MAX_VALUE
        VideoMark(MarkSource.UP,kind,start,end,point.str("content").ifBlank { point.str("title").ifBlank { kind.label } })
    }.distinct()
}

internal fun List<VideoMark>.chapterAt(ms: Long) = lastOrNull { it.source == MarkSource.UP && ms in it }

internal data class PartChapters(val bvid: String,val cid: Long,val marks: List<VideoMark>)

// Resume can select another part. Never reuse view_points for the originally requested CID there.
internal suspend fun chaptersFor(clip: Clip, cached: PartChapters?,
                                 load: suspend (Clip) -> JSONObject): List<VideoMark> {
    if (clip.live || clip.cid <= 0 || clip.episode != 0L) return emptyList()
    if (cached?.bvid == clip.bvid && cached.cid == clip.cid) return cached.marks
    return parseChapters(load(clip))
}

private fun official(kind: MarkKind, from: Double, to: Double): VideoMark? {
    val start = ms(from) ?: return null
    val end = ms(to) ?: return null
    return if (end > start) VideoMark(MarkSource.OFFICIAL,kind,start,end) else null
}

internal fun seasonMarks(episode: JSONObject): List<VideoMark> {
    val skip = episode.optJSONObject("skip") ?: return emptyList()
    return listOf("op" to MarkKind.INTRO,"ed" to MarkKind.OUTRO).mapNotNull { (key,kind) ->
        val range = skip.optJSONObject(key)
        val pair = skip.optJSONArray(key)
        when {
            range != null -> official(kind,range.optDouble("start"),range.optDouble("end"))
            pair != null -> official(kind,pair.optDouble(0),pair.optDouble(1))
            else -> null
        }
    }
}

internal fun streamMarks(info: JSONObject): List<VideoMark> =
    info.optJSONArray("clip_info_list").objects().mapNotNull {
        val kind = when (it.str("clipType").ifEmpty { it.str("clip_type") }.uppercase()) {
            "CLIP_TYPE_OP", "OP", "1" -> MarkKind.INTRO
            "CLIP_TYPE_ED", "ED", "2" -> MarkKind.OUTRO
            else -> return@mapNotNull null
        }
        official(kind,it.optDouble("start"),it.optDouble("end"))
    }.distinctBy { it.kind }

internal fun communityMarks(groups: JSONArray, bvid: String, cid: Long): List<VideoMark> {
    if (cid <= 0 || bvid.isBlank()) return emptyList()
    return groups.objects().filter { it.str("videoID") == bvid }.flatMap { group ->
        group.optJSONArray("segments").objects().mapNotNull { item ->
            val part = item.str("cid").ifBlank { group.str("cid") }
            if (part != cid.toString()) return@mapNotNull null
            val category = MarkKind.entries.firstOrNull { it.category.isNotEmpty() && it.category == item.str("category") }
            val kind = when (item.str("actionType")) {
                "full" -> MarkKind.FULL
                "poi" -> MarkKind.HIGHLIGHT
                "skip" -> category ?: return@mapNotNull null
                else -> return@mapNotNull null
            }
            if (kind == MarkKind.FULL) return@mapNotNull VideoMark(MarkSource.COMMUNITY,kind,0,0,
                "全片标签 · " + (category?.label ?: item.str("category")))
            val range = item.optJSONArray("segment") ?: return@mapNotNull null
            val start = ms(range.optDouble(0)) ?: return@mapNotNull null
            val end = if (kind == MarkKind.HIGHLIGHT) start else
                ms(range.optDouble(1))?.takeIf { it > start } ?: return@mapNotNull null
            VideoMark(MarkSource.COMMUNITY,kind,start,end)
        }
    }.distinct().sortedBy { it.start }
}

// No Account, Bili request headers, cookies, redirects, telemetry or vote endpoint.
internal object CommunityLookup {
    private const val MAX_RESPONSE_BYTES = 2L * 1024 * 1024
    private val client by lazy {
        OkHttpClient.Builder().followRedirects(false).callTimeout(5,TimeUnit.SECONDS).build()
    }

    fun request(bvid: String, endpoint: HttpUrl = CommunitySource.default.endpoint): Request {
        val digest = MessageDigest.getInstance("SHA-256").digest(bvid.toByteArray())
        val prefix = "%02x%02x".format(digest[0],digest[1])
        val categories = MarkKind.entries.map { it.category }.filter { it.isNotEmpty() }
        val url = endpoint.newBuilder().addPathSegment(prefix)
            .addQueryParameter("categories",JSONArray(categories).toString())
            .addQueryParameter("actionTypes","[\"skip\",\"poi\",\"full\"]").build()
        return Request.Builder().url(url).build()
    }

    // Share the existing five-second lookup budget. A valid empty response is
    // conclusive, whereas null indicates transport, HTTP or decoding failure.
    suspend fun load(endpoints: List<HttpUrl>, query: suspend (HttpUrl) -> List<VideoMark>?): List<VideoMark> {
        for (endpoint in endpoints) {
            val marks = withTimeoutOrNull(5000L / endpoints.size) { query(endpoint) }
            if (marks != null) return marks
        }
        return emptyList()
    }

    suspend fun query(clip: Clip, endpoint: HttpUrl): List<VideoMark>? =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request(clip.bvid,endpoint))
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resume(null)

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        response.use {
                            val body = it.body
                            if (!it.isSuccessful || body == null || body.source().request(MAX_RESPONSE_BYTES + 1)) null
                            else communityMarks(JSONArray(body.string()),clip.bvid,clip.cid)
                        }
                    } catch (_: Exception) { null }
                    continuation.resume(result)
                }
            })
        }
}
