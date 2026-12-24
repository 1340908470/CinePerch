package ink.tooru.bicobico.assistant

import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.domain.model.SearchHit
import ink.tooru.bicobico.domain.model.SearchKind
import kotlinx.coroutines.CancellationException

internal data class Selection(val source: String, val keyword: String, val number: Int = 1,
                              val danmaku: String = "keep", val focus: String = "keep") {
    fun valid(): Boolean {
        if (danmaku !in switches || focus !in switches || number < 1) return false
        if (keyword.length > 80 || keyword.any { it.isISOControl() }) return false
        return when (source) {
            "results" -> keyword.isEmpty()
            "search" -> keyword.isNotBlank() && number <= 20
            "bvid" -> number == 1 && Regex("BV[0-9A-Za-z]{10}").matches(keyword)
            "creator", "profile" -> number == 1 && keyword.isNotBlank()
            "following" -> number == 1 && keyword.isEmpty()
            else -> false
        }
    }

    private companion object { val switches = setOf("on","off","keep") }
}

internal fun List<SearchHit>.visibleTo(hidden: Set<String>) =
    if (hidden.isEmpty()) this else filterNot { it.key in hidden || "mid:${it.clip?.mid ?: it.mid}" in hidden }

internal fun List<SearchHit>.exactCreator(name: String): Long? =
    filter { it.clip == null && it.mid > 0 && it.name.trim().equals(name,true) }
        .map { it.mid }.distinct().singleOrNull()

internal suspend fun Account.findCreator(name: String, playing: Clip?): Long? {
    val uid = Regex("UID\\s*([1-9][0-9]*)",RegexOption.IGNORE_CASE).matchEntire(name)
    if (uid != null) {
        val id = uid.groupValues[1].toLongOrNull() ?: return null
        return id.takeIf { "mid:$id" !in hidden && creator(id).name.isNotBlank() }
    }
    val known = buildList {
        addAll(AssistantBridge.results?.invoke().orEmpty())
        if (playing != null) add(SearchHit(null,playing.mid,playing.author))
        for (entry in dynamicPages.cached(Destination(Shelf.FEED))?.entries.orEmpty()) {
            entry.post?.let { add(SearchHit(null,it.mid,it.author)) }
        }
    }
    val current = known.visibleTo(hidden).exactCreator(name)
    return current ?: RemoteSearchRepository(this).lookup(name,SearchKind.USER,1,"").entries
        .visibleTo(hidden).exactCreator(name)
}

internal fun newestUpload(page: Page, hidden: Set<String>, author: Long?, viewer: Long?): Clip? =
    page.entries.mapNotNull { it.post }.filter { post ->
        (if (author != null) post.mid == author else post.mid > 0 && post.mid != viewer) &&
            PostFilter.VIDEO.accepts(post) && !PostFilter.FORWARD.accepts(post) &&
            "post:${post.id}" !in hidden && "mid:${post.mid}" !in hidden && post.video?.key !in hidden
    }.maxByOrNull { it.timestamp }?.video

internal suspend fun Account.latestUpload(author: Long?): Clip? {
    val revisionAtStart = revision
    if (author != null) {
        val uploads = try {
            submissions(author,1,"pubdate")
        } catch (e: CancellationException) {
            throw e
        } catch (e: ServiceError) {
            if (e.status == 429) throw e
            emptyList()
        }
        if (revision != revisionAtStart) return null
        uploads.filter { it.clip.key !in hidden && "mid:$author" !in hidden }
            .maxByOrNull { it.published }?.let { return it.clip }
    }
    val target = if (author == null) Destination(Shelf.FEED) else Destination(Shelf.SPACE,author)
    var cursor: String? = null
    // Some pages consist entirely of text and reposts. Bound the lookup and respect feed cooldowns.
    repeat(3) {
        if (revision != revisionAtStart) return null
        val page = dynamicPages.load(target,cursor,true) { library(target,cursor) }
        newestUpload(page,hidden,author,user?.id)?.let { return it }
        cursor = page.next?.takeIf { it != cursor } ?: return null
    }
    return null
}
