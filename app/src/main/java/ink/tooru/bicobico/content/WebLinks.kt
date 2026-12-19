package ink.tooru.bicobico.content

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

internal data class WebLink(val range: IntRange, val original: String, val url: String) {
    fun suppliedTitle(titles: Map<String,String>?) = titles?.get(original) ?: titles?.get(url)
    fun label(title: String?) = title?.trim()?.takeIf { it.isNotEmpty() } ?: original
}

internal suspend fun commentCardText(body: String, titles: Map<String,String>,
                                     onLink: (IntRange) -> Unit = {},
                                     lookup: suspend (String) -> String? = ::pageTitle): String = coroutineScope {
    val links = webLinks(body)
    if (links.isEmpty()) return@coroutineScope body
    val previews = links.filter { it.suppliedTitle(titles).isNullOrBlank() }
        .map { it.url }.distinct().associateWith { async { lookup(it) } }
    buildString {
        var start = 0
        for (link in links) {
            append(body, start, link.range.first)
            val title = link.suppliedTitle(titles)
            val offset = length
            append(link.label(if (title.isNullOrBlank()) previews.getValue(link.url).await() else title))
            onLink(offset until length)
            start = link.range.last + 1
        }
        append(body, start, body.length)
    }
}

private val webAddress = Regex(
    """(?<![a-z0-9_@./-])(?:https?://)?(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,63}(?![a-z0-9_@-])(?::\d+)?(?:[/?#][^\s\p{Z}<>\[\]"“”‘’，。！？；：、（）【】《》]*)?""",
    RegexOption.IGNORE_CASE
)

internal fun webLinks(body: String): List<WebLink> = webAddress.findAll(body).mapNotNull { match ->
    var label = match.value.trimEnd('.', ',', ';', '!', '?', ':', '\'')
    if (label.endsWith(')')) {
        val extra = label.count { it == ')' } - label.count { it == '(' }
        label = label.dropLast(extra.coerceIn(0, label.takeLastWhile { it == ')' }.length))
    }
    val url = if (label.startsWith("http://",true) || label.startsWith("https://",true)) label else "https://$label"
    if (url.toHttpUrlOrNull() == null) return@mapNotNull null
    WebLink(match.range.first until match.range.first + label.length, label, url)
}.toList()
