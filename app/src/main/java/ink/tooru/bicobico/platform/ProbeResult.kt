package ink.tooru.bicobico.platform

import ink.tooru.bicobico.data.DiagnosticRow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun trackStatus(code: Long) = when (code) {
    -1L -> "未提供"
    -2L -> "DNS 失败"
    -3L -> "TLS 失败"
    -4L -> "超时"
    -5L -> "连接或读取失败"
    -6L -> "片段不完整"
    -7L -> "不支持的线路"
    -8L -> "登录状态变化"
    -9L -> "超出测试时限"
    206L -> "正常"
    200L -> "可读，未分段"
    else -> "HTTP $code"
}

internal class ProbeResult(row: DiagnosticRow) {
    private val v = row.values
    val time = row.time
    val localTime: String = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MM-dd HH:mm:ss"))
    val changed = v[20] == 1L
    val success = v[10] == 200L && v[11] == 0L
    private fun flag(i: Int) = when (v[i]) { 0L -> "关"; 1L -> "开"; else -> "未知" }
    val route = "VPN ${flag(0)} · 系统代理 ${flag(1)} · 私人 DNS ${flag(2)}"
    private fun ms(i: Int) = when (v[i]) {
        -1L -> "无样本"
        -2L -> "解析失败"
        -3L -> "TLS 失败"
        -6L -> "响应异常"
        -4L -> "超时"
        -5L -> "连接失败"
        else -> "${v[i]} ms"
    }
    private fun response(i: Int) = when (v[i]) {
        -1L -> "未测试"
        -2L -> "DNS 失败"
        -3L -> "TLS 失败"
        -4L -> "超时"
        -5L -> "连接失败"
        -6L -> "响应异常"
        200L -> if (v[i+1] == 0L) "正常" else "接口码 ${v[i+1]}"
        else -> "HTTP ${v[i]}"
    }
    val api = response(10)
    val apiTime = ms(12)
    val dns = ms(3)
    val ping = when (v[8]) { -1L -> "不可用"; 0L -> "无回包"; else -> ms(9) }
    val loss = if (v[21] <= 0 || v[8] < 0) "无样本" else String.format(Locale.ROOT,"%.1f%%",100.0*(v[21]-v[8])/v[21])
    val jitter = if (v[26] < 0) "无样本" else "${v[26]/10.0} ms"
    val speed = if (v[17] >= 32768 && v[18] > 0) String.format(Locale.ROOT,"%.2f Mbps",v[17]*.008/v[18]) else "无样本"
    private fun publicResult(i: Int) = if (v[i] < 0) ms(i+2) else
        "${v[i]} 个地址 · 与系统重合 ${v[i+1]} 个 · ${ms(i+2)}"
    private fun segmentResult(i: Int) = when (v[i]) {
        -1L -> if (i == 45 || i == 53) "未获得可测视频" else "未提供可测备用线路"
        200L -> "未支持分段请求"
        206L -> "分段正常"
        else -> response(i)
    }
    val details = buildList {
        add("网络环境" to route)
        val wifi = listOfNotNull(
            if (v[30] < -1) "${v[30]} dBm" else null,
            if (v[31] > 0) "${v[31]} MHz" else null,
            if (v[32] > 0) "协商 ${v[32]} Mbps" else null
        )
        add("Wi-Fi" to wifi.joinToString(" · ").ifEmpty { "系统未提供" })
        add("公共 DNS · A" to publicResult(33))
        add("公共 DNS · AAAA" to publicResult(36))
        add("系统 DNS" to "$dns · IPv4 × ${v[4]} · IPv6 × ${v[5]}")
        if (v[28] > 0) add("链路 MTU" to "${v[28]} 字节")
        if (v[29] >= 0) add("DNS 服务器" to "${v[29]} 个")
        add("Ping 均值" to if (v[8] < 0) ping else "$ping · IPv${v[27]} · 收到 ${v[8]}/${v[21]}")
        add("丢包 / 抖动" to "$loss / $jitter")
        if (v[8] > 0) {
            add("最小 / 最大" to "${ms(22)} / ${ms(25)}")
            add("P50 / P95" to "${ms(23)} / ${ms(24)}")
        }
        add("TCP 443" to "IPv4 ${ms(6)} · IPv6 ${ms(7)}")
        add("IPv4 HTTPS" to "${response(39)} · ${ms(41)}")
        add("IPv6 HTTPS" to "${response(42)} · ${ms(44)}")
        add("TLS 握手" to ms(13))
        add("热门接口" to "$api · ${ms(12)}")
        if (v[14] != -1L) add("忽略 HTTP 代理" to "${response(14)} · ${ms(16)}")
        add("图片 CDN" to if (v[19] == -1L) "未获得可测封面" else
            "$speed · ${v[17]/1024} KiB / ${ms(18)}" + if (v[19] != 200L) " · ${response(19)}" else "")
        val rate = if (v[46] > 0 && v[47] > 0) String.format(Locale.ROOT," · %.2f Mbps · %d KiB",v[46]*.008/v[47],v[46]/1024) else ""
        add("视频主线" to segmentResult(45)+rate)
        add("视频备用" to segmentResult(48))
        fun pair(i: Int) = "主 ${trackStatus(v[i])} · 备 ${trackStatus(v[i+1])}"
        when (v[55]) {
            0L -> add("DASH" to "未登录，已跳过 DASH 测试")
            1L -> {
                val codec = when (v[57]) { 7L -> "AVC"; 12L -> "HEVC"; 13L -> "AV1"; else -> "其他编码" }
                add("DASH 视频" to "清晰度编号 ${v[56]} · $codec")
                add("选中视频轨" to pair(53))
                add("音频轨" to pair(58))
                add("AVC" to pair(60))
                add("HEVC" to pair(62))
                add("AV1" to pair(64))
            }
            2L -> add("DASH" to "未取得公开样片")
            3L -> add("DASH" to "登录已失效，请重新登录")
            4L -> add("DASH" to "播放信息请求失败")
            5L -> add("DASH" to "样片未提供可测音视频轨")
            else -> if (v[53] != -1L) add("旧版 DASH" to pair(53))
        }

        add("空闲 TCP 中位" to if (v[50] > 0) "${ms(49)} · ${v[50]} 次" else "无样本")
        add("下载 TCP 中位" to if (v[52] > 0) "${ms(51)} · ${v[52]} 次" else "无样本")
    }
    val advice = when {
        changed -> "测试期间网络发生切换，请保持同一路径重新测试。"
        v[14] != -1L && success && (v[14] != 200L || v[15] != 0L) ->
            "系统路径成功，忽略 HTTP 代理后${response(14)}。请对照代理的域名解析和路由设置。"
        !success && v[14] == 200L && v[15] == 0L -> "忽略 HTTP 代理后接口正常，请检查系统代理配置。"
        v[3] == -2L && (v[33] > 0 || v[36] > 0) -> "公共 DNS 有结果，系统解析失败。请对照私人 DNS 与代理的解析设置。"
        v[10] == -2L || v[3] == -2L -> "域名解析失败，请检查私人 DNS 和代理的 DNS 接管设置。"
        v[10] == -3L -> "TLS 握手失败，请检查设备时间、证书和代理的 HTTPS 设置。"
        v[10] == 412L || v[10] == 429L || v[11] == -412L -> "站点限制了请求，请稍后再试。"
        v[39] == 200L && v[42] < -1 -> "IPv4 HTTPS 可用，IPv6 HTTPS ${response(42)}。请对照 IPv6 路由和代理规则。"
        v[45] != 206L && v[48] == 206L -> "视频主线异常，备用线路可用，请检查视频 CDN 路由。"
        v[55] == 1L && v[53] !in 200L..299L -> "选中视频主线${trackStatus(v[53])}，备用线路${trackStatus(v[54])}。请核对最近播放记录。"
        v[55] == 1L && v[58] !in 200L..299L -> "音频主线${trackStatus(v[58])}，备用线路${trackStatus(v[59])}。请核对最近播放记录。"
        v[6] >= 0 && v[7] < -1 -> "IPv4 可连接，IPv6 连接失败。请检查路由器的 IPv6 出口。"
        !success -> "热门接口$api。请在同一 Wi-Fi 下切换代理开关后再测一次，对照两次结果。"
        v[19] != -1L && v[19] != 200L -> "接口正常，图片 CDN 请求失败。请检查图片域名的代理规则。"
        else -> ""
    }
    val note = when {
        v[8] <= 0 && success -> "HTTPS 已成功。设备或站点可能限制 ICMP，不能仅凭 Ping 判断断网。"
        v[8] in 1 until v[21] -> "部分 Ping 未回复，建议复测确认是否持续丢包。"
        else -> ""
    }
    fun compare(previous: ProbeResult): String = when {
        changed || previous.changed -> "有一次测试中途切换了网络，建议重新测试。"
        previous.success != success && (previous.route != route) ->
            "网络配置变化后，接口从「${previous.api}」变为「$api」。直连模式也可能改变 DNS 或路由，单次对照无法确定原因。"
        previous.success != success -> "接口从「${previous.api}」变为「$api」。请核对两次测试时的代理规则和网络状态。"
        else -> "两次接口结果${if (previous.api == api) "一致" else "不同"}。"
    }
}
