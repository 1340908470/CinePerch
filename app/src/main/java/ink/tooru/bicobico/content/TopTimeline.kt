package ink.tooru.bicobico.content

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.hover.SpatialHoverEffectGroup
import com.pico.spatial.core.platform.SpatialBuild
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.hover.spatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.tween as spatialTween
import com.pico.spatial.ui.foundation.layout.zOffset
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.*
import kotlinx.coroutines.delay

private val glass = Color(0xEE131F34)
private val progressPink = Color(0xFFFF93B6)
internal fun VideoMark.tint() = when {
    source == MarkSource.UP -> Color(0xFF86D8FF)
    source == MarkSource.OFFICIAL || kind == MarkKind.HIGHLIGHT -> Color(0xFFFFCB76)
    kind == MarkKind.INTERACTION -> Color(0xFFC8AAFF)
    else -> Color(0xFF63E8C4)
}

private fun VideoMark.description(): String {
    if (kind == MarkKind.FULL) return "空降助手 · $title"
    val label = if (source == MarkSource.UP) "${kind.label} · $title" else title
    val time = timeLabel(start/1000)
    val target = timeLabel(end/1000)
    val range = if (kind == MarkKind.HIGHLIGHT) time else "$time – $target"
    return "${source.label} · $label    $range    " + if (skippable) "跳至结束 $target" else "定位 $time"
}

