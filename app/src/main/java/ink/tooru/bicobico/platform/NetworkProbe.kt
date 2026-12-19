package ink.tooru.bicobico.platform

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Network
import android.net.LinkProperties
import ink.tooru.bicobico.data.Bili
import ink.tooru.bicobico.data.Account
import ink.tooru.bicobico.data.Clip
import ink.tooru.bicobico.data.Diagnostics
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.*
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

internal const val HOST = "api.bilibili.com"
private const val API = "https://api.bilibili.com/x/web-interface/popular?ps=10&pn=1"
private const val LIMIT = 2L * 1024 * 1024
internal fun elapsed(start: Long) = (System.nanoTime()-start)/1000000
private fun flag(value: Boolean?) = when (value) { true -> 1L; false -> 0L; null -> -1L }
internal fun failure(e: Exception) = when (e) {
    is UnknownHostException -> -2L
    is SSLException -> -3L
    is java.io.InterruptedIOException -> -4L
    else -> -5L
}

// Only public cover objects from the guest response, never user-provided destinations.
internal fun coverUrl(raw: String): HttpUrl? {
    val url = raw.toHttpUrlOrNull() ?: return null
    if (!url.host.matches(Regex("i[0-2]\\.hdslb\\.com")) || url.port !in listOf(80,443) ||
        url.username.isNotEmpty() || url.password.isNotEmpty() ||
        !url.encodedPath.matches(Regex("/bfs/archive/[a-fA-F0-9]{32,64}\\.(jpg|jpeg|png|webp)"))) return null
    return url.newBuilder().scheme("https").port(443).query(null).fragment(null).build()
}

private class TlsClock : EventListener() {
    private var start = 0L
    var ms = -1L
    override fun secureConnectStart(call: Call) { start = System.nanoTime() }
    override fun secureConnectEnd(call: Call, handshake: Handshake?) { ms = elapsed(start) }
}

internal data class ApiResult(val http: Long, val code: Long = -1, val ms: Long = -1,
                             val tls: Long = -1, val covers: List<HttpUrl> = emptyList(), val clip: Clip? = null)

internal fun request(url: String) = Request.Builder().url(url).header("User-Agent",Bili.UA)
    .header("Referer","https://www.bilibili.com/").build()

internal fun checkApi(client: OkHttpClient): ApiResult {
    val clock = TlsClock()
    val start = System.nanoTime()
    return try {
        client.newBuilder().eventListener(clock).build().newCall(request(API)).execute().use { response ->
            val http = response.code.toLong()
            if (!response.isSuccessful) return ApiResult(http,ms=elapsed(start),tls=clock.ms)
            val json = JSONObject(response.peekBody(512L*1024).string())
            val code = json.getInt("code").toLong()
            val list = json.optJSONObject("data")?.optJSONArray("list")
            val covers = (0 until (list?.length() ?: 0)).mapNotNull { i ->
                coverUrl(list?.optJSONObject(i)?.optString("pic").orEmpty())
            }.distinct()
            val clip = (0 until (list?.length() ?: 0)).firstNotNullOfOrNull { i ->
                val item = list?.optJSONObject(i) ?: return@firstNotNullOfOrNull null
                val bv = item.optString("bvid")
                val cid = item.optLong("cid")
                if (bv.matches(Regex("BV[a-zA-Z0-9]{10}")) && cid > 0) Clip("","","",bv,cid=cid) else null
            }
            ApiResult(http,code,elapsed(start),clock.ms,covers,clip)
        }
    } catch (_: org.json.JSONException) {
        ApiResult(-6,ms=elapsed(start),tls=clock.ms)
    } catch (e: IOException) {
        ApiResult(failure(e),ms=elapsed(start),tls=clock.ms)
    }
}

internal fun tcp(ip: InetAddress?): Long {
    if (ip == null) return -1L
    val start = System.nanoTime()
    return try {
        Socket(Proxy.NO_PROXY).use { it.connect(InetSocketAddress(ip,443),2200) }
        elapsed(start)
    } catch (_: SocketTimeoutException) { -4L } catch (_: IOException) { -5L }
}

internal data class EchoStats(val received: Long = -1, val mean: Long = -1, val sent: Long = -1,
    val min: Long = -1,val median: Long = -1,val p95: Long = -1,val max: Long = -1,val jitter: Long = -1)

