package ink.tooru.bicobico.content

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.Playback

internal class SubtitleState(initial: List<SubtitleTrack>?, private val prefs: SharedPreferences) {
    var tracks by mutableStateOf(initial)
    var enabled by mutableStateOf(prefs.getBoolean("subtitlesEnabled",false))
        private set
    private var language by mutableStateOf(prefs.getString("subtitleLanguage","").orEmpty())
    val selected get() = tracks?.preferredTrack(language)
    var expanded by mutableStateOf(false)
    var timeline by mutableStateOf<SubtitleTimeline?>(null)
    var failed by mutableStateOf(false)
    var retry by mutableIntStateOf(0)

    fun toggle(value: Boolean) {
        enabled = value
        prefs.edit().putBoolean("subtitlesEnabled",value).apply()
        timeline = null
        if (tracks != null) failed = false
    }

    fun choose(track: SubtitleTrack) {
        if (track != selected) timeline = null
        language = track.language
        prefs.edit().putString("subtitleLanguage",language).apply()
        if (!enabled) toggle(true)
    }
}

@Composable
internal fun rememberSubtitles(clip: Clip?, cached: PartSubtitles?, visible: Boolean,
                                prefs: SharedPreferences): SubtitleState {
    val account = LocalAccount.current
    val state = remember(clip?.cid,account.revision,prefs) {
        SubtitleState(cached?.takeIf { it.cid == clip?.cid }?.tracks,prefs)
    }
    val needed = state.enabled || visible || state.expanded
    LaunchedEffect(state,needed,state.retry) {
        if (needed && clip != null && !clip.live && clip.cid > 0 && state.tracks == null) {
            state.failed = false
            try {
                state.tracks = subtitleTracks(account.playerData(clip))
            } catch (e: Exception) { e.readable(); state.failed = true }
        }
    }
    val selected = if (state.enabled) state.selected else null
    LaunchedEffect(state,selected,state.retry) {
        if (selected != null) {
            state.failed = false
            try {
                state.timeline = selected.download()
            } catch (e: Exception) { e.readable(); state.failed = true }
        }
    }
    return state
}

@Composable
internal fun SubtitleSettings(state: SubtitleState) {
    val tracks = state.tracks
    Group("官方字幕") {
        val hint = when {
            state.failed -> null
            tracks == null -> "正在获取字幕…"
            tracks.isEmpty() -> "当前视频暂无字幕"
            state.enabled && state.timeline == null -> "正在加载字幕…"
            else -> null
        }
        Setting("显示字幕",state.enabled,hint = hint,change = state::toggle)
        val selected = state.selected
        if (selected != null && tracks != null) {
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(primary.copy(.08f)))
            DropdownSetting("语言",selected,tracks,{ it.label },state::choose)
        }
        if (state.failed) Choice("字幕加载失败，点击重试",false) {
            state.failed = false
            state.retry++
        }
    }
}

@Composable
internal fun SubtitleLayer(session: Playback, timeline: SubtitleTimeline, modifier: Modifier) {
    val line by remember(session,timeline) { derivedStateOf { timeline.at(session.position) } }
    if (line.isNotEmpty()) Text(line,modifier.padding(bottom = 28.dp).widthIn(max = 820.dp)
        .background(Color.Black.copy(.72f),RoundedCornerShape(7.dp)).padding(horizontal = 12.dp,vertical = 4.dp),
        color = Color.White,fontSize = 24.sp,textAlign = TextAlign.Center)
}
