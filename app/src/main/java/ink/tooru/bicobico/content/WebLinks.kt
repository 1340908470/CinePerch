package ink.tooru.bicobico.content

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal data class WebLink(val range: IntRange, val original: String, val url: String) {
    fun label(title: String?) = title?.trim()?.takeIf { it.isNotEmpty() } ?: original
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
