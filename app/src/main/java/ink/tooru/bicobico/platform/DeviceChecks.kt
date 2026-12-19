package ink.tooru.bicobico.platform

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.pm.ApplicationInfo
import android.media.MediaCodecList
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import ink.tooru.bicobico.data.HISTORY_MS
import ink.tooru.bicobico.player.DepthRuntime
import java.io.File
import java.time.Instant

internal data class CheckResult(val name: String, val value: String, val advice: String = "")

internal fun Context.sampleDeviceState(): List<Long> {
    val mib = 1024L*1024
    val vm = Runtime.getRuntime()
    fun read(block: () -> Long) = try { block() } catch (_: Exception) { -1L }
    return listOf(
        read {
            val info = ActivityManager.MemoryInfo()
            requireNotNull(getSystemService(ActivityManager::class.java)).getMemoryInfo(info)
            info.availMem/mib
        },
        (vm.totalMemory()-vm.freeMemory())/mib,
        read { StatFs(filesDir.path).availableBytes/mib },
        read { requireNotNull(getSystemService(PowerManager::class.java)).currentThermalStatus.toLong() },
        read {
            val battery = requireNotNull(getSystemService(BatteryManager::class.java))
            battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).toLong().takeIf { it in 0..100 } ?: -1L
        },
        read {
            val cm = requireNotNull(getSystemService(ConnectivityManager::class.java))
            if (cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true) 1L else 0L
        }
    )
}

internal suspend fun Context.deviceChecks(now: Long): List<CheckResult> = buildList {
    fun inspect(name: String, read: () -> CheckResult) {
        try { add(read()) } catch (_: Exception) {
            add(CheckResult(name,"无法读取","此项不可用，请结合其他结果判断。"))
        }
    }
    val mib = 1024L*1024
    val am = getSystemService(ActivityManager::class.java)
    val power = getSystemService(PowerManager::class.java)
    val flavor = if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) "可调试" else "非调试"
    add(CheckResult("应用","${appVersion()} · $flavor"))
    add(CheckResult("系统","${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}"))
    add(CheckResult("处理器","${Build.SOC_MODEL} · ${Build.SUPPORTED_ABIS.firstOrNull() ?: "未知"}"))
    val net = try {
        getSystemService(ConnectivityManager::class.java)?.defaultRoute()?.capabilities
    } catch (_: SecurityException) { null }
    inspect("网络") {
        val transport = when {
            net == null -> "未获取网络状态"
            net.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            net.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            net.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "以太网"
            net.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "移动网络"
            else -> "其他网络"
        }
        if (net == null) return@inspect CheckResult("网络",transport)
        val valid = net.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        CheckResult("网络","$transport · " + if (valid) "系统已验证联网" else "系统未验证联网",
            if (valid) "" else "检查 Wi-Fi 和网络认证。系统状态不能单独证明站点是否可用。")
    }
    inspect("内存") {
        val info = ActivityManager.MemoryInfo().also { requireNotNull(am).getMemoryInfo(it) }
        val vm = Runtime.getRuntime()
        CheckResult("内存","系统可用 ${info.availMem/mib} / ${info.totalMem/mib} MiB，应用堆已用 ${(vm.totalMemory()-vm.freeMemory())/mib} / ${vm.maxMemory()/mib} MiB",
            if (info.lowMemory) "系统报告内存紧张，建议关闭闲置应用再试。" else "")
    }
    inspect("存储") {
        val available = StatFs(filesDir.path).availableBytes/mib
        CheckResult("存储","应用所在分区剩余 $available MiB",
            if (available < 512) "剩余空间不足 512 MiB，建议清理后再下载或导出。" else "")
    }
    inspect("缓存读写") {
        val file = File.createTempFile("diag-", ".tmp",cacheDir)
        try {
            val bytes = ByteArray(4096) { it.toByte() }
            file.writeBytes(bytes)
            check(file.readBytes().contentEquals(bytes))
        } finally { file.delete() }
        CheckResult("缓存读写","4 KiB 写入及回读一致")
    }
    inspect("热状态") {
        val level = requireNotNull(power).currentThermalStatus
        CheckResult("热状态","系统热等级 $level / 6 · 省电模式" + if (power.isPowerSaveMode) "开" else "关",
            when {
                level >= 4 -> "热保护会暂停估深，建议暂停播放并等待设备降温。"
                level >= 2 -> "热管理会限制估深速度，建议切换均衡模式或降低负载。"
                else -> ""
            })
    }
    inspect("电池") {
        val battery = requireNotNull(getSystemService(BatteryManager::class.java))
        val percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        require(percent in 0..100)
        CheckResult("电池","$percent% · " + if (battery.isCharging) "充电中" else "未充电")
    }
    inspect("视频解码") {
        val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }
        val support = listOf("AVC" to "video/avc","HEVC" to "video/hevc","AV1" to "video/av01").joinToString(" · ") { (name,mime) ->
            val providers = codecs.filter { mime in it.supportedTypes }
            name + when {
                providers.any { it.isHardwareAccelerated } -> " 硬解"
                providers.isNotEmpty() -> " 软解"
                else -> " 未声明"
            }
        }
        CheckResult("视频解码",support)
    }
    inspect("实时 3D") {
        assets.open("zipdepth.onnx").use { check(it.read() >= 0) }
        val graphs = assets.list("zipdepth").orEmpty().count { it.endsWith(".bin") }
        val npu = DepthRuntime.available(this@deviceChecks)
        val state = when {
            DepthRuntime.unavailable -> "本次运行已回退 CPU"
            npu -> "已检测到 QNN 库"
            else -> "未检测到 QNN 库"
        }
        CheckResult("实时 3D","模型可读 · $graphs 个静态图 · $state",
            if (!npu || graphs == 0) "检查 3D 采样表中的实际后端，CPU 回退会降低估深速度。" else "")
    }
    inspect("进程退出") {
        val exits = requireNotNull(am).getHistoricalProcessExitReasons(packageName,0,0)
            .filter { it.timestamp in now-HISTORY_MS..now && it.processName == packageName }
        val records = exits.mapNotNull { exit ->
            val label = when (exit.reason) {
                ApplicationExitInfo.REASON_ANR -> "无响应"
                ApplicationExitInfo.REASON_CRASH -> "应用崩溃"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "原生崩溃"
                ApplicationExitInfo.REASON_LOW_MEMORY -> "低内存回收"
                else -> return@mapNotNull null
            }
            "${Instant.ofEpochMilli(exit.timestamp)} $label · PSS ${exit.pss} KiB"
        }
        CheckResult("进程退出",records.joinToString("；").ifEmpty { "系统未返回近 72 小时主进程崩溃、无响应或低内存退出记录" },
            if (records.isEmpty()) "" else "发现 ${records.size} 次异常退出或系统回收，请对照时间线定位退出前的操作。")
    }
}
