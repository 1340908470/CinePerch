package ink.tooru.bicobico.player

import java.net.URI

internal fun cdnNow() = System.nanoTime() / 1_000_000L

internal const val CDN_AUTO = -2
internal const val CDN_ORIGINAL = -1

// Only order the signed URLs supplied for this track. Never rewrite hosts or signatures.
internal fun cdnHost(url: String): String = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty()

internal fun cdnRank(host: String): Int = when {
    host.isEmpty() || host.contains(':') || host.all { it.isDigit() || it == '.' } ||
        ".mcdn." in host || "-302." in host || "szbdyd.com" in host -> 2
    host.startsWith("upos-") || host.endsWith(".akamaized.net") -> 0
    else -> 1
}

internal fun cdnLabel(index: Int, host: String): String {
    val type = when {
        ".mcdn." in host -> "MCDN"
        "mirrorali" in host -> "阿里云"
        "mirrorcos" in host -> "腾讯云"
        "mirrorhw" in host -> "华为云"
        host.endsWith(".akamaized.net") -> "Akamai"
        host.endsWith(".bilivideo.com") || host.endsWith(".bilivideo.cn") -> "B 站"
        host.isNotEmpty() && cdnRank(host) == 2 -> "直连"
        else -> "CDN"
    }
    return (if (index == 0) "主线" else "备用 $index") + " · " + type
}

// Network handles expire on disconnect. Bound history in RAM and never persist addresses.
internal class CdnHistory {
    private data class Performance(val bps: Long, val measured: Long, val avoidUntil: Long,
                                   val good: Int, val bad: Int, val initialMs: Long)
    private val entries = LinkedHashMap<Pair<Long,String>,Performance>()

    @Synchronized fun record(network: Long, host: String, bps: Long, bad: Boolean, now: Long, initialMs: Long = 0) {
        if (host.isBlank() || network == 0L) return
        val key = network to host
        val last = entries.remove(key)
        val fresh = last?.takeIf { now-it.measured < 900_000 }
        val rate = if (fresh != null && fresh.bps > 0 && !bad) (fresh.bps + bps) / 2 else bps
        val good = (fresh?.good ?: 0) + if (bad) 0 else 1
        val failures = (fresh?.bad ?: 0) + if (bad) 1 else 0
        entries[key] = Performance(rate,now,if (bad) now + 120_000 else 0L,good,failures,initialMs)
        if (entries.size > 96) entries.remove(entries.keys.first())
    }

    @Synchronized fun rank(network: Long, hosts: List<String>, target: Long, now: Long): List<Int> {
        fun score(i: Int): Int {
            val last = entries[network to hosts[i]]
            if (last != null && now - last.measured < 900_000L) {
                if (now < last.avoidUntil) return 4
                if (last.bps >= target && last.bps > 0 && last.good >= last.bad) return 0
            }
            return 1 + cdnRank(hosts[i])
        }
        return hosts.indices.sortedWith(compareBy<Int>(::score).thenByDescending {
            val entry = entries[network to hosts[it]]
            if (score(it) == 0 && entry != null) entry.bps * 1000 / (1000 + entry.initialMs) else 0
        })
    }
}

internal data class BufferHealth(val active: Boolean = false, val bufferedMs: Long = 0,
                                val waitingSince: Long? = null, val speed: Float = 1f)

internal enum class RouteReason(val code: Long, val label: String) {
    OPEN(0,"首次连接"), SLOW(1,"下载过慢"), STALL(2,"缓冲停滞"), RETRY(3,"重试换线"),
    SAMPLE(4,"采样"), REJECTED(5,"备用未采用"), REFRESH(6,"刷新地址")
}

internal class SlowRoutePolicy {
    private var slowSince: Long? = null
    private var nextProbe = 0L
    private var previousBuffer = Long.MAX_VALUE

    fun check(now: Long, state: BufferHealth, bps: Long, bitrate: Int): RouteReason? {
        val falling = state.bufferedMs < previousBuffer
        previousBuffer = state.bufferedMs
        val low = state.active && state.bufferedMs < 8000 && bitrate > 0 && bps >= 0 && bps < bitrate * state.speed
        if (!low) slowSince = null else if (slowSince == null) slowSince = now
        if (!state.active || now < nextProbe || state.bufferedMs >= 8000) return null
        if (state.waitingSince != null && now - state.waitingSince >= 2000) return RouteReason.STALL
        if (low && (now - requireNotNull(slowSince) >= 3000 ||
                state.bufferedMs < 3000 && falling && now - requireNotNull(slowSince) >= 1000)) return RouteReason.SLOW
        return null
    }

    fun probed(now: Long, switched: Boolean) {
        nextProbe = now + if (switched) 8000 else 2500
        slowSince = null
    }
}

internal data class RouteStats(val line: String, val bps: Long, val switches: Int, val reason: RouteReason)

internal class CdnTrack(val urls: List<String>, val routes: TrackRoutes, val audio: Boolean,
                       @Volatile var bitrate: Int, val preference: Int, val network: Long,
                       private val history: CdnHistory,
                       private val log: (RouteReason, Int, Int, Long, Long) -> Unit) {
    val hosts = urls.map(::cdnHost)
    private val routeKeys = urls.mapIndexed { i,url ->
        // A mirror hostname can still be a redirect to MCDN.
        if (url.substringAfter('?',"").split('&').contains("os=mcdn")) "via.mcdn." + hosts[i] else hosts[i]
    }
    @Volatile var health = BufferHealth()
    @Volatile private var current = -1
    @Volatile private var rate = -1L
    @Volatile private var sampled = 0L
    private var lastRecord = 0L
    private var initialMs = 0L
    @Volatile private var changes = 0
    @Volatile private var reason = RouteReason.OPEN

    fun order(): List<Int> {
        if (preference != CDN_AUTO) {
            val first = preference.takeIf { it in hosts.indices } ?: 0
            return listOf(first) + (hosts.indices.toList() - first)
        }
        return history.rank(network,routeKeys,(bitrate * health.speed).toLong(),cdnNow())
    }

    fun opened(index: Int, why: RouteReason, latencyMs: Long = 0) {
        initialMs = latencyMs
        val old = current
        if (old >= 0 && old != index) {
            changes++
            reason = if (why == RouteReason.OPEN) RouteReason.RETRY else why
        }
        current = index
        routes.prefer(index)
        if (old != index) log(if (old < 0) RouteReason.OPEN else reason,old,index,rate,health.bufferedMs)
        rate = -1
    }

    fun sample(index: Int, bps: Long, now: Long) {
        rate = bps
        sampled = now
        if (now - lastRecord >= 10_000) {
            lastRecord = now
            history.record(network,routeKeys[index],bps,bps < bitrate * health.speed,now,initialMs)
            log(RouteReason.SAMPLE,index,index,bps,health.bufferedMs)
        }
    }

    fun penalize(index: Int) = history.record(network,routeKeys[index],0,true,cdnNow())
    fun rejected(index: Int, bps: Long) = log(RouteReason.REJECTED,current,index,bps,health.bufferedMs)
    fun stats(): RouteStats? {
        val index = current
        if (index < 0) return null
        return RouteStats(cdnLabel(index,hosts[index]),if (cdnNow()-sampled > 3000) -1 else rate,changes,reason)
    }
}
