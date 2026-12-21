package ink.tooru.bicobico.content

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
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
import com.pico.spatial.ui.design.menu.Menu
import ink.tooru.bicobico.R
import ink.tooru.bicobico.platform.appVersion
import ink.tooru.bicobico.platform.exportDiagnostics
import ink.tooru.bicobico.platform.diagnosticReport
import ink.tooru.bicobico.platform.DiagnosticSummary
import ink.tooru.bicobico.platform.runNetworkProbe
import ink.tooru.bicobico.platform.DiagnosticExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val FEEDBACK_FORM = "https://my.feishu.cn/share/base/form/shrcnQ0GWh3RWOhxCs9EKBlrcSy"

internal fun feedbackBrowserIntent() = browserIntent(FEEDBACK_FORM)

internal fun browserIntent(url: String) = Intent(Intent.ACTION_VIEW,Uri.parse(url)).apply {
    selector = Intent(Intent.ACTION_VIEW,Uri.parse("https:")).addCategory(Intent.CATEGORY_BROWSABLE)
    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

@Composable
internal fun AboutEntry(open: () -> Unit) = AboutLink("关于", "应用信息与诊断", open)

@Composable
private fun AboutLink(title: String, detail: String, open: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(Modifier.fillMaxWidth().background(primary.copy(.055f), shape).target(shape, open).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = primary, fontSize = 17.sp)
        SettingHint("$detail  ›")
    }
}

@Composable
internal fun AboutPage(account: ink.tooru.bicobico.data.Account, modifier: Modifier = Modifier.fillMaxSize(), back: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val version = remember(context) { context.appVersion() }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf<DiagnosticSummary?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf<DiagnosticExport?>(null) }
    var sharing by remember { mutableStateOf(false) }
    fun share(file: DiagnosticExport) {
        if (busy || sharing) return
        sharing = true
        result = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openFileDescriptor(file.uri,"r")).close()
                }
                context.startActivity(file.shareChooser())
            } catch (e: CancellationException) {
                throw e
            } catch (_: java.io.FileNotFoundException) {
                saved = null
                result = "找不到诊断包，请重新导出。"
            } catch (_: Exception) {
                result = "无法打开系统分享，请在下载目录中选择诊断包分享。"
            } finally { sharing = false }
        }
    }
    var feedback by remember { mutableStateOf(false) }
    var browserError by remember { mutableStateOf(false) }
    fun openFeedback() {
        feedback = false
        browserError = try {
            context.startActivity(feedbackBrowserIntent())
            false
        } catch (_: ActivityNotFoundException) { true }
          catch (_: SecurityException) { true }
    }
    var networkMenu by remember { mutableStateOf(false) }
    var networkJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun diagnose(export: Boolean, thenFeedback: Boolean = false, longTest: Boolean = false) {
        if (busy || sharing) return
        if (export) saved = null
        feedback = false
        browserError = false
        busy = true
        result = null
        val job = scope.launch {
            try {
                if (!export) {
                    try {
                        context.runNetworkProbe(longTest,account) { stage = it }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        result = "本次网络实测未完成，请核对下方记录时间后重试。"
                    }
                }
                stage = if (export) "正在整理诊断包…" else "正在检查设备与播放记录…"
                val report = context.diagnosticReport()
                summary = report.summary
                if (export) saved = context.exportDiagnostics(report)
                if (thenFeedback) openFeedback()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                result = if (export) "导出失败，请检查可用存储空间后重试" else "自检未完成，请重试"
            } finally { busy = false; stage = ""; networkJob = null }
        }
        if (!export && job.isActive) networkJob = job
    }
    val scroll = rememberScrollState()
    var credits by remember { mutableStateOf(false) }
    if (credits) {
        OpenSourcePage(modifier) { credits = false }
        return
    }
    val card = Modifier.fillMaxWidth().background(primary.copy(.055f), RoundedCornerShape(22.dp)).padding(22.dp)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.height(52.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            BackButton(back)
            Text("关于", color = primary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(card, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Image(painterResource(R.mipmap.ic_spatial_launcher), null, Modifier.size(92.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(context.getString(R.string.app_name), color = primary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("面向 PICO Space Pro 的非官方哔哩哔哩客户端", color = secondary, fontSize = 16.sp)
                    Text(version, color = primary, fontSize = 16.sp)
                }
            }
            AboutLink(CREDITS_TITLE, "模型、参考项目与开源组件") { credits = true }
            Column(card, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("运行诊断", Modifier.weight(1f), color = primary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    SettingHint("最近 72 小时  ·  Android API ${Build.VERSION.SDK_INT}")
                }
                SettingHint("自检向阿里公共 DNS 查询接口域名，双栈直连不经过系统 HTTP 代理。登录后会用当前账号获取公开样片的 DASH 播放信息，游客跳过该项。最多读取 2 MiB 封面和 2.6 MiB 音视频。仅导出不会测速或上传。")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box {
                        Action(if (busy) "处理中…" else if (summary == null) "开始自检" else "重新自检",enabled = !busy,selected = true) { networkMenu = true }
                        if (networkMenu) Menu(positionProvider = panelMenuPosition(),onDismissRequest = { networkMenu = false }) {
                            Column(Modifier.width(300.dp).padding(10.dp)) {
                                PopupAction("快速自检 · 约 15 秒",R.drawable.ic_globe,featured = true) {
                                    networkMenu = false
                                    diagnose(false)
                                }
                                PopupAction("稳定性测试 · 约 1 分钟",R.drawable.ic_globe) {
                                    networkMenu = false
                                    diagnose(false,longTest = true)
                                }
                            }
                        }
                    }
                    Action("导出诊断包",enabled = !busy) { diagnose(true) }
                    Box {
                        Action("问题反馈",enabled = !busy) { feedback = true }
                        if (feedback) Menu(positionProvider = panelMenuPosition(),onDismissRequest = { feedback = false }) {
                            Column(Modifier.width(356.dp).padding(14.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("反馈前可以先自检",color = primary,fontSize = 18.sp,fontWeight = FontWeight.Bold)
                                Text("建议先自检并导出诊断包。浏览器打开飞书问卷后，请描述问题和发生时间，再从「下载」中选择 ZIP 手动上传。",
                                    color = secondary,fontSize = 15.sp,lineHeight = 22.sp)
                                SettingHint("诊断包包含设备型号和运行时间。不会自动上传，也可直接填写问卷。")
                                PopupAction("导出诊断包并打开问卷",R.drawable.ic_gallery_save,featured = true) {
                                    diagnose(export = true,thenFeedback = true)
                                }
                                PopupAction("直接打开问卷",R.drawable.ic_globe) { openFeedback() }
                                PopupAction("取消",R.drawable.ic_cross) { feedback = false }
                            }
                        }
                    }
                }
                saved?.let { file ->
                    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("已保存到下载目录",color = primary,fontSize = 16.sp,fontWeight = FontWeight.Medium)
                            SettingHint(file.name)
                        }
                        Action("分享",enabled = !busy && !sharing) { share(file) }
                    }
                }
                result?.let { Text(it,color = primary,fontSize = 15.sp) }
                if (browserError) Text("无法打开问卷，请检查系统浏览器后重试。",color = primary,fontSize = 15.sp)
                if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stage,Modifier.weight(1f),color = accent,fontSize = 15.sp)
                    if (networkJob != null) Action("取消") { networkJob?.cancel() }
                }
            }
            summary?.let { DiagnosticResults(it) }
        }
    }
}
