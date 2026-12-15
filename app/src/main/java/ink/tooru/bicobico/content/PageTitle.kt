package ink.tooru.bicobico.content

import android.text.Html
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

private val titleTag = Regex("""(?is)<title\b[^>]*>([^<]{1,1024})</title\s*>""")
internal fun htmlTitle(html: String) = titleTag.find(html)?.groupValues?.get(1)
    ?.replace(Regex("""\s+""")," ")?.trim()?.takeIf { it.isNotBlank() }

internal fun publicAddress(ip: InetAddress): Boolean {
    if (ip.isAnyLocalAddress || ip.isLoopbackAddress || ip.isLinkLocalAddress ||
        ip.isSiteLocalAddress || ip.isMulticastAddress) return false
    val bytes = ip.address
    val first = bytes[0].toInt() and 255
    if (bytes.size == 16) return first in 32..63
    return first in 1..223 && !(first == 100 && (bytes[1].toInt() and 255) in 64..127)
}

// Keep untrusted previews separate from the authenticated API client.
private val previewClient by lazy {
    OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false)
        .callTimeout(4,TimeUnit.SECONDS)
        .dns(object : Dns {
            override fun lookup(hostname: String) = Dns.SYSTEM.lookup(hostname).filter(::publicAddress)
        }).build()
}
private val titles = LruCache<String,String>(256)
private val previewDispatcher = Dispatchers.IO.limitedParallelism(3)

internal suspend fun pageTitle(url: String): String? {
    titles.get(url)?.let { return it }
    delay(350) // Skip rows scrolled past quickly.
    return withContext(previewDispatcher) {
        titles.get(url) ?: try {
            fetchTitle(url).orEmpty().also { titles.put(url,it) }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

private fun fetchTitle(url: String): String? {
    var target = url.toHttpUrl()
    repeat(4) {
        // Check every redirect, including literal IPs that can bypass DNS.
        if (!target.isHttps || target.port != 443 || target.username.isNotEmpty() ||
            target.password.isNotEmpty() || ':' in target.host || target.host.none { it.isLetter() }) return null
        val request = Request.Builder().url(target).header("Accept","text/html").build()
        previewClient.newCall(request).execute().use { response ->
            if (response.isRedirect) {
                target = target.resolve(response.header("Location") ?: return null) ?: return null
                return@repeat
            }
            if (!response.isSuccessful || response.body?.contentType()?.subtype != "html") return null
            val raw = htmlTitle(response.peekBody(64 * 1024L).string()) ?: return null
            return Html.fromHtml(raw,Html.FROM_HTML_MODE_COMPACT).toString().trim().take(200)
        }
    }
    return null
}
