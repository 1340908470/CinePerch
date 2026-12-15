package ink.tooru.bicobico.content

import ink.tooru.bicobico.data.Clip
import ink.tooru.bicobico.data.Post

internal val Clip.cardKind get() = when {
    live -> "直播"
    cinema -> "影视"
    episode > 0 || season > 0 -> "番剧"
    else -> "视频"
}

internal val Clip.cardId get() = when {
    live -> "房间号 $room"
    episode > 0 -> "EP$episode"
    season > 0 -> "SS$season"
    bvid.isNotBlank() -> bvid
    aid > 0 -> "av$aid"
    else -> ""
}

internal val Post.cardClip: Clip get() {
    val media = video
    if (submission && media != null) return media.copy(face = media.face.ifBlank { avatar })
    val title = article.ifBlank { text }.ifBlank { media?.title.orEmpty() }.ifBlank { "$author 的动态" }
    return Clip(title,author,pictures.firstOrNull()?.url ?: media?.cover.orEmpty(),face = avatar)
}

internal val Post.cardText: String get() {
    fun Post.summary() = listOf(article,text,video?.title.orEmpty())
        .filter(String::isNotBlank).distinct().joinToString("\n")
    val quoted = original?.let { "@${it.author}：${it.summary()}" }.orEmpty()
    return listOf(summary(),quoted).filter(String::isNotBlank).joinToString("\n").ifBlank { action }
}
