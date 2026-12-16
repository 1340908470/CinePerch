package ink.tooru.bicobico.content

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import ink.tooru.bicobico.R
import ink.tooru.bicobico.platform.appVersion
import ink.tooru.bicobico.platform.exportDiagnostics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun AboutEntry(open: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(Modifier.fillMaxWidth().background(primary.copy(.055f), shape).target(shape, open).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("关于", Modifier.weight(1f), color = primary, fontSize = 17.sp)
        Text("应用信息与诊断  ›", color = secondary, fontSize = 15.sp)
    }
}

@Composable
internal fun AboutPage(modifier: Modifier = Modifier.fillMaxSize(), back: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val version = remember(context) { context.appVersion() }
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val card = Modifier.fillMaxWidth().background(primary.copy(.055f), RoundedCornerShape(22.dp)).padding(22.dp)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.height(52.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            BackButton(back)
            Text("关于", color = primary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(card, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Image(painterResource(R.mipmap.ic_spatial_launcher), null, Modifier.size(92.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(context.getString(R.string.app_name), color = primary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("面向 PICO Space Pro 的非官方哔哩哔哩客户端", color = secondary, fontSize = 16.sp)
                    Text(version, color = primary, fontSize = 16.sp)
                }
            }
            Text("诊断信息", color = secondary, fontSize = 16.sp)
            Column(card, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("应用日志", Modifier.weight(1f), color = primary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text("Android API ${Build.VERSION.SDK_INT}", color = secondary, fontSize = 15.sp)
                }
                Text("最多导出最近 300 条运行记录，包含时间、事件类型和错误类别。不含账号、登录凭据、网址或观看内容。",
                    color = secondary, fontSize = 16.sp, lineHeight = 24.sp)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Action(if (exporting) "正在导出…" else "导出脱敏日志", enabled = !exporting) {
                        if (exporting) return@Action
                        exporting = true
                        result = null
                        scope.launch {
                            try {
                                val name = context.exportDiagnostics()
                                result = "已保存至 下载/BiCoBiCo/$name"
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                result = "导出失败，请检查可用存储空间后重试"
                            } finally { exporting = false }
                        }
                    }
                    Text(result ?: "仅保存到本机，不会自动上传", Modifier.weight(1f), color = secondary, fontSize = 15.sp)
                }
            }
        }
    }
}
