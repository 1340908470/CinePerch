package ink.tooru.bicobico.platform

import ink.tooru.bicobico.data.AppEvent
import ink.tooru.bicobico.data.DiagnosticRow
import ink.tooru.bicobico.data.Metric
import ink.tooru.bicobico.data.MediaDetail
import ink.tooru.bicobico.data.QualityReason
import ink.tooru.bicobico.data.qualityLabel
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal data class DiagnosticSummary(val checks: List<CheckResult>, val time: Long, val probes: List<ProbeResult>) {
    val alerts get() = checks.filter { it.advice.isNotEmpty() }
}

internal class DiagnosticReport(val time: Long, checks: List<CheckResult>, private val rows: List<DiagnosticRow>) {
    private val events = rows.filter { it.event != null }
    private val network = rows.filter { it.type == Metric.HTTP.name }
    private val sessions = rows.filter { it.type == Metric.PLAY.name }.associateBy { it.values[0] }.values
    private val depth = rows.filter { it.type == Metric.DEPTH.name }
    private val counts = events.groupingBy { it.type }.eachCount()
    private val probes = rows.filter { it.type == Metric.PROBE.name }.takeLast(2).map(::ProbeResult).reversed()
    val summary = DiagnosticSummary(checks + buildList {
        probes.firstOrNull()?.let { add(CheckResult("网络实测","${it.localTime} · ${it.api} · ${it.route}",it.advice)) }
        val samples = rows.filter { it.type == Metric.DEVICE.name }
        if (samples.isNotEmpty()) {
            val heat = samples.map { it.values[3] }.filter { it >= 0 }
            val memory = samples.map { it.values[0] }.filter { it >= 0 }
            val range = listOfNotNull(
                heat.maxOrNull()?.let { "最高热等级 $it" },
                memory.minOrNull()?.let { "最低可用内存 $it MiB" }
            )
            add(CheckResult("设备历史",(listOf("${samples.size} 次采样")+range).joinToString(" · "),
                if (heat.any { it >= 4 }) "曾达到热保护等级，请核对故障时间附近的设备采样。" else ""))
        }
        if (network.isEmpty()) add(CheckResult("请求统计","暂无样本")) else {
            val times = network.filter { it.values[1] > 0 }.map { it.values[2] }.sorted()
            val failures = network.count { it.values[1] == 0L || it.values[1] >= 400 }
            val p95 = if (times.isEmpty()) "无响应样本" else "响应头 P95 ${times[((times.size*95L-1)/100).toInt()]} ms"
            val limited = network.count { it.values[1] in listOf(412L,429L) }
            add(CheckResult("请求统计","${network.size} 次 · HTTP 或传输异常 $failures 次 · $p95",when {
                limited > 0 -> "有 $limited 次 HTTP 412 或 429，可能存在访问限制，建议稍后重试。"
                failures > 0 -> "请结合网络表的状态码与时间线中的 DNS、超时或 TLS 事件排查。"
                else -> ""
            }))
        }
        val errors = sessions.count { it.values[9] == 3L }
        val buffering = sessions.sumOf { it.values[7].coerceAtLeast(0) }
        add(CheckResult("播放统计",if (sessions.isEmpty()) "暂无样本" else
            "${sessions.size} 次播放尝试 · 失败 $errors 次 · Media3 就绪后缓冲 $buffering 次",
            if (errors > 0) "按播放表中的引擎和错误码核对失败时间，检查后续是否已切换引擎恢复。" else ""))
        val recent = sessions.lastOrNull { it.values[1] != 0L && it.values.getOrNull(15)?.let { ms -> ms >= 0 } == true }?.values
        fun percent(part: Long, total: Long) = if (part < 0 || total <= 0) "无样本"
            else java.lang.String.format(java.util.Locale.ROOT,"%.2f%%",100.0*part/total)
        add(CheckResult("最近播放质量",if (recent == null) "暂无兼容或实时 3D 播放样本" else {
            val first = if (recent[12] < 0) "无样本" else "${recent[12]} ms"
            "首帧 $first · 掉帧 ${percent(recent[14],recent[13]+recent[14])} · 缓冲 ${percent(recent[8],recent[15]+recent[8])}"
        }))
        rows.lastOrNull { it.type == Metric.QUALITY.name }?.values?.let { v ->
            val cause = QualityReason.entries.find { it.id.toLong() == v[5] }?.label ?: "未知"
            val from = qualityLabel(v[1].takeIf { it > 0 }?.toInt() ?: v[0].toInt())
            fun codec(id: Long) = when (id) { 7L -> " AVC"; 12L -> " HEVC"; 13L -> " AV1"; else -> "" }
            val target = if (v[3] > 0) " → " + qualityLabel(v[3].toInt()) + codec(v[4]) else ""
            val code = if (v[6] == 0L) "" else " · ${v[6]}"
            add(CheckResult("最近画质异常","$from${codec(v[2])}$target · $cause$code"))
        }
        rows.lastOrNull { it.media?.event == "failure" }?.media?.let { failure ->
            val selected = rows.lastOrNull { it.media?.session == failure.session && it.media.event == "selected" }?.media
            val codec = when (selected?.codec) { 7 -> "AVC"; 12 -> "HEVC"; 13 -> "AV1"; else -> "" }
            val quality = sessions.find { it.values[0] == failure.session }?.values?.get(3)
            val details = listOf(quality?.let { qualityLabel(it.toInt()) }.orEmpty(),codec,failure.stage,
                failure.httpStatus.takeIf { it > 0 }?.let { "HTTP $it" }.orEmpty(),failure.chain,failure.message.replace('_',' '))
            add(CheckResult("最近播放失败",details.filter { it.isNotEmpty() }.joinToString(" · ")))
        }
        val cdn = rows.filter { it.type == Metric.CDN.name }
        cdn.lastOrNull()?.let { latest ->
            val samples = cdn.filter { it.values[0] == latest.values[0] }
            val switches = samples.count { it.values[2] in 1L..3L }
            val refreshes = samples.count { it.values[2] == 6L }
            val speed = samples.lastOrNull { it.values[1] == 0L && it.values[2] == 4L }?.values?.get(5)
            val rate = speed?.let { " · 视频采样 ${it/1000} kbps" }.orEmpty()
            add(CheckResult("最近 CDN 记录","换线 $switches 次 · 刷新地址 $refreshes 次$rate"))
        }
        rows.lastOrNull { it.type == Metric.TRACK.name }?.values?.let {
            val track = if (it[1] == 1L) "音频" else "视频"
            val route = if (it[2] == 0L) "主线" else "备用 ${it[2]}"
            val step = if (it[3] == 1L) "读取" else "打开"
            add(CheckResult("最近分轨异常","$track · $route · $step · ${trackStatus(it[4])}"))
        }
        val last = depth.lastOrNull()?.values
        if (last != null) {
            val backend = listOf("CPU","NPU 均衡","NPU 爆发","NPU 持续高性能").getOrNull(last[1].toInt()) ?: "未知"
            add(CheckResult("最近估深","$backend · ${last[2]}×${last[3]} · ${last[5]} 次 · P95 ${last[8]} ms",
                if (counts.containsKey(AppEvent.DEPTH_CPU.name)) "曾发生 NPU 回退，详情见时间线。" else ""))
        }
    },time,probes)

