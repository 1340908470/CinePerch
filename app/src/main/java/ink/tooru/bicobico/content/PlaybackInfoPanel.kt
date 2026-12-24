package ink.tooru.bicobico.content

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.Text
import ink.tooru.bicobico.R
import ink.tooru.bicobico.data.Clip
import ink.tooru.bicobico.data.Stream
import ink.tooru.bicobico.data.decoderAcceleration
import ink.tooru.bicobico.player.Playback
import ink.tooru.bicobico.player.clipboardText
import ink.tooru.bicobico.player.playbackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal const val INFO_TAB = 4
internal val settingsTabs = listOf("播放","弹幕","其他设置","3D","播放信息")

@Composable
internal fun SettingsTabs(panels: PlayerPanels, motion: PanelMotion, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val width = maxWidth
        val scroll = rememberScrollState()
        val center = motion.centers[panels.settingsTab]
        LaunchedEffect(center,scroll.viewportSize,scroll.maxValue) {
            if (center != null && scroll.viewportSize > 0) {
                val target = (center.toInt() - scroll.viewportSize / 2).coerceIn(0,scroll.maxValue)
                scroll.animateScrollTo(target,androidx.compose.animation.core.tween(220))
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(scroll).tabIndicator(motion),
            horizontalArrangement = Arrangement.SpaceEvenly,verticalAlignment = Alignment.CenterVertically) {
            settingsTabs.forEachIndexed { i,label ->
                val selected = panels.settingsTab == i
                val long = label.length > 2
                // All five tabs fit the 356 dp focus popup at standard font scale.
                // Keep scrolling available when larger accessibility text needs it.
                val minWidth = maxOf(if (long) 82.dp else 48.dp,width * (if (long) .265f else .155f))
                PlayerTab(label,selected,motion,i,Modifier.widthIn(min = minWidth)) {
                    if (!panels.locked) panels.settingsTab = i
                }
            }
        }
    }
}

@Composable
internal fun PlaybackInfoPanel(clip: Clip, title: String, requested: Int, stream: Stream?, session: Playback?,
                              modifier: Modifier) {
    val context = LocalContext.current
    var stats by remember(session) { mutableStateOf(session?.playbackStats()) }
    LaunchedEffect(session) {
        if (session == null) return@LaunchedEffect
        while (true) {
            stats = session.playbackStats()
            delay(1000)
        }
    }
    val decoder = stats?.videoDecoder
    var acceleration by remember(decoder) { mutableStateOf<String?>(null) }
    LaunchedEffect(decoder) {
        if (decoder != null) acceleration = withContext(Dispatchers.Default) { decoderAcceleration(decoder) }
    }
    val sections = remember(clip,title,requested,stream,stats,acceleration) {
        playbackInfo(clip,title,requested,stream,stats,acceleration)
    }
    var feedback by remember(clip.key) { mutableStateOf("") }
    LaunchedEffect(feedback) { if (feedback.isNotEmpty()) { delay(2000); feedback = "" } }
    fun copy(label: String, text: String) {
        feedback = try {
            val clipboard = requireNotNull(context.getSystemService(ClipboardManager::class.java))
            clipboard.setPrimaryClip(ClipData.newPlainText(label,text))
            if (label == "播放信息") "已复制全部" else "已复制$label"
        } catch (_: Exception) { "系统剪贴板不可用" }
    }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp),verticalAlignment = Alignment.CenterVertically) {
            SettingHint(feedback.ifEmpty { "点击单项可复制" },Modifier.weight(1f).padding(horizontal = 4.dp))
            val shape = RoundedCornerShape(50)
            Row(Modifier.height(42.dp).background(pink.copy(alpha = .14f),shape)
                .target(shape) { copy("播放信息",sections.clipboardText()) }.padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_copy),null,Modifier.size(17.dp),tint = pink)
                Text("复制全部",fontSize = 15.sp,color = pink,fontWeight = FontWeight.Medium)
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            sections.forEach { section ->
                Group(section.title) {
                    section.rows.forEachIndexed { index,(label,value) ->
                        if (index > 0) Spacer(Modifier.fillMaxWidth().height(1.dp).background(primary.copy(.065f)))
                        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).target { copy(label,"$label　$value") }
                            .padding(horizontal = 4.dp,vertical = 9.dp),verticalAlignment = Alignment.CenterVertically) {
                            SettingHint(label,Modifier.width(78.dp))
                            Text(value,Modifier.weight(1f),color = primary,fontSize = 15.sp,lineHeight = 21.sp,
                                textAlign = TextAlign.End)
                        }
                    }
                }
            }
        }
    }
}