// Each panel is anchored by its bottom edge. The video and its native toolbar never resize.
@Composable
internal fun TopTimeline(player: Playback, timeline: VideoTimeline, state: PlayerMarks, width: Dp, locked: Boolean) {
    Augment(anchor = NormalizedPoint3D.TopFront,alignment = AugmentContentAlignment.BottomCenter,
        offset = DpOffset3D(0.dp,(-16).dp,0.dp),enableMaterialBackground = false) {
        val input = remember { MutableInteractionSource() }
        val hover by input.collectIsHoveredAsState()
        var focus by remember { mutableStateOf(false) }
        var expanded by remember { mutableStateOf(false) }
        LaunchedEffect(hover,focus) {
            if (!hover && !focus) delay(420)
            expanded = hover || focus
        }
        val reveal = animateFloatAsState(if (expanded) 1f else 0f,tween(190),label = "时间轴展开").value
        val spatial = remember { SpatialBuild.isSpatialPlatform() }
        val group = remember { SpatialHoverEffectGroup.obtain() }
        val tracks = timeline.tracks
        val gazeTargets = remember(tracks,spatial) {
            if (!spatial) emptyMap() else tracks.flatMap { it.marks }.associateWith { SpatialHoverEffectGroup.obtain() }
        }
        val position = player.previewMs ?: player.position
        val duration = player.duration.coerceAtLeast(1)
        val rail = (width*.95f-32.dp).coerceAtLeast(260.dp)
        val current = timeline.chapters.chapterAt(position)
        var inspected by remember(tracks) { mutableStateOf<VideoMark?>(null) }
        // PICO gaze runs in the compositor. Use the same group for the entire stack, including gaps.
        // Pointer/keyboard animation also works on devices without compositor hover.
        fun Modifier.revealRow(distance: Dp): Modifier = if (!spatial) graphicsLayer {
            alpha = reveal
            translationY = distance.toPx() * (1-reveal)
        } else spatialHoverEffectGroup(group).spatialHoverEffect { gaze ->
            val open = gaze.isActive || expanded
            animation(spatialTween(durationMillis = 190,delayMillis = if (open || reveal > 0) 0 else 420)) {
                alpha(if (gaze.isActive) 1f else reveal)
                offset(0.dp,if (gaze.isActive) 0.dp else distance * (1-reveal))
            }
        }
        Box(Modifier.width(rail+32.dp).height((44 + tracks.size*48).dp)
            .hoverable(input).onFocusChanged { focus = it.hasFocus }.focusable()
            .spatialHoverEffectGroup(group).spatialHoverEffect { scale(1f) },
            contentAlignment = Alignment.BottomCenter) {
            val label = inspected ?: current
            Box(Modifier.fillMaxWidth().height(44.dp).clip(CircleShape).background(glass)
                .border(1.dp,Color.White.copy(.20f),CircleShape).padding(horizontal = 16.dp)) {
                Text(label?.description() ?: "全片进度   ${timeLabel(position/1000)} / ${timeLabel(duration/1000)}",
                    Modifier.align(Alignment.TopCenter).padding(top = 3.dp).revealRow(0.dp),
                    fontSize = 14.sp,color = label?.tint() ?: Color.White,maxLines = 1,overflow = TextOverflow.Ellipsis)
                // A gaze-only focus need not generate a Compose pointer event. Link each target
                // to its own caption without reading eye coordinates or dispatching a click.
                gazeTargets.forEach { (mark,link) ->
                    Box(Modifier.fillMaxWidth().height(22.dp)
                        .spatialHoverEffectGroup(link.behavior(SpatialHoverEffectGroup.Behavior.Responder))
                        .spatialHoverEffect { gaze -> alpha(if (gaze.isActive) 1f else 0f) }
                        .background(Color(0xFF131F34)),contentAlignment = Alignment.Center) {
                        Text(mark.description(),color = mark.tint(),fontSize = 14.sp,maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
                tracks.forEachIndexed { i, track ->
                    Box(Modifier.align(Alignment.BottomStart).offset(y = (-16-i*3).dp).width(rail).height(3.dp)
                        .graphicsLayer { alpha = if (spatial) 1f else 1-reveal }
                        .spatialHoverEffectGroup(group).spatialHoverEffect { gaze ->
                            animation(spatialTween(durationMillis = 160,delayMillis = if (gaze.isActive || expanded) 0 else 420)) {
                                alpha(if (gaze.isActive) 0f else 1-reveal)
                            }
                        }) {
                        track.marks.forEach { mark ->
                            val x = rail * (mark.start.toFloat()/duration)
                            val w = (rail * ((mark.end-mark.start).toFloat()/duration)).coerceAtLeast(3.dp)
                            Spacer(Modifier.offset(x = x).width(w).fillMaxHeight()
                                .background(mark.tint().copy(if (timeline.dim(mark)) .28f else .8f),CircleShape))
                        }
                    }
                }
                val ratio = (position.toFloat()/duration).coerceIn(0f,1f)
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp).width(rail).height(7.dp)
                    .background(Color.White.copy(.22f),CircleShape)) {
                    Spacer(Modifier.fillMaxWidth(ratio).fillMaxHeight().background(progressPink,CircleShape))
                    Spacer(Modifier.align(Alignment.CenterStart).offset(x = (rail-12.dp)*ratio)
                        .requiredSize(12.dp).background(Color.White,CircleShape))
                }
            }
            tracks.forEachIndexed { i,track ->
                val distance = ((i+1)*48).dp
                Box(Modifier.offset(y = -distance).width(rail).height(42.dp)
                    .zOffset { ((i+1)*4).dp.toPx() }.revealRow(distance-5.dp)
                    .background(glass,CircleShape).border(1.dp,Color.White.copy(.18f),CircleShape)) {
                    MarkRow(track,timeline,rail,duration,current,locked || (!spatial && !expanded),state,gazeTargets) { mark,active ->
                        if (active) inspected = mark else if (inspected == mark) inspected = null
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkRow(track: MarkTrack,timeline: VideoTimeline,rail: Dp,duration: Long,current: VideoMark?,
                    locked: Boolean,state: PlayerMarks,gazeTargets: Map<VideoMark,SpatialHoverEffectGroup>,
                    inspect: (VideoMark,Boolean) -> Unit) {
    val chapters = track.source == MarkSource.UP
    val targets = remember(track,rail,duration) {
        targetStarts(track.marks,rail.value,duration,if (chapters) 22f else 44f)
    }
    // Paint intervals before any touch targets so an overlapping interval cannot cover an arrow.
    track.marks.filter { it.skippable }.forEach { mark ->
        val x = rail * (mark.start.toFloat()/duration)
        val width = rail * ((mark.end-mark.start).toFloat()/duration)
        Spacer(Modifier.offset(x = x).width(width.coerceAtLeast(3.dp)).height(42.dp)
            .background(mark.tint().copy(if (timeline.dim(mark)) .32f else .84f),CircleShape))
    }
    track.marks.forEachIndexed { index,mark ->
        val end = rail * (mark.end.toFloat()/duration)
        val tint = mark.tint()
        val dim = timeline.dim(mark)
        val selected = mark == current
        val left = targets[index].dp
        val next = targets.getOrNull(index+1)?.dp ?: rail
        val size = if (chapters) (end-left).coerceAtLeast(22.dp).coerceAtMost(next-left)
            else 44.dp.coerceAtMost(next-left)
        val interactions = remember(mark) { MutableInteractionSource() }
        val hover by interactions.collectIsHoveredAsState()
        val focused by interactions.collectIsFocusedAsState()
        val hot = hover || focused
        LaunchedEffect(hot,mark) { inspect(mark,hot) }
        val link = gazeTargets[mark]
        val target = Modifier.offset(x = left).size(size,42.dp).graphicsLayer { alpha = if (dim && !hot) .56f else 1f }
            .semantics { contentDescription = mark.description(); this.selected = selected }
            .then(if (link == null) Modifier else Modifier.spatialHoverEffectGroup(link.behavior(SpatialHoverEffectGroup.Behavior.Trigger)))
            .clip(CircleShape).spatialHoverEffect { gaze ->
                animation(spatialTween(durationMillis = 120)) { scale(if (gaze.isActive) 1.05f else 1f) }
            }.clickable(interactionSource = interactions,indication = null,enabled = !locked && mark.kind != MarkKind.FULL,
                role = Role.Button) { state.jump(mark) }
        if (chapters) {
            Box(target.background(if (selected || hot) tint else tint.copy(.19f),CircleShape)
                .border(1.dp,tint.copy(.8f),CircleShape).padding(horizontal = 4.dp),contentAlignment = Alignment.Center) {
                Text(mark.title,color = if (selected || hot) glass else tint,fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
        } else {
            val name = if (mark.kind == MarkKind.FULL) "全片" else mark.title
            val labelWidth = 68.dp
            val previous = targets.getOrNull(index-1)?.dp?.plus(44.dp) ?: 0.dp
            val labelLeft = when {
                left - previous >= labelWidth -> left - labelWidth
                next - left - size >= labelWidth * (if (index == targets.lastIndex) 1 else 2) -> left + size
                else -> null
            }
            if (labelLeft != null) Box(Modifier.offset(x = labelLeft).size(labelWidth,42.dp),contentAlignment = Alignment.Center) {
                Text(name,Modifier.background(glass,CircleShape).padding(horizontal = 5.dp),
                    color = tint.copy(if (dim) .56f else 1f),fontSize = 14.sp,maxLines = 1)
            }
            Box(target,contentAlignment = Alignment.Center) {
                Box(Modifier.size(34.dp).background(glass,CircleShape).border(if (hot) 3.dp else 2.dp,tint,CircleShape),
                    contentAlignment = Alignment.Center) {
                    Text(when (mark.kind) { MarkKind.HIGHLIGHT -> "★"; MarkKind.FULL -> "标"; else -> "›|" },
                        color = tint,fontSize = 17.sp,fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
