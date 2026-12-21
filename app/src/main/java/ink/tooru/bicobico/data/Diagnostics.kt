package ink.tooru.bicobico.data

import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import javax.net.ssl.SSLException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Only predefined events cross the logging boundary. No messages, identifiers or request data.
internal enum class AppEvent(val description: String) {
    START("应用启动"), HOME_READY("首页列表加载成功"),
    FEED_READY("动态加载成功"), FEED_APPEND("动态翻页成功"), FEED_END("动态已到末页"),
    PLAYER_NATIVE("准备原生播放"), PLAYER_COMPAT("准备兼容播放"), PLAYER_3D("准备实时 3D 播放"),
    PLAYER_READY("播放器就绪"), SOURCE_ERROR("媒体源读取失败"), PLAYER_ERROR("播放失败"),
    TIMEOUT("网络超时"), DNS_ERROR("域名解析失败"), TLS_ERROR("安全连接失败"),
    IO_ERROR("读写或连接失败"), RATE_LIMIT("请求受限"), AUTH_REQUIRED("需要登录"),
    SERVICE_ERROR("服务返回错误"), LOAD_ERROR("内容加载失败"),
    DEPTH_CPU("NPU 运行失败，已触发 CPU 回退"), THERMAL_PAUSE("热保护暂停估深"),
    THERMAL_RESUME("热保护解除，恢复估深");

    companion object {
        fun failure(error: Throwable) = when (error) {
            is SocketTimeoutException -> TIMEOUT
            is UnknownHostException -> DNS_ERROR
            is SSLException -> TLS_ERROR
            is IOException -> IO_ERROR
            is FeedLimited -> RATE_LIMIT
            is SignedOut -> AUTH_REQUIRED
            is ServiceError -> SERVICE_ERROR
            else -> LOAD_ERROR
        }
    }
}

internal const val HISTORY_MS = 72L * 60 * 60 * 1000
private const val HOUR = 3600000L

// Metrics are numeric. Media details have a separate validated schema.
internal enum class Metric(val columns: String) {
    QUALITY("requested,fromQuality,fromCodec,toQuality,toCodec,reason,status,vipActive"),
    TRACK("sessionStartMs,audio,routeIndex,reading,status"),
    CDN("sessionStartMs,audio,reason,fromRoute,toRoute,bitsPerSecond,bufferedMs"),
    HTTP("scope,httpCode,headersMs"),
    PLAY("sessionStartMs,engine,live,quality,width,height,readyMs,bufferCount,bufferMs,phase,errorCode,speedPercent,firstFrameMs,renderedFrames,droppedFrames,playingMs"),
    DEPTH("sessionStartMs,backend,width,height,sourceFps,samples,minMs,meanMs,p95Ms,maxMs,thermal"),
    DEVICE("availableMemoryMiB,heapUsedMiB,freeStorageMiB,thermal,batteryPercent,networkValidated"),
    PROBE("vpn,systemProxy,privateDns,dnsMs,ipv4Count,ipv6Count,ipv4TcpMs,ipv6TcpMs,pingReplies,pingAvgMs,httpCode,apiCode,apiMs,tlsMs,directHttp,directCode,directMs,cdnBytes,cdnMs,cdnStatus,routeChanged,pingSent,minMs,p50Ms,p95Ms,maxMs,jitterTenthsMs,ipFamily,mtu,dnsServers,rssiDbm,frequencyMHz,linkMbps,publicA,sharedA,aMs,publicAAAA,sharedAAAA,aaaaMs,v4Http,v4Code,v4Ms,v6Http,v6Code,v6Ms,videoStatus,videoBytes,videoMs,backupStatus,idleTcpMs,idleSamples,loadedTcpMs,loadedSamples,dashStatus,dashBackupStatus,dashState,dashQuality,dashCodec,audioStatus,audioBackup,avc,avcBackup,hevc,hevcBackup,av1,av1Backup");
    val count = columns.split(',').size
}