internal fun pingStats(output: String): EchoStats {
    val sent = Regex("([0-9]+) packets transmitted").find(output)?.groupValues?.get(1)?.toLongOrNull()
        ?.takeIf { it in 1..60 } ?: return EchoStats()
    val times = Regex("time[=<]([0-9]+(?:[.,][0-9]+)?)\\s*ms").findAll(output)
        .mapNotNull { it.groupValues[1].replace(',','.').toDoubleOrNull() }.take(sent.toInt()).toList()
    if (times.isEmpty()) return EchoStats(received=0,sent=sent)
    val sorted = times.sorted()
    fun percentile(p: Int) = Math.round(sorted[(times.size*p-1)/100])
    val jitter = if (times.size < 2) -1L else Math.round(times.zipWithNext { a,b -> kotlin.math.abs(b-a) }.average()*10)
    return EchoStats(times.size.toLong(),Math.round(times.average()),sent,percentile(1),percentile(50),
        percentile(95),percentile(100),jitter)
}

private suspend fun ping(ip: InetAddress?, longTest: Boolean): EchoStats {
    val unavailable = EchoStats()
    val host = ip?.hostAddress ?: return unavailable
    if (!host.matches(Regex("[0-9a-fA-F:.]+"))) return unavailable
    val count = if (longTest) 60 else 10
    return try {
        val process = ProcessBuilder(if (ip is Inet6Address) "/system/bin/ping6" else "/system/bin/ping",
            "-n","-c",count.toString(),"-W","2","-w",(count+3).toString(),host).redirectErrorStream(true).start()
        try {
            val start = System.nanoTime()
            while (process.isAlive && elapsed(start) < (count+4)*1000L) delay(150)
            if (process.isAlive) unavailable else pingStats(process.inputStream.bufferedReader().use { it.readText() })
        } finally { process.destroy() }
    } catch (_: IOException) { unavailable } catch (_: SecurityException) { unavailable }
}

private suspend fun download(client: OkHttpClient, covers: List<HttpUrl>): List<Long> {
    var bytes = 0L
    var status = -1L
    val start = System.nanoTime()
    val buffer = ByteArray(32768)
    for (cover in covers.take(6)) {
        currentCoroutineContext().ensureActive()
        val remaining = 6000-elapsed(start)
        if (bytes >= LIMIT || remaining <= 0) break
        val call = client.newCall(request(cover.toString()))
        call.timeout().timeout(remaining,TimeUnit.MILLISECONDS)
        try {
            call.execute().use { response ->
                status = response.code.toLong()
                if (!response.isSuccessful) return@use
                val body = response.body ?: return@use
                if (body.contentType()?.type != "image") { status = -6; return@use }
                val input = body.byteStream()
                while (bytes < LIMIT) {
                    val count = input.read(buffer,0,minOf(buffer.size.toLong(),LIMIT-bytes).toInt())
                    if (count < 0) break
                    bytes += count
                }
            }
        } catch (e: IOException) { status = failure(e); break }
    }
    return listOf(bytes,elapsed(start),status)
}

internal data class DefaultRoute(val network: Network?, val capabilities: NetworkCapabilities?, val link: LinkProperties?)

// Some headsets expose the active transport only through the default-network callback.
internal suspend fun ConnectivityManager.defaultRoute(): DefaultRoute {
    val cm = this
    var network = cm.activeNetwork
    var caps = cm.getNetworkCapabilities(network)
    var link = cm.getLinkProperties(network)
    if (caps == null || link == null) {
        val capabilities = CompletableDeferred<Pair<Network,NetworkCapabilities>>()
        val properties = CompletableDeferred<LinkProperties>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, info: NetworkCapabilities) { capabilities.complete(network to info) }
            override fun onLinkPropertiesChanged(network: Network, info: LinkProperties) { properties.complete(info) }
        }
        if (runCatching { cm.registerDefaultNetworkCallback(callback) }.isSuccess) {
            try {
                withTimeoutOrNull(1200) {
                    val received = capabilities.await()
                    network = received.first
                    caps = received.second
                    link = properties.await()
                }
            } finally { runCatching { cm.unregisterNetworkCallback(callback) } }
        }
    }
    return DefaultRoute(network,caps,link)
}

