package ink.tooru.bicobico.content

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import ink.tooru.bicobico.data.bulletSegment
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import ink.tooru.bicobico.data.Bullet
import ink.tooru.bicobico.data.timeLabel
import ink.tooru.bicobico.player.Playback
import kotlinx.coroutines.flow.conflate
import androidx.compose.ui.res.painterResource
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.IconButton
import com.pico.spatial.ui.design.IconButtonDefaults
import com.pico.spatial.ui.foundation.tooltip
import ink.tooru.bicobico.R
import kotlin.math.abs

// Upper bound keeps simultaneous messages together and never highlights a future one.
internal fun currentBullet(items: List<Bullet>, time: Long): Int {
    var lo = 0
    var hi = items.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (items[mid].ms <= time) lo = mid + 1 else hi = mid
    }
    return lo - 1
}

@Composable
internal fun BulletTimeline(player: Playback?, archive: BulletArchive, count: Long) {
    DisposableEffect(archive) {
        archive.expanded = true
        onDispose { archive.expanded = false }
    }
    val list = archive.list
    var pressed by remember(archive) { mutableStateOf(false) }
    // Stop the ongoing scroll on contact. Only a real vertical drag latches manual mode.
    val touch = Modifier.pointerInput(archive) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false,pass = PointerEventPass.Initial)
            pressed = true
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val move = event.changes.firstOrNull { it.id == down.id } ?: break
                    val delta = move.position - down.position
                    if (abs(delta.y) > maxOf(viewConfiguration.touchSlop,abs(delta.x))) archive.browsing = true
                    if (!move.pressed) break
                }
            } finally { pressed = false }
        }
    }
    val manual = remember(archive) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) archive.browsing = true
                return Offset.Zero
            }
        }
    }
    val bullets = archive.items
    val index by remember(player,archive) {
        derivedStateOf { currentBullet(archive.items,player?.position ?: 0L) }
    }
    // Finish each short animation, then catch up to the most recent tick on busy videos.
    LaunchedEffect(player,archive,archive.browsing,pressed) {
        if (pressed || archive.browsing || player == null) return@LaunchedEffect
        snapshotFlow { index }.conflate().collect { active ->
            if (pressed || archive.browsing || archive.items.isEmpty()) return@collect
            val first = (active - 1).coerceAtLeast(0)
            val distance = abs(list.firstVisibleItemIndex - first)
            if (distance > 12) list.scrollToItem(first)
            else if (distance > 0 || list.firstVisibleItemScrollOffset != 0) list.animateScrollToItem(first)
        }
    }
    LaunchedEffect(archive, count) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.map { it.index } }
            .conflate().collect { visible ->
                if (visible.isEmpty() || bullets.isEmpty()) return@collect
                val first = visible.first()
                val last = visible.last()
                if (first <= 2) bullets.getOrNull(first)?.let { archive.request((bulletSegment(it.ms) - 1L).coerceAtLeast(1L)) }
                if (last >= bullets.lastIndex - 4) bullets.lastOrNull()?.let { archive.request((bulletSegment(it.ms) + 1L).coerceAtMost(count)) }
            }
    }
    LaunchedEffect(archive, count, archive.items.size, archive.loaded) {
        if (archive.items.size < 10 && archive.loaded < count) archive.request((archive.current + 1L).coerceAtMost(count))
    }
    Row(Modifier.fillMaxWidth().height(46.dp),verticalAlignment = Alignment.CenterVertically) {
        if (archive.failed) RefreshButton("重试加载弹幕",onClick = archive::retryMissing)
        else Text(timeLabel((player?.position ?: 0L)/1000),color = secondary,fontSize = 15.sp)
    }
    if (bullets.isEmpty()) {
        Notice(when {
            archive.failed -> "弹幕加载失败"
            !archive.ready -> "正在加载弹幕…"
            archive.loaded < count -> "当前分段暂无弹幕"
            else -> "此视频暂无弹幕"
        })
        return
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().then(touch).nestedScroll(manual),state = list,
            contentPadding = PaddingValues(bottom = 64.dp)) {
            items(bullets,key = { it.rowKey }) { b ->
                val active = b.ms == bullets.getOrNull(index)?.ms
                val shape = RoundedCornerShape(12.dp)
                val seekable = player != null && player.ready && !player.live && b.ms in 0..player.duration && player.duration > 0
                Row(Modifier.fillMaxWidth().semantics { selected = active }
                    .then(if (seekable) Modifier.choiceTarget(active,shape) { player?.seek(b.ms) } else Modifier)
                    .padding(10.dp,11.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(timeLabel(b.ms/1000),color = if (seekable) accent else secondary,fontSize = 14.sp)
                    EmoteText(b.text,b.emotes,16,22,player = player,textColor = if (active) pink else primary)
                }
            }
        }
        if (archive.browsing) {
            IconButton(
                onClick = { archive.browsing = false },shape = CircleShape,
                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).tooltip(text = "跟随播放进度"),
                size = IconButtonDefaults.iconButtonSize(48.dp),
                colors = IconButtonDefaults.iconButtonColors(containerColor = pink,contentColor = panelBacking)
            ) {
                Icon(painterResource(R.drawable.ic_target),"跟随播放进度",Modifier.size(25.dp))
            }
        }
    }
}