internal data class DiagnosticRow(val time: Long, val type: String, val values: List<Long> = emptyList(),
                                  val media: MediaDetail? = null) {
    val event get() = AppEvent.entries.find { it.name == type }
    val timestamp get() = Instant.ofEpochMilli(time).toString()
    fun encode() = media?.let { "$time MEDIA ${it.csv()}" } ?: (listOf(time,type) + values).joinToString(" ")
    companion object {
        fun parse(line: String, legacy: Boolean = false): DiagnosticRow? {
            if (line.length > 1024) return null
            val parts = line.split(' ')
            if (parts.size < 2) return null
            val raw = parts[0].toLongOrNull() ?: return null
            if (raw !in 0L..(if (legacy) 253402300799L else 253402300799999L)) return null
            val time = if (legacy) raw*1000 else raw
            val type = parts[1]
            if (parts.size == 2 && AppEvent.entries.any { it.name == type }) return DiagnosticRow(time,type)
            if (legacy) return null
            if (type == "MEDIA" && parts.size == 3)
                return DiagnosticRow(time,type,media = MediaDetail.parse(parts[2]) ?: return null)
            val metric = Metric.entries.find { it.name == type } ?: return null
            val size = parts.size-2
            if (size != metric.count && !(metric == Metric.PLAY && size == 12 || metric == Metric.PROBE && size in listOf(30,55))) return null
            return DiagnosticRow(time,type,parts.drop(2).map { it.toLongOrNull() ?: return null } + List(metric.count-size) { -1L })
        }
    }
}

internal class EventJournal(private val directory: File, private val sampleDevice: (() -> List<Long>)? = null) {
    private var lastHour = -1L
    private var lastSample = -1L
    private fun files() = directory.listFiles()?.filter {
        it.isFile && (it.name in listOf("events.old","events.log") || it.name.matches(Regex("diag-[0-9]+\\.log")))
    }.orEmpty()

    fun append(row: DiagnosticRow) {
        val hour = row.time/HOUR
        if (hour != lastHour) {
            files().forEach {
                val bucket = it.name.removePrefix("diag-").removeSuffix(".log").toLongOrNull()
                val expired = if (bucket == null) it.lastModified() < row.time-HISTORY_MS
                    else bucket < hour-HISTORY_MS/HOUR
                if (expired) it.delete()
            }
            lastHour = hour
        }
        val file = File(directory,"diag-$hour.log")
        file.appendText(row.encode()+"\n")
        // Opportunistic sampling on the journal worker, with no background timer.
        if (sampleDevice != null && (lastSample < 0 || row.time-lastSample >= 300000)) {
            lastSample = row.time
            val sample = try { sampleDevice() } catch (_: Exception) { return }
            if (sample.size == Metric.DEVICE.count) {
                file.appendText(DiagnosticRow(row.time,Metric.DEVICE.name,sample).encode()+"\n")
            }
        }
    }

    fun recent(now: Long = System.currentTimeMillis()): List<DiagnosticRow> = buildList {
        for (file in files().sortedBy { if (it.name == "events.old") 0L else it.lastModified() }) {
            val legacy = file.name.startsWith("events.")
            file.forEachLine { line ->
                val row = DiagnosticRow.parse(line,legacy)
                if (row != null && row.time in (now-HISTORY_MS)..now) add(row)
            }
        }
    }.sortedBy { it.time }
}

internal object Diagnostics {
    private val io = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(io)
    @Volatile private var journal: EventJournal? = null

    fun start(directory: File, sampleDevice: () -> List<Long>) {
        journal = EventJournal(directory,sampleDevice)
        record(AppEvent.START)
    }

    fun record(event: AppEvent) = write(DiagnosticRow(System.currentTimeMillis(),event.name))
    fun media(detail: MediaDetail) {
        val safe = MediaDetail.parse(detail.csv()) ?: return
        write(DiagnosticRow(System.currentTimeMillis(),"MEDIA",media = safe))
    }
    fun measure(metric: Metric, vararg values: Long) {
        if (values.size == metric.count) write(DiagnosticRow(System.currentTimeMillis(),metric.name,values.toList()))
    }
    suspend fun saveProbe(values: List<Long>) = withContext(io) {
        require(values.size == Metric.PROBE.count)
        requireNotNull(journal).append(DiagnosticRow(System.currentTimeMillis(),Metric.PROBE.name,values))
    }
    private fun write(row: DiagnosticRow) {
        val log = journal ?: return
        scope.launch {
            // An unavailable or full filesystem must not interrupt playback.
            try { log.append(row) } catch (_: IOException) { }
        }
    }

    suspend fun recent() = withContext(io) { requireNotNull(journal).recent() }
}
