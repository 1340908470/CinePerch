package ink.tooru.bicobico.content

import android.content.ActivityNotFoundException
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.Text
import ink.tooru.bicobico.R

internal const val CREDITS_TITLE = "开源许可与致谢"

private data class Project(val name: String, val description: String, val license: String, val url: String)

private val credits = mapOf(
    "项目源码" to listOf(
        Project("CinePerch", "PICO 眼追交互、窗口适配与聚焦播放", "GPL-3.0-only", PROJECT_URL),
        Project("BiCoBiCo · toorux", "基于 1.3.1（8ed5639）二次开发，感谢原作者及贡献者", "GPL-3.0-only", "https://github.com/toorux/BiCoBiCo"),
    ),
    "模型" to listOf(
        Project("ZipDepth Base", "估计画面深度，用于将视频和图片转为 3D", "MIT", "https://github.com/fabiotosi92/ZipDepth"),
        Project("ZipDepth ONNX", "Jens-Duttke 导出的端侧推理模型", "MIT", "https://huggingface.co/Jens-Duttke/ZipDepth-ONNX"),
    ),
    "参考项目" to listOf(
        Project("PiliPlus", "播放设置、评论、动态、个人空间与消息交互", "GPL-3.0", "https://github.com/bggRGjQaUbCoE/PiliPlus"),
        Project("BiliPai", "播放架构、分段弹幕与大屏适配", "GPL-3.0", "https://github.com/jay3-yy/BiliPai"),
        Project("bilimiao2", "接口分组与弹幕引擎", "GPL-3.0", "https://github.com/10miaomiao/bilimiao2"),
        Project("bili-progress-reset", "首页推荐反馈的请求字段", "未标明许可", "https://github.com/lazyfury/bili-progress-reset"),
        Project("PICO Spatial SDK Samples", "空间渲染与视频播放示例", "Apache-2.0", "https://github.com/Pico-Developer/PICO-Spatial-SDK-Samples"),
        Project("Thru3D Media Player", "单目视频转立体视频的处理流程", "GPL-3.0", "https://github.com/zerochocobo/Thru3D-Media-Player"),
    ),
    "开源组件" to listOf(
        Project("ONNX Runtime", "在设备上运行深度估计模型", "MIT", "https://github.com/microsoft/onnxruntime"),
        Project("ONNX Runtime QNN", "接入高通 NPU 加速推理", "MIT", "https://github.com/onnxruntime/onnxruntime-qnn"),
        Project("AndroidX Media3 / ExoPlayer", "流媒体播放与解码", "Apache-2.0", "https://github.com/androidx/media"),
        Project("AndroidX / Jetpack Compose", "界面与应用生命周期管理", "Apache-2.0", "https://github.com/androidx/androidx"),
        Project("OkHttp", "网络请求与直播弹幕连接", "Apache-2.0", "https://github.com/lysine-dev/okhttp"),
        Project("Coil", "加载图片和动图", "Apache-2.0", "https://github.com/coil-kt/coil"),
        Project("ZXing", "生成登录二维码", "Apache-2.0", "https://github.com/zxing/zxing"),
        Project("Kotlin", "客户端开发语言与标准库", "Apache-2.0", "https://github.com/JetBrains/kotlin"),
        Project("Kotlin Coroutines", "异步任务与数据流", "Apache-2.0", "https://github.com/Kotlin/kotlinx.coroutines"),
    ),
)

@Composable
internal fun OpenSourcePage(modifier: Modifier, back: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var failedUrl by remember { mutableStateOf<String?>(null) }
    val shape = RoundedCornerShape(18.dp)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.height(52.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            BackButton(back)
            Text(CREDITS_TITLE, color = primary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { SettingHint("感谢以下项目的作者与贡献者。点击项目可打开仓库，查看源码和许可条款。") }
            credits.forEach { (title, projects) ->
                item {
                    Text(title, Modifier.padding(top = 8.dp, bottom = 4.dp), color = primary,
                        fontSize = 19.sp, fontWeight = FontWeight.Bold)
                }
                items(projects, key = { it.url }) { project ->
                    Row(Modifier.fillMaxWidth().background(primary.copy(.055f), shape).target(shape) {
                        failedUrl = try {
                            context.startActivity(browserIntent(project.url))
                            null
                        } catch (_: ActivityNotFoundException) { project.url }
                          catch (_: SecurityException) { project.url }
                    }.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(project.name, color = primary, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                            SettingHint(project.description)
                            if (failedUrl == project.url) SettingHint("无法打开浏览器，请访问 ${project.url}")
                        }
                        Text(project.license, color = secondary, fontSize = 15.sp)
                        Icon(painterResource(R.drawable.ic_link), null, Modifier.size(20.dp), tint = secondary)
                    }
                }
            }
            item { SettingHint("PICO Spatial UI、Cypress 和 Qualcomm QNN 运行库遵循各自的许可条款。") }
        }
    }
}