    fun write(output: OutputStream) {
        ZipOutputStream(output.buffered()).use { zip ->
            val writer = zip.bufferedWriter(Charsets.UTF_8)
            fun entry(path: String, write: Appendable.() -> Unit) {
                zip.putNextEntry(ZipEntry(path))
                write(writer)
                writer.flush()
                zip.closeEntry()
            }
            entry("01-summary.txt") {
                appendLine("CinePerch · 诊断摘要   ${Instant.ofEpochMilli(time)}")
                appendLine("时间为 UTC。自检为导出时的快照，历史统计覆盖最近 72 小时内已有的记录。")
                appendLine("最早记录：${rows.firstOrNull()?.timestamp ?: "无"}    事件：${events.size} 条")
                appendLine("\n【优先排查】")
                if (summary.alerts.isEmpty()) appendLine("已检查项目未提示异常。缺少样本时请复现问题后再次导出。")
                summary.alerts.forEach { appendLine("${it.name} · ${it.advice}") }
                appendLine("\n【自检与历史统计】")
                summary.checks.forEach { appendLine("${it.name} · ${it.value}") }
                if (probes.isNotEmpty()) appendLine("\n【最近网络实测 · 设备本地时间】")
                probes.forEach { probe ->
                    appendLine(probe.localTime)
                    probe.details.forEach { (name,value) -> appendLine("$name · $value") }
                    if (probe.note.isNotEmpty()) appendLine(probe.note)
                }
                if (probes.size == 2) appendLine(probes.first().compare(probes.last()))
                appendLine("\n【事件计数】")
                counts.forEach { (name,n) -> appendLine("${AppEvent.valueOf(name).description}  $n") }
                appendLine("\n【明细说明】")
                appendLine("同一 sessionStartMs 代表同一次播放尝试，PLAY 按时间取最后一行。-1 表示不可用。")
                appendLine("PLAY：引擎 0 原生 / 1 Media3 / 2 实时 3D。阶段 0 准备 / 1 就绪 / 2 关闭 / 3 失败。首帧从会话创建至首次渲染。掉帧占渲染与丢弃帧总数的比例。缓冲占播放与就绪后等待时长的比例，含跳转，排除暂停。-1 表示无样本。")
                appendLine("readyMs 为准备到就绪耗时。缓冲含拖动后的重新缓冲，非掉帧数。错误码 0 表示无具体代码。")
                appendLine("DEPTH：0 CPU / 1 NPU 均衡 / 2 NPU 爆发 / 3 NPU 持续高性能。每组最多 300 次，耗时从读帧至深度上传，不含显示。")
                appendLine("HTTP：共享客户端的请求，0 其他 / 1 站点接口 / 2 分段请求。状态码 0 为传输失败。响应头耗时不含正文下载。")
                appendLine("DEVICE：启动时及有运行记录期间每隔至少 5 分钟采样，联网验证 1 通过 / 0 未通过。无操作期间可能没有样本。")
                appendLine("QUALITY 记录画质切换及请求异常。画质或编码为 0 表示无对应分轨，status 为接口或播放器错误码，vipActive 为 1 有效 / 0 无效 / -1 未知。")
                appendLine(QualityReason.entries.joinToString(" / ") { "${it.id} ${it.label}" })
                appendLine("MEDIA：按 sessionStartMs 对照 PLAY，保留全部事件。selected 选源，format 实际输入，decoder 视频解码器，request 分轨请求，failure 播放失败。")
                appendLine("codec 7 AVC / 12 HEVC / 13 AV1，0 未知。bitrate 单位 bit/s，fps 帧/秒，bitDepth 为亮度位深。空值或 -1 表示未采集。")
                appendLine("request 的音视频和线路编号同 TRACK，连续相同成功请求合并。仅保留已知 CDN 域名、异常类型链及安全消息片段。io 表示未定位具体阶段。")
                appendLine("TRACK 记录分轨异常。audio 0 视频 / 1 音频，routeIndex 0 主线 / 1 起备用，reading 0 打开 / 1 读取。可按 sessionStartMs 关联 PLAY，单条异常可能已由重试恢复。")
                appendLine("CDN 按 sessionStartMs 关联 PLAY。reason 0 首次连接 / 1 持续低速 / 2 缓冲停滞 / 3 重试换线 / 4 采样 / 5 备用未采用 / 6 刷新地址。速率单位 bit/s，-1 表示暂无样本。")
                appendLine("DASH：dashState 0 未登录跳过 / 1 已检测 / 2 无样片 / 3 登录失效 / 4 播放信息失败 / 5 无可测轨。编码 7 AVC / 12 HEVC / 13 AV1。-7 不支持的线路、-8 登录状态变化、-9 超出时限。")
                appendLine("PROBE：手动实测。状态列 -1 无样本、-2 DNS 失败、-3 TLS 失败、-4 超时、-5 连接失败、-6 响应异常。接口业务码单独记录。直连对照仅忽略 HTTP 代理，不绕过 VPN。公共 DNS 为阿里 A / AAAA 对照，重合数不同可能由调度导致。分协议 HTTPS 忽略 HTTP 代理。下载为图片或视频请求的有效吞吐，含连接开销。视频主备成功码 206，空闲和下载时延为同一目标的 TCP 443 中位数。jitterTenthsMs 为相邻回包延迟差的平均绝对值，单位 0.1 ms。")
                appendLine("部分播放器或网络库不经过共享客户端。解码能力与 QNN 库检查不代表本次实际使用。")
            }
            entry("02-checks.json") {
                val items = JSONArray()
                summary.checks.forEach { items.put(JSONObject().put("name",it.name).put("value",it.value).put("advice",it.advice)) }
                append(JSONObject().put("schema",1).put("generatedUtc",Instant.ofEpochMilli(time).toString())
                    .put("historyHours",72).put("checks",items).put("events",JSONObject(counts)).toString(2))
            }
            entry("03-events.txt") {
                events.forEach { appendLine("${it.timestamp}  ${it.type}  ${it.event?.description}") }
            }
            entry("media.csv") {
                appendLine("utc,${MediaDetail.HEADER}")
                rows.forEach { row -> row.media?.let { appendLine("${row.timestamp},${it.csv()}") } }
            }
            for (metric in Metric.entries) entry("${metric.name.lowercase()}.csv") {
                appendLine("utc,${metric.columns}")
                rows.forEach { if (it.type == metric.name) appendLine("${it.timestamp},${it.values.joinToString(",")}") }
            }
        }
    }
}