// A fresh, unauthenticated client follows Android's default routes. NO_PROXY only affects HTTP proxies.
internal suspend fun Context.runNetworkProbe(longTest: Boolean = false, account: Account? = null, progress: (String) -> Unit) = coroutineScope {
    progress("正在读取系统网络…")
    val cm = requireNotNull(getSystemService(ConnectivityManager::class.java))
    val (network,caps,link) = cm.defaultRoute()
    val vpn = flag(caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
    val proxy = flag(cm.defaultProxy != null)
    val dns = flag(link?.isPrivateDnsActive)
    val client = OkHttpClient.Builder().connectTimeout(3,TimeUnit.SECONDS).callTimeout(7,TimeUnit.SECONDS)
        .readTimeout(4,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    progress("正在测试 DNS 和站点接口…")
    val api = async(Dispatchers.IO) { checkApi(client) }
    val direct = async(Dispatchers.IO) {
        if (proxy == 1L) checkApi(client.newBuilder().proxy(Proxy.NO_PROXY).build()) else ApiResult(-1)
    }
    val (addresses,lookup) = withContext(Dispatchers.IO) {
        val start = System.nanoTime()
        try { InetAddress.getAllByName(HOST).toList() to elapsed(start) }
        catch (_: UnknownHostException) { emptyList<InetAddress>() to -2L }
    }
    val v4 = addresses.filterIsInstance<Inet4Address>()
    val v6 = addresses.filterIsInstance<Inet6Address>()
    progress("正在测试 Ping、IPv4 和 IPv6…")
    val target = v4.firstOrNull() ?: v6.firstOrNull()
    val started = System.nanoTime()
    val icmp = async(Dispatchers.IO) { ping(target,longTest) }
    val tcp4 = async(Dispatchers.IO) { tcp(v4.firstOrNull()) }
    val tcp6 = async(Dispatchers.IO) { tcp(v6.firstOrNull()) }
    val dns4 = async(Dispatchers.IO) { publicDns(client,addresses,1) }
    val dns6 = async(Dispatchers.IO) { publicDns(client,addresses,28) }
    val https4 = async(Dispatchers.IO) { familyHttps(client,v4) }
    val https6 = async(Dispatchers.IO) { familyHttps(client,v6) }
    val primary = api.await()
    val other = direct.await()
    val seconds = if (longTest) 60 else 10
    while (!icmp.isCompleted) {
        progress("正在测量网络延迟 · 本项约 $seconds 秒，已用 ${elapsed(started)/1000} 秒")
        delay(400)
    }
    val replies = icmp.await()
    val timings = listOf(tcp4.await(),tcp6.await())
    progress("正在测量图片 CDN 下载速度…")
    val speed = withContext(Dispatchers.IO) { download(client,primary.covers) }
    val extra = wifiSample(caps) + dns4.await() + dns6.await() + https4.await() + https6.await()
    progress("正在测量视频主备线路和下载时延…")
    val video = withContext(Dispatchers.IO) { videoTest(client,primary.clip?.let { "bvid=${it.bvid}&cid=${it.cid}" },target) }
    if (account?.user != null) progress("正在检测 DASH 音视频、编码和备用线路…")
    val dash = withContext(Dispatchers.IO) { checkDash(account,primary.clip) }
    val end = cm.defaultRoute()
    val changed = network != end.network || proxy != flag(cm.defaultProxy != null) ||
        vpn != flag(end.capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) ||
        dns != flag(end.link?.isPrivateDnsActive)
    Diagnostics.saveProbe(listOf(vpn,proxy,dns,lookup,v4.size.toLong(),v6.size.toLong()) + timings +
        listOf(replies.received,replies.mean,primary.http,primary.code,primary.ms,primary.tls,
            other.http,other.code,other.ms) + speed + listOf(flag(changed),replies.sent,replies.min,
            replies.median,replies.p95,replies.max,replies.jitter,when(target) {
                is Inet4Address -> 4L; is Inet6Address -> 6L; else -> -1L
            },link?.mtu?.toLong() ?: -1L,link?.dnsServers?.size?.toLong() ?: -1L) + extra + video + dash)
}
