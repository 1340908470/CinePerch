package ink.tooru.bicobico.content

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import ink.tooru.bicobico.data.*

internal const val FEED_TITLE = "随心看"

@Composable
internal fun EmptyFeed(feed: WatchFeed, exit: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(18.dp),contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 460.dp).fillMaxHeight(),verticalArrangement = Arrangement.Center) {
            if (feed.editing) FeedSettings(feed)
            else {
                Text("$FEED_TITLE · ${feed.channel.label}",color = primary,fontSize = 22.sp)
                Text(feed.queue.filter.summary,color = secondary,modifier = Modifier.padding(vertical = 12.dp))
                Text(if (feed.loading) "正在查找符合条件的视频…" else feed.notice ?: "暂时没有匹配的视频",color = secondary)
                Row(Modifier.padding(top = 16.dp),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!feed.loading) {
                        Action("继续查找",onClick = feed::request)
                        Action("调整筛选",selected = true) { feed.editing = true }
                    }
                    Action("退出",onClick = exit)
                }
            }
        }
    }
}

@Composable
internal fun FeedPlaylist(feed: WatchFeed, locked: Boolean) {
    val queue = feed.queue
    val current = queue.current ?: return
    Section("${feed.channel.label} · ${queue.upcoming.size + 1} 个视频")
    LazyColumn(Modifier.fillMaxSize(),verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = current.bvid) {
            Text("正在播放",color = pink,fontSize = 14.sp)
            Related(current,enabled = false) {}
        }
        items(queue.upcoming,key = { it.bvid }) { item ->
            Related(item,enabled = !locked) { feed.advance(item) }
        }
        if (feed.loading) item { Text("正在补充视频…",color = secondary) }
        else if (feed.notice != null || queue.upcoming.isEmpty()) item {
            Notice(feed.notice ?: "没有更多符合条件的视频",if (locked) null else feed::request)
        }
    }
}

@Composable
private fun NumberInput(label: String, value: String, modifier: Modifier, change: (String) -> Unit) {
    TextField(value = value,onValueChange = { next ->
        if (next.length <= 5 && next.all { it in '0'..'9' }) change(next)
    },modifier = modifier.semantics { contentDescription = label },
        placeholder = { Text(label) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}

private val durations = listOf(null to null,null to 5,5 to 10,10 to 20,20 to null)
private val durationLabels = listOf("不限","5 分钟内","5–10 分钟","10–20 分钟","20 分钟以上","自定义")

@Composable
internal fun FeedSettings(feed: WatchFeed, exit: (() -> Unit)? = null) {
    val saved = feed.queue.filter
    // With no current video, allow several changes before starting playback.
    var draft by remember(saved) { mutableStateOf(saved) }
    val filter = if (exit == null) draft else saved
    var custom by remember { mutableStateOf(false) }
    var customHistory by remember { mutableStateOf(false) }
    var seconds by remember { mutableStateOf("") }
    var low by remember { mutableStateOf("") }
    var high by remember { mutableStateOf("") }
    val index = durations.indexOf(filter.minMinutes to filter.maxMinutes)
    val customFilter = filter.copy(minMinutes = low.toIntOrNull(),maxMinutes = high.toIntOrNull())
    fun change(next: WatchFilter) {
        if (exit == null) draft = next
        else if (next != saved) feed.applyFilter(next)
    }
    // Don't auto-advance while a keyboard edit is in progress. Manual navigation stays available.
    if (exit != null) DisposableEffect(feed,custom,customHistory) {
        feed.editing = custom || customHistory
        onDispose { feed.editing = false }
    }
    Column(Modifier.fillMaxSize().padding(vertical = 12.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (exit != null) Group("随心看设置") {
                Setting("自动播放下一条",feed.automatic,change = feed::autoplay)
                val options = listOf(0,5,10,30,-1,-2)
                DropdownSetting("观看历史",feed.historySeconds,options,{ value ->
                    when (value) {
                        -2 -> "自定义秒数"
                        -1 -> "不记录"
                        0 -> "正常记录"
                        else -> "看满 ${value} 秒记录"
                    }
                }) { value ->
                    customHistory = value == -2
                    if (customHistory) seconds = feed.historySeconds.takeIf { it > 0 }?.toString().orEmpty()
                    else feed.changeHistory(value)
                }
                if (customHistory) {
                    val threshold = seconds.toIntOrNull() ?: 0
                    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NumberInput("观看秒数",seconds,Modifier.weight(1f)) { seconds = it }
                        Text("秒",color = secondary,fontSize = 15.sp)
                        Action("取消") { customHistory = false }
                        Action("确定",selected = true,enabled = threshold > 0) {
                            feed.changeHistory(threshold)
                            customHistory = false
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("视频时长",color = secondary,fontSize = 15.sp)
                val labels = if (index < 0 && !custom)
                    durationLabels.dropLast(1) + filter.summary else durationLabels
                OptionGrid(labels,if (custom || index < 0) durations.size else index,3,"时长") { i ->
                    custom = i == durations.size
                    if (custom) {
                        low = filter.minMinutes?.toString().orEmpty()
                        high = filter.maxMinutes?.toString().orEmpty()
                    } else {
                        val (min,max) = durations[i]
                        change(filter.copy(minMinutes = min,maxMinutes = max))
                    }
                }
                if (custom) {
                    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberInput("最短",low,Modifier.weight(1f)) { low = it }
                        Text("至",color = secondary)
                        NumberInput("最长",high,Modifier.weight(1f)) { high = it }
                        Text("分钟",color = secondary,fontSize = 15.sp)
                    }
                    if (!customFilter.valid) Text("最长时长需大于零，且不小于最短时长",color = pink,fontSize = 14.sp)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp,Alignment.End)) {
                        Action("取消") { custom = false }
                        Action("确定",selected = true,enabled = customFilter.valid) { change(customFilter); custom = false }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(10.dp,Alignment.CenterHorizontally)) {
            if (exit == null) {
                Action("取消") { feed.editing = false }
                Action("应用并查找",selected = true,enabled = !custom) { feed.applyFilter(filter) }
            } else {
                if (saved != WatchFilter()) Action("重置筛选") {
                    custom = false
                    change(WatchFilter())
                }
                Action("退出$FEED_TITLE",onClick = exit)
            }
        }
    }
}
