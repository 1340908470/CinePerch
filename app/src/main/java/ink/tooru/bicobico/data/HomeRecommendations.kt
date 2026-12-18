package ink.tooru.bicobico.data

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

internal fun twoScreenCount(width: Int, height: Int, cardWidth: Int, cardHeight: Int, gap: Int): Int {
    if (minOf(width,height,cardWidth,cardHeight) <= 0) return 0
    val columns = ((width + gap) / (cardWidth + gap).toFloat()).roundToInt().coerceAtLeast(1)
    val rows = (2 * height + cardHeight + gap - 1) / (cardHeight + gap)
    return columns * rows
}

internal data class HomeRecommendations(val cards: List<Clip>, val nextIndex: Int) {
    fun encode(): String = JSONObject().apply {
        put("next",nextIndex)
        put("cards",JSONArray().apply {
            cards.forEach { card ->
                put(clipJson(card).apply {
                    put("info",card.info)
                    put("tag",card.tag)
                    put("track",card.recommendationTrack)
                    put("aspect",card.videoAspect?.toDouble())
                    put("links",JSONObject(card.linkTitles))
                })
            }
        })
    }.toString()

    companion object {
        fun decode(raw: String?): HomeRecommendations? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val root = JSONObject(raw)
                val next = root.getInt("next")
                val cards = root.getJSONArray("cards").objects().map { item ->
                    val links = item.getJSONObject("links")
                    readClip(item).copy(
                        info = item.str("info"), tag = item.str("tag"),
                        recommendationTrack = if (item.has("track")) item.getString("track") else null,
                        videoAspect = item.optDouble("aspect").toFloat().takeIf { it.isFinite() && it > 0 },
                        linkTitles = links.keys().asSequence().associateWith { links.getString(it) }
                    )
                }
                require(next > 0 && cards.isNotEmpty() && cards.all { it.bvid.startsWith("BV") && it.title.isNotBlank() })
                HomeRecommendations(cards.distinctBy { it.key },next)
            }.getOrNull()
        }
    }
}
