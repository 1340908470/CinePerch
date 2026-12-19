package ink.tooru.bicobico.content

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import ink.tooru.bicobico.platform.DiagnosticSummary
import ink.tooru.bicobico.platform.ProbeResult
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
private fun ResultRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp),verticalAlignment = Alignment.Top) {
        Text(label,Modifier.width(116.dp),color = secondary,fontSize = 14.sp,lineHeight = 21.sp)
        Text(value,Modifier.weight(1f),color = primary,fontSize = 15.sp,lineHeight = 21.sp,textAlign = TextAlign.End)
    }
}

@Composable
private fun DetailGroup(title: String, note: String, expanded: Boolean = false, content: @Composable () -> Unit) {
    var open by remember { mutableStateOf(expanded) }
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxWidth().background(primary.copy(.055f),shape)) {
        Row(Modifier.fillMaxWidth().target(shape) { open = !open }.padding(18.dp,14.dp),
            verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title,Modifier.weight(1f),color = primary,fontWeight = FontWeight.Medium,fontSize = 17.sp)
            SettingHint(note)
            Text(if (open) "收起" else "展开",color = accent,fontSize = 14.sp)
        }
        if (open) Column(Modifier.padding(start = 18.dp,end = 18.dp,bottom = 12.dp)) {
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(primary.copy(.08f)))
            content()
        }
    }
}

@Composable
private fun ProbePanel(probe: ProbeResult, previous: ProbeResult?) {
    Column(Modifier.fillMaxWidth().background(accent.copy(.085f),RoundedCornerShape(20.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("网络实测",Modifier.weight(1f),color = primary,fontSize = 18.sp,fontWeight = FontWeight.Bold)
            Text("接口${probe.api}",color = if (probe.success) accent else pink,fontSize = 15.sp)
        }
        SettingHint("${probe.localTime}  ·  ${probe.route}")
        for (line in listOf("DNS 解析" to probe.dns,"Ping 均值" to probe.ping,"封面下载" to probe.speed,
            "ICMP 丢包" to probe.loss,"延迟抖动" to probe.jitter,"接口耗时" to probe.apiTime).chunked(3)) {
          Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((name,value) in line) {
                Column(Modifier.weight(1f).background(primary.copy(.06f),RoundedCornerShape(14.dp)).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    SettingHint(name)
                    Text(value,color = primary,fontSize = 18.sp,fontWeight = FontWeight.Bold)
                }
            }
          }
        }
        if (probe.advice.isNotEmpty()) Text(probe.advice,color = pink,fontSize = 15.sp,lineHeight = 22.sp)
        if (probe.note.isNotEmpty()) SettingHint(probe.note)
        probe.details.firstOrNull { it.first == "DASH" }?.let { SettingHint(it.second) }
        if (previous != null) {
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(primary.copy(.08f)))
            SettingHint("上次 ${previous.localTime}  ·  ${previous.route}")
            Text("接口${previous.api}   /   DNS ${previous.dns}   /   Ping ${previous.ping}   /   ${previous.speed}",
                color = primary,fontSize = 14.sp,lineHeight = 21.sp)
            SettingHint(probe.compare(previous))
        } else SettingHint("排查代理问题时，请保持 Wi-Fi 不变，切换代理后再次自检。这里会显示两次结果。")
    }
    DetailGroup("连接详情","双栈 · 图片与视频 CDN · DASH",expanded = !probe.success) {
        probe.details.drop(1).forEach { (key,value) -> ResultRow(key,value) }
        SettingHint("抖动为相邻回包延迟差的平均绝对值。TCP 与 Ping 直接测试解析地址，忽略 HTTP 代理仍会经过系统 VPN。封面下载包含连接开销，不能代表宽带峰值。")
    }
}

@Composable
internal fun DiagnosticResults(report: DiagnosticSummary) {
    val time = Instant.ofEpochMilli(report.time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm:ss"))
    report.probes.firstOrNull()?.let { ProbePanel(it,report.probes.getOrNull(1)) }
    val groups = listOf(
        "设备与系统" to listOf("应用","系统","处理器","网络","内存","存储","缓存读写","热状态","电池"),
        "播放与 3D" to listOf("视频解码","实时 3D","播放统计","最近播放质量","最近分轨异常","最近估深"),
        "运行历史" to listOf("设备历史","请求统计","进程退出")
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp),verticalAlignment = Alignment.CenterVertically) {
        Text("自检明细",Modifier.weight(1f),color = primary,fontWeight = FontWeight.Bold,fontSize = 18.sp)
        SettingHint("$time  ·  ${report.alerts.size} 项提示")
    }
    for ((title,names) in groups) key(title) {
        val items = report.checks.filter { it.name in names }.sortedBy { it.advice.isEmpty() }
        val issues = items.count { it.advice.isNotEmpty() }
        DetailGroup(title,if (issues > 0) "$issues 项提示" else "${items.size} 项",issues > 0) {
            for (item in items) {
                ResultRow(item.name,item.value)
                if (item.advice.isNotEmpty()) Text(item.advice,Modifier.padding(bottom = 6.dp),
                    color = pink,fontSize = 14.sp,lineHeight = 21.sp)
            }
        }
    }
}
