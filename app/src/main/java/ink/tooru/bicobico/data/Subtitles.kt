package ink.tooru.bicobico.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONObject
import kotlin.math.roundToLong

internal data class SubtitleTrack(val label: String, val url: String, val language: String)

internal fun List<SubtitleTrack>.preferredTrack(language: String): SubtitleTrack? {
    fun base(code: String) = code.removePrefix("ai-").substringBefore('-')
    return firstOrNull { it.language == language }
        ?: firstOrNull { base(it.language) == base(language) }
        ?: firstOrNull()
}

internal data class SubtitleCue(val start: Long, val end: Long, val text: String)
internal data class PartSubtitles(val cid: Long, val tracks: List<SubtitleTrack>)

internal fun subtitleTracks(data: JSONObject): List<SubtitleTrack> {
    val list = data.optJSONObject("subtitle")?.optJSONArray("subtitles") ?: return emptyList()
    return buildList {
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val raw = item.optString("subtitle_url").trim()
            val url = (if (raw.startsWith("//")) "https:$raw" else raw).toHttpUrlOrNull() ?: continue
            val language = item.optString("lan")
            val label = item.optString("lan_doc").ifBlank { language.ifBlank { "字幕 ${i+1}" } }
            val ai = language.startsWith("ai-") && !label.contains("AI",true) && "自动" !in label
            add(SubtitleTrack(if (ai) "$label · AI" else label,url.newBuilder().scheme("https").build().toString(),language.ifBlank { label }))
        }
    }.distinctBy { it.url }
}

internal fun subtitleCues(data: JSONObject): List<SubtitleCue> {
    val body = data.optJSONArray("body") ?: return emptyList()
    return buildList {
        for (i in 0 until body.length()) {
            val line = body.optJSONObject(i) ?: continue
            val from = line.optDouble("from") * 1000
            val to = line.optDouble("to") * 1000
            val text = (line.opt("content") as? String)?.trim().orEmpty()
            if (!from.isFinite() || !to.isFinite() || from < 0 || text.isEmpty()) continue
            if (to.roundToLong() > from.roundToLong()) add(SubtitleCue(from.roundToLong(),to.roundToLong(),text))
        }
    }.sortedBy { it.start }
}

// Seek in either direction. Prefix end times let us stop scanning even for overlapping dialogue.
internal class SubtitleTimeline(private val cues: List<SubtitleCue>) {
    private val ends = LongArray(cues.size).also { a ->
        cues.forEachIndexed { i, cue -> a[i] = maxOf(if (i == 0) 0L else a[i-1],cue.end) }
    }
    fun at(ms: Long): String {
        var low = 0
        var high = ends.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (ends[mid] <= ms) low = mid + 1 else high = mid
        }
        return buildString {
            for (i in low until cues.size) {
                val cue = cues[i]
                if (cue.start > ms) break
                if (cue.end > ms) {
                    if (isNotEmpty()) appendLine()
                    append(cue.text)
                }
            }
        }
    }
}

internal suspend fun SubtitleTrack.download() = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(url).header("User-Agent",Bili.WEB_UA)
        .header("Referer","https://www.bilibili.com/").build()
    Bili.client.newCall(request).execute().use { response ->
        check(response.isSuccessful)
        val cues = subtitleCues(JSONObject(checkNotNull(response.body).string()))
        check(cues.isNotEmpty())
        SubtitleTimeline(cues)
    }
}
