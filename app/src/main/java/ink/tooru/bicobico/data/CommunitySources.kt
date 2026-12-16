package ink.tooru.bicobico.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

internal data class CommunitySource(val name: String, val endpoint: HttpUrl, val enabled: Boolean = true) {
    companion object {
        private fun builtIn(name: String, host: String, enabled: Boolean = false) =
            CommunitySource(name,requireNotNull(sourceEndpoint("https://$host")),enabled)

        val default = builtIn("空降助手 · 主站","bsb.prts.cc",true)
        val backup = builtIn("Re:BSB · 备用","bsb.mugendaimewtype.com",true)
        val builtIns = listOf(default,backup,
            builtIn("RAINighty · 广州","120-25-171-215.sslip.io"),
            builtIn("Nord · 镜像","bsb.958008.xyz"),
            builtIn("Nekoha149 · 香港","bsb.nekoha149.dpdns.org"))
    }
}

// Accept the service root, a reverse proxy prefix, or the complete API path.
internal fun sourceEndpoint(input: String): HttpUrl? {
    val text = input.trim()
    if (!text.startsWith("https://",ignoreCase = true) ||
        text.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
    val url = text.toHttpUrlOrNull() ?: return null
    if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() ||
        url.query != null || url.fragment != null) return null
    val path = url.encodedPath.trimEnd('/')
    val endpoint = when {
        path.endsWith("/api/skipSegments") -> path
        path.endsWith("/api") -> "$path/skipSegments"
        else -> "$path/api/skipSegments"
    }
    return url.newBuilder().encodedPath(endpoint).build()
}

internal fun encodeSources(sources: List<CommunitySource>): String = JSONArray().apply {
    sources.forEach { source ->
        put(JSONObject().put("name",source.name).put("url",source.endpoint.toString()).put("enabled",source.enabled))
    }
}.toString()

internal fun decodeSources(saved: String?, upgrade: Boolean = false): List<CommunitySource> {
    if (saved == null) return CommunitySource.builtIns
    // A damaged list must not silently turn a disabled remote service back on.
    val entries = runCatching { JSONArray(saved) }.getOrNull() ?: return emptyList()
    val existing = entries.objects().mapNotNull { item ->
        val endpoint = sourceEndpoint(item.str("url")) ?: return@mapNotNull null
        CommunitySource(item.str("name").trim().ifBlank { endpoint.host },endpoint,item.optBoolean("enabled",false))
    }.distinctBy { it.endpoint }
    if (!upgrade) return existing
    // Preserve edited URLs and disabled services. Only add the four new presets.
    val primaryOn = existing.any { it.endpoint == CommunitySource.default.endpoint && it.enabled }
    val additions = CommunitySource.builtIns.drop(1).map { it.copy(enabled = it.enabled && primaryOn) }
    return (existing + additions).distinctBy { it.endpoint }
}

internal fun enabledEndpoints(sources: List<CommunitySource>, enabled: Boolean): List<HttpUrl> =
    if (enabled) sources.filter { it.enabled }.map { it.endpoint }.distinct() else emptyList()

// Only the two known primary addresses form a failover pair. Edited services
// and opt-in mirrors keep their existing independent requests.
internal fun lookupGroups(endpoints: List<HttpUrl>): List<List<HttpUrl>> {
    val primary = CommunitySource.default.endpoint
    val backup = CommunitySource.backup.endpoint
    if (primary !in endpoints || backup !in endpoints) return endpoints.map { listOf(it) }
    return endpoints.filterNot { it == backup }.map {
        if (it == primary) listOf(primary,backup) else listOf(it)
    }
}

// Keep the first configured source for overlapping reports of the same segment.
// Do not collapse adjacent ads, or an intro and outro from different sources.
internal fun mergeCommunityMarks(results: List<List<VideoMark>>): List<VideoMark> {
    val merged = mutableListOf<VideoMark>()
    for (marks in results) {
        val additions = marks.filterNot { next ->
            merged.any { prior ->
                prior.kind == next.kind && (prior.kind.credits || prior == next ||
                    (prior.skippable && prior.start < next.end && next.start < prior.end))
            }
        }
        merged.addAll(additions)
    }
    return merged.distinct().sortedBy { it.start }
}
