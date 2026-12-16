package ink.tooru.bicobico.content

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.layout.zOffset
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.Playback
import java.util.Locale

@Composable
internal fun ChapterList(player: Playback?, chapters: List<VideoMark>, locked: Boolean) {
    if (chapters.isEmpty()) {
        Notice(if (player?.ready == true) "此视频暂无章节" else "正在读取章节…")
        return
    }
    val selected by remember(chapters,player) {
        derivedStateOf { chapters.chapterAt(player?.previewMs ?: player?.position ?: 0) }
    }
    val list = rememberLazyListState()
    LaunchedEffect(selected) {
        val index = chapters.indexOf(selected)
        if (index >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.scrollToItem(index)
    }
    Text("UP 主章节与看点 · ${chapters.size}",Modifier.padding(vertical = 12.dp),color = secondary,fontSize = 15.sp)
    LazyColumn(Modifier.fillMaxSize(),state = list,verticalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(chapters) { index, mark ->
            val current = mark == selected
            val color = if (current) pink else primary
            Row(Modifier.fillMaxWidth().heightIn(min = 58.dp)
                .choiceTarget(current,RoundedCornerShape(16.dp)) { if (!locked) player?.seek(mark.start) }
                .padding(12.dp,8.dp),verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (current) "▸" else (index+1).toString().padStart(2,'0'),color = if (current) pink else secondary,fontSize = 14.sp)
                Text((if (mark.kind == MarkKind.POINT) "看点 · " else "") + mark.title,Modifier.weight(1f),
                    color = color,fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 16.sp,maxLines = 2,overflow = TextOverflow.Ellipsis)
                Text(timeLabel(mark.start/1000),color = color,fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun NoticeAction(label: String, emphasized: Boolean = false, click: () -> Unit) {
    Box(Modifier.height(42.dp).background(if (emphasized) Color(0xFFFF95BB) else Color.White.copy(.13f),CircleShape)
        .target(CircleShape,click).padding(horizontal = 12.dp),contentAlignment = Alignment.Center) {
        Text(label,color = if (emphasized) Color(0xFF171B2C) else Color.White,fontSize = 15.sp,fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun BoxScope.SkipNotice(player: Playback, state: PlayerMarks) {
    if (player.previewMs != null) return
    val prompt = state.prompt
    val last = state.receipt
    if (prompt == null && last == null) return
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val slide by animateFloatAsState(if (shown) 1f else 0f,tween(210),label = "跳过提示")
    Column(Modifier.align(Alignment.BottomEnd).padding(14.dp).widthIn(max = 336.dp)
        .zOffset { 26.dp.toPx() }.graphicsLayer { translationX = (1-slide)*size.width; alpha = slide }
        .background(Color(0xEE101C31),RoundedCornerShape(22.dp)).padding(14.dp,10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (prompt != null) {
            val mark = prompt.mark
            val end = timeLabel(mark.end/1000)
            val remaining = if (prompt.seconds > 0) " · ${prompt.seconds} 秒" else ""
            val title = if (prompt.automatic) "即将跳过${mark.title}" else "${mark.title} · 提醒跳过"
            Text(title + remaining,color = mark.tint(),fontSize = 18.sp,fontWeight = FontWeight.Bold)
            Text("${mark.source.label} · ${timeLabel(mark.start/1000)} – $end",color = Color.White,fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!prompt.automatic) NoticeAction("跳至结束 $end",true) {
                    if (state.prompt?.mark == mark && player.position < mark.end) state.jump(mark)
                }
                NoticeAction("取消本次") { if (state.prompt?.mark == mark) state.cancel() }
            }
        }
        if (last != null) {
            val mark = last.mark
            val end = timeLabel(mark.end/1000)
            val seconds = String.format(Locale.ROOT,"%.3f",last.skippedMs / 1000.0).trimEnd('0').trimEnd('.')
            Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("已跳过${mark.title} · $seconds 秒",color = mark.tint(),fontSize = 17.sp,fontWeight = FontWeight.Bold)
                    Text("${mark.source.label} · ${timeLabel(last.from/1000)} → $end",color = Color.White,fontSize = 14.sp)
                }
                NoticeAction("撤销") { if (state.receipt == last) state.undo() }
            }
        }
    }
}
