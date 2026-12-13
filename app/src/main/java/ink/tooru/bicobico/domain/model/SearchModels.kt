package ink.tooru.bicobico.domain.model

import ink.tooru.bicobico.data.Clip

internal enum class SearchKind(val title: String,val api: String) {
    VIDEO("视频","video"), SERIES("番剧","media_bangumi"), FILM("影视","media_ft"),
    USER("用户","bili_user"), LIVE("直播","live_room")
}
internal data class SearchHit(val clip: Clip?, val mid: Long = 0, val name: String = "",
    val face: String = "", val label: String = "") {
    val key get() = clip?.key ?: "creator:$mid"
}
internal data class Results(val entries: List<SearchHit>,val more: Boolean)
