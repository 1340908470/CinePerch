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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material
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

@Composable
internal fun ChapterList(player: Playback?, chapters: List<VideoMark>, locked: Boolean) {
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
private fun NoticeAction(label: String, click: () -> Unit) {
    Box(Modifier.height(40.dp).widthIn(min = 40.dp).target(CircleShape,click).padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center) {
        Text(label,color = if (label == "×") secondary else pink,fontSize = if (label == "×") 19.sp else 14.sp,
            fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun SkipNotice(player: Playback, state: PlayerMarks, width: Dp) {
    if (player.previewMs != null) return
    val prompt = state.prompt
    val last = state.receipt
    val change = player.seekFeedback.change
    if (prompt == null && last == null && change == null) return
    Augment(anchor = NormalizedPoint3D.BottomFront, alignment = AugmentContentAlignment.TopRight,
        offset = DpOffset3D(width * .475f,36.dp,0.dp),enableMaterialBackground = false) {
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        val slide by animateFloatAsState(if (shown) 1f else 0f,tween(170),label = "提示")
        Row(Modifier.graphicsLayer { translationX = (1-slide)*8.dp.toPx(); alpha = slide }
            .clip(CircleShape).backgroundMaterial(enable = true,style = Material.Regular)
            .padding(start = 16.dp,end = 3.dp),verticalAlignment = Alignment.CenterVertically) {
            if (change != null) {
                Text("已跳至 ${timeLabel(change.destination/1000)}",color = primary,fontSize = 14.sp)
                NoticeAction("撤回") {
                    player.seekFeedback.undoTarget(change)?.let { player.seek(it) }
                }
                NoticeAction("×") { player.seekFeedback.dismiss(change) }
            } else if (last != null) {
                Text("已跳过${last.mark.title} · ${last.secondsLabel} 秒",color = primary,fontSize = 14.sp)
                NoticeAction("撤销") { if (state.receipt == last) state.undo() }
            } else if (prompt != null) {
                val mark = prompt.mark
                val remaining = if (prompt.seconds > 0) " · ${prompt.seconds} 秒" else ""
                val title = if (prompt.automatic) "即将跳过${mark.title}" else mark.title
                Text(title + remaining,color = primary,fontSize = 14.sp)
                if (!prompt.automatic) NoticeAction("跳至 ${timeLabel(mark.end/1000)}") {
                    if (state.prompt?.mark == mark && player.position < mark.end) state.jump(mark)
                }
                NoticeAction("×") { if (state.prompt?.mark == mark) state.cancel() }
            }
        }
    }
}
