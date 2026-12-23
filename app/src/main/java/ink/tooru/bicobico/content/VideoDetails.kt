package ink.tooru.bicobico.content

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.Playback
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val dateOnly = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val dateTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

internal fun publishedAt(seconds: Long, compact: Boolean = false): String {
    if (seconds <= 0) return ""
    return Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault()).format(if (compact) dateOnly else dateTime)
}

@Composable
internal fun Avatar(url: String, name: String, modifier: Modifier = Modifier) {
    Box(modifier.size(40.dp).clip(CircleShape).background(primary.copy(alpha = .07f)),
        contentAlignment = Alignment.Center) {
        Text(name.take(1), color = secondary, fontSize = 16.sp)
        if (url.isNotEmpty()) ListImage(url,Modifier.fillMaxSize(),128)
    }
}

internal fun tagKeyword(tag: String) = tag.trim { it.isWhitespace() || it == '#' || it == '＃' }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VideoDetails(clip: Clip, data: VideoInfo?, actions: VideoActions, player: Playback?,
                          source: Clip, loadTags: Boolean = true, search: (String) -> Unit) {
    val title = data?.title.orEmpty().ifBlank { clip.title }
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title,Modifier.weight(1f),fontSize = 21.sp,color = primary,fontWeight = FontWeight.Bold)
        // The detail response has no recommendation token or local resume position.
        MoreMenu(if (source.recommendationTrack != null || source.localHistory) source else clip)
    }
    if (title != clip.title) Text(clip.title, fontSize = 18.sp, color = primary)
    if (clip.author.isNotBlank() && clip.episode == 0L) Row(Modifier.author(clip.mid)
        .semantics { if (clip.mid > 0) contentDescription = "打开 UP 主主页" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!data?.avatar.isNullOrBlank()) Avatar(data!!.avatar, clip.author)
        Text(clip.author, color = pink, fontSize = 18.sp, fontWeight = FontWeight.Medium)
    }
    val facts = listOfNotNull(
        clip.tag.takeIf { clip.season > 0 && it.isNotBlank() },
        if (clip.views > 0) countLabel(clip.views) + if (clip.live) " 人气" else " 播放" else null,
        data?.danmaku?.let { "${countLabel(it)} 弹幕" },
        if (clip.duration > 0) timeLabel(clip.duration) else null
    )
    if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), color = secondary, fontSize = 16.sp)
    if (data != null && data.published > 0) Text(publishedAt(data.published), color = secondary, fontSize = 16.sp)
    if (clip.cardId.isNotEmpty()) VideoActionBar(clip,data,actions)
    var tags by remember(clip.bvid) { mutableStateOf(emptyList<String>()) }
    var retry by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(clip.bvid, retry, loadTags) {
        if (!loadTags || clip.bvid.isBlank()) return@LaunchedEffect
        failed = false
        try { tags = Bili.tags(clip.bvid) }
        catch (e: Exception) { e.readable(); failed = true }
    }
    if (clip.info.isNotBlank()) EmoteText(clip.info,emptyMap(),17,25,player = player,linkTitles = clip.linkTitles,
        selectable = true)
    val category = clip.tag.takeIf { clip.season == 0L }.orEmpty()
    val allTags = (data?.tags.orEmpty() + tags + category)
        .map(::tagKeyword).filter { it.isNotEmpty() }.distinct()
    if (allTags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        allTags.forEach { tag ->
            Box(Modifier.heightIn(min = 30.dp).background(primary.copy(alpha = .075f),CircleShape)
                .target(CircleShape) { search(tag) }.padding(horizontal = 10.dp,vertical = 4.dp),
                contentAlignment = Alignment.Center) {
                Text("#$tag", color = secondary, fontSize = 13.sp, lineHeight = 17.sp)
            }
        }
    }
    if (failed && data?.tags.isNullOrEmpty()) RefreshButton("重新加载标签") { retry++ }
    if (clip.bvid.isNotBlank()) Text(clip.bvid, color = secondary, fontSize = 15.sp)
}
