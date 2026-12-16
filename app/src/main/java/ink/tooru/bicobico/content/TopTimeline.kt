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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.foundation.gesture.data.InteractionKind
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

// The SDK evaluates both states of the hover DSL out of process. A clipped hover node
// participates in spatial hit testing. Alpha/translation alone do not bound the input area.
private fun Modifier.capsuleClip(group: SpatialHoverEffectGroup, height: Int, expanded: Boolean) =
    spatialHoverEffectGroup(group).spatialHoverEffect { gaze ->
        val open = expanded || gaze.isActive
        val top = hoverClipTop(gaze.size.height,height,open)
        animation(spatialTween(durationMillis = 180,delayMillis = if (open) 0 else COLLAPSE_DELAY.toInt())) {
            clipShape(RoundedCornerShape(22.dp),IntSize(gaze.size.width,gaze.size.height-top),IntOffset(0,top))
        }
    }

@Composable
internal fun TopTimeline(player: Playback, timeline: VideoTimeline, state: PlayerMarks, width: Dp, locked: Boolean) {
    Augment(anchor = NormalizedPoint3D.TopFront,alignment = AugmentContentAlignment.BottomCenter,
        offset = DpOffset3D(0.dp,(-16).dp,0.dp),enableMaterialBackground = false) {
        val baseInput = remember { MutableInteractionSource() }
        val stackInput = remember { MutableInteractionSource() }
        val baseHover by baseInput.collectIsHoveredAsState()
        val stackHover by stackInput.collectIsHoveredAsState()
        var focus by remember { mutableStateOf(false) }
        var expanded by remember { mutableStateOf(false) }
        val engaged = baseHover || stackHover || focus
        LaunchedEffect(engaged) {
            if (!engaged) delay(COLLAPSE_DELAY)
            expanded = engaged
        }
        val reveal = animateFloatAsState(if (expanded) 1f else 0f,tween(190),label = "时间轴展开").value
        val spatial = remember { SpatialBuild.isSpatialPlatform() }
        val group = remember { SpatialHoverEffectGroup.obtain() }
        val responder = remember(group) { group.behavior(SpatialHoverEffectGroup.Behavior.Responder) }
        val tracks = timeline.tracks
        val gazeTargets = remember(tracks,spatial) {
            if (!spatial) emptyMap() else tracks.flatMap { it.marks }.associateWith { SpatialHoverEffectGroup.obtain() }
        }
        val position = player.previewMs ?: player.position
        val duration = player.duration.coerceAtLeast(1)
        val panel = (width*.95f).coerceAtLeast(292.dp)
        val gutter = if (tracks.isEmpty()) 0.dp else SOURCE_WIDTH.dp
        val rail = panel - RAIL_INSET.dp*2 - gutter
        val targets = remember(tracks,rail,duration) { tracks.map { it.targets(rail.value,duration) } }
        val current = timeline.chapters.chapterAt(position)
        var inspected by remember(tracks,expanded) { mutableStateOf<VideoMark?>(null) }
        val context = LocalContext.current
        val capsulePx = with(LocalDensity.current) { CAPSULE_HEIGHT.dp.roundToPx() }
        val renderRows = spatial || expanded || reveal > 0f
        // Pointer and keyboard targets exist only while open. A gaze does not emit a Compose
        // hover event. Handle a confirmed gaze pinch only inside the system-clipped parent,
        // never with always-clickable invisible children or a raw window pointer listener.
        val spatialInput = if (!spatial) Modifier else Modifier.capsuleClip(group,capsulePx,expanded)
            .then(if (locked || expanded || tracks.isEmpty()) Modifier else
                Modifier.pointerInput(targets,state) {
                    detectSpatialTapGesture(context) { tap ->
                        if (tap.interactionKind == InteractionKind.GazePinch ||
                            tap.interactionKind == InteractionKind.RayBasedPinch) {
                            val x = tap.position.x / density - RAIL_INSET - SOURCE_WIDTH
                            pinchTarget(targets,x,tap.position.y / density)?.let { state.jump(it) }
                        }
                    }
                })
        fun Modifier.revealRow(distance: Dp): Modifier = if (!spatial) graphicsLayer {
            alpha = reveal
            translationY = distance.toPx() * (1-reveal)
        } else spatialHoverEffectGroup(responder).spatialHoverEffect { gaze ->
            val open = gaze.isActive || expanded
            animation(spatialTween(durationMillis = 190,delayMillis = if (open || reveal > 0) 0 else COLLAPSE_DELAY.toInt())) {
                alpha(if (gaze.isActive) 1f else reveal)
                offset(0.dp,if (gaze.isActive) 0.dp else distance * (1-reveal))
            }
        }
        Box(Modifier.width(panel).height(timelineHeight(tracks.size,renderRows).dp)
            .then(spatialInput).then(if (expanded) Modifier.hoverable(stackInput) else Modifier)
            .onFocusChanged { focus = it.hasFocus }.focusGroup(),
            contentAlignment = Alignment.BottomCenter) {
            val label = inspected ?: current
            Box(Modifier.fillMaxWidth().height(CAPSULE_HEIGHT.dp).clip(CircleShape)
                .hoverable(baseInput).focusable().background(glass)
                .border(1.dp,Color.White.copy(.20f),CircleShape).padding(horizontal = RAIL_INSET.dp)) {
                Box(Modifier.align(Alignment.TopCenter).padding(top = 2.dp).fillMaxWidth().height(21.dp)
                    .revealRow(0.dp),contentAlignment = Alignment.Center) {
                    Text(label?.description(timeline.dim(label)) ?: "全片进度   ${timeLabel(position/1000)} / ${timeLabel(duration/1000)}",
                        fontSize = 14.sp,color = label?.tint() ?: Color.White,maxLines = 1,overflow = TextOverflow.Ellipsis)
                    gazeTargets.forEach { (mark,link) ->
                        Box(Modifier.matchParentSize()
                            .spatialHoverEffectGroup(link.behavior(SpatialHoverEffectGroup.Behavior.Responder))
                            .spatialHoverEffect { gaze -> alpha(if (gaze.isActive) 1f else 0f) }
                            .background(Color(0xFF131F34)),contentAlignment = Alignment.Center) {
                            Text(mark.description(timeline.dim(mark)),color = mark.tint(),fontSize = 14.sp,maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                tracks.forEachIndexed { i, track ->
                    val inset = miniTrackInset(i).dp
                    val miniWidth = rail - inset*2
                    Box(Modifier.align(Alignment.BottomEnd).offset(x = -inset,y = -miniTrackBottom(i).dp)
                        .width(miniWidth).height(3.dp).clip(CircleShape)
                        .graphicsLayer { alpha = if (spatial) 1f else 1-reveal }
                        .spatialHoverEffectGroup(responder).spatialHoverEffect { gaze ->
                            animation(spatialTween(durationMillis = 160,delayMillis = if (gaze.isActive || expanded) 0 else COLLAPSE_DELAY.toInt())) {
                                alpha(if (gaze.isActive) 0f else 1-reveal)
                            }
                        }) {
                        track.marks.forEach { mark ->
                            val x = miniWidth * (mark.start.toFloat()/duration)
                            val w = (miniWidth * ((mark.end-mark.start).toFloat()/duration)).coerceAtLeast(3.dp)
                            Spacer(Modifier.offset(x = x.coerceAtMost(miniWidth-3.dp)).width(w).fillMaxHeight()
                                .background(mark.tint().copy(if (timeline.dim(mark)) .28f else .8f),CircleShape))
                        }
                    }
                }
                if (tracks.isNotEmpty()) Text(timeLabel(position/1000),
                    Modifier.align(Alignment.BottomStart).padding(bottom = 3.dp).width(gutter),
                    fontSize = 13.sp,color = Color.White,maxLines = 1)
                val ratio = (position.toFloat()/duration).coerceIn(0f,1f)
                Box(Modifier.align(Alignment.BottomEnd).padding(bottom = 8.dp).width(rail).height(7.dp)
                    .background(Color.White.copy(.22f),CircleShape)) {
                    Spacer(Modifier.fillMaxWidth(ratio).fillMaxHeight().background(progressPink,CircleShape))
                    Spacer(Modifier.align(Alignment.CenterStart).offset(x = (rail-12.dp)*ratio)
                        .requiredSize(12.dp).background(Color.White,CircleShape))
                }
            }
            if (renderRows) tracks.forEachIndexed { i,track ->
                val distance = ((i+1)*ROW_PITCH).dp
                Row(Modifier.offset(y = -distance).width(rail+gutter).height(ROW_HEIGHT.dp)
                    .zOffset { ((i+1)*4).dp.toPx() }.revealRow(distance-5.dp)
                    .background(glass,CircleShape).border(1.dp,Color.White.copy(.18f),CircleShape),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(gutter),contentAlignment = Alignment.Center) {
                        Text(track.source.label,color = track.marks.first().tint(),fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,maxLines = 1)
                    }
                    Box(Modifier.width(rail).fillMaxHeight()) {
                        MarkRow(targets[i],timeline,rail,duration,current,expanded,locked,state,gazeTargets) { mark,active ->
                            if (active) inspected = mark else if (inspected == mark) inspected = null
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkRow(targets: List<MarkTarget>,timeline: VideoTimeline,rail: Dp,duration: Long,current: VideoMark?,
                    expanded: Boolean,locked: Boolean,state: PlayerMarks,gazeTargets: Map<VideoMark,SpatialHoverEffectGroup>,
                    inspect: (VideoMark,Boolean) -> Unit) {
    val rowHeight = ROW_HEIGHT.dp
    val inputs = remember(targets) { targets.associate { it.mark to MutableInteractionSource() } }
    fun Modifier.inspectMark(mark: VideoMark): Modifier {
        val link = gazeTargets[mark]
        val pointer = if (expanded) hoverable(inputs.getValue(mark)) else this
        return if (link == null) pointer else pointer
            .spatialHoverEffectGroup(link.behavior(SpatialHoverEffectGroup.Behavior.Trigger))
            .spatialHoverEffect { gaze ->
                animation(spatialTween(durationMillis = 110)) { alpha(if (gaze.isActive) 1f else .94f) }
            }
    }
    // The interval itself is inspectable, but only its end button can skip.
    targets.forEach { (mark) ->
        if (mark.skippable) {
            val x = rail * (mark.start.toFloat()/duration)
            val width = rail * ((mark.end-mark.start).toFloat()/duration)
            Spacer(Modifier.offset(x = x).width(width.coerceAtLeast(3.dp)).height(rowHeight)
                .inspectMark(mark).background(mark.tint().copy(if (timeline.dim(mark)) .32f else .84f),CircleShape))
        }
    }
    targets.forEachIndexed { index,target ->
        val mark = target.mark
        val tint = mark.tint()
        val dim = timeline.dim(mark)
        val selected = mark == current
        val left = target.left.dp
        val next = targets.getOrNull(index+1)?.left?.dp ?: rail
        val size = target.width.dp
        val interactions = inputs.getValue(mark)
        val hover by interactions.collectIsHoveredAsState()
        val focused by interactions.collectIsFocusedAsState()
        val hot = expanded && (hover || focused)
        LaunchedEffect(hot,mark) { inspect(mark,hot) }
        val action = if (expanded && !locked && mark.kind != MarkKind.FULL) Modifier
            .semantics { contentDescription = mark.description(dim); this.selected = selected }
            .clickable(interactionSource = interactions,indication = null,role = Role.Button) { state.jump(mark) }
            else Modifier
        val button = Modifier.offset(x = left).size(size,rowHeight).graphicsLayer { alpha = if (dim && !hot) .56f else 1f }
            .clip(CircleShape).inspectMark(mark).then(action)
        if (mark.source == MarkSource.UP) {
            Box(button.background(if (selected || hot) tint else tint.copy(.19f),CircleShape)
                .border(1.dp,tint.copy(.8f),CircleShape).padding(horizontal = 4.dp),contentAlignment = Alignment.Center) {
                Text(mark.chapterLabel,color = if (selected || hot) glass else tint,fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
        } else {
            val name = if (mark.kind == MarkKind.FULL) "全片" else mark.title
            val labelWidth = (name.length*15+14).dp.coerceAtLeast(48.dp)
            val previous = targets.getOrNull(index-1)?.let { (it.left+it.width).dp } ?: 0.dp
            val labelLeft = when {
                left - previous >= labelWidth -> left - labelWidth
                next - left - size >= labelWidth * (if (index == targets.lastIndex) 1 else 2) -> left + size
                else -> null
            }
            if (labelLeft != null) Box(Modifier.offset(x = labelLeft).size(labelWidth,rowHeight)
                .inspectMark(mark),contentAlignment = Alignment.Center) {
                Text(name,Modifier.background(glass,CircleShape).padding(horizontal = 5.dp),
                    color = tint.copy(if (dim) .56f else 1f),fontSize = 14.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
            Box(button,contentAlignment = Alignment.Center) {
                Box(Modifier.size(34.dp).background(glass,CircleShape).border(if (hot) 3.dp else 2.dp,tint,CircleShape),
                    contentAlignment = Alignment.Center) {
                    Text(when (mark.kind) { MarkKind.HIGHLIGHT -> "★"; MarkKind.FULL -> "标"; else -> "›|" },
                        color = tint,fontSize = 17.sp,fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
