package ink.tooru.bicobico.content

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.res.painterResource
import com.pico.spatial.ui.design.Icon
import ink.tooru.bicobico.R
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
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.*
import kotlinx.coroutines.delay

// Preserve the reviewed marker hues on dark glass, and provide darker ink on light glass.
@Composable
internal fun VideoMark.tint(): Color {
    if (source == MarkSource.UP) return pink
    val hue = when {
        source == MarkSource.OFFICIAL || kind == MarkKind.HIGHLIGHT ->
            Color(0xFFFFCB76) // design-style: fixed-figma-color timeline-demo/style.css --gold
        kind == MarkKind.INTERACTION -> Color(0xFFC6ACFF) // design-style: fixed-figma-color timeline-demo/ui.js interaction
        else -> Color(0xFF60F5CD) // design-style: fixed-figma-color timeline-demo/style.css --mint
    }
    return if (primary.red > .5f) hue else lerp(hue,Color.Black,.42f)
}

// Native backgroundMaterial owns a separate surface which escapes animated hover
// clips. Keep the toolbar tint and its contents in a single composited layer.
@Composable
internal fun Modifier.timelineSurface(shape: Shape) =
    background(panelBacking.copy(.81f),shape).background(primary.copy(.12f),shape)

@Composable
internal fun TopTimeline(player: Playback, timeline: VideoTimeline, state: PlayerMarks, width: Dp, locked: Boolean) {
    Augment(anchor = NormalizedPoint3D.TopFront,alignment = AugmentContentAlignment.BottomCenter,
        offset = DpOffset3D(0.dp,(-16).dp,0.dp),enableMaterialBackground = false) {
        val tracks = timeline.tracks
        val spatial = remember { SpatialBuild.isSpatialPlatform() }
        val position = player.previewMs ?: player.position
        val duration = player.duration.coerceAtLeast(1)
        val panel = (width*.95f).coerceAtLeast(292.dp)
        val gutter = if (tracks.isEmpty()) 0.dp else SOURCE_WIDTH.dp
        val rail = panel - RAIL_INSET.dp*2 - gutter
        val targets = remember(tracks,rail,duration) { tracks.map { it.targets(rail.value,duration) } }
        val current = timeline.chapters.chapterAt(position)
        val context = LocalContext.current
        val capsulePx = with(LocalDensity.current) { CAPSULE_HEIGHT.dp.roundToPx() }

        // A controller sends Enter/Move/Exit, even across presses. Keep a single stable
        // listener so replacing a child while pressed cannot strand its hover state.
        var inside by remember { mutableStateOf(false) }
        var pointerDp by remember { mutableStateOf<Offset?>(null) }
        var focus by remember { mutableStateOf(false) }
        var expanded by remember { mutableStateOf(false) }
        val engaged = inside || focus
        LaunchedEffect(engaged) {
            if (!engaged) delay(COLLAPSE_DELAY)
            expanded = engaged
        }
        val pointer = Modifier.pointerInput(capsulePx) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    when (event.type) {
                        PointerEventType.Enter,PointerEventType.Move,
                        PointerEventType.Press,PointerEventType.Release -> {
                            val change = event.changes.first()
                            // A gaze pinch has no preceding pointer enter. Let the compositor
                            // handle it, including the spatial clip, through release.
                            if (event.type == PointerEventType.Enter || pointerDp != null ||
                                (event.type == PointerEventType.Move && !change.pressed)) {
                                pointerDp = change.position / density
                                inside = acceptsHover(change.position.y,size.height,capsulePx,expanded)
                            }
                        }
                        PointerEventType.Exit -> {
                            inside = false
                            pointerDp = null
                        }
                    }
                }
            }
        }
        val reveal = animateFloatAsState(if (expanded) 1f else 0f,tween(190),label = "时间轴展开").value
        // PICO evaluates gaze effects in the compositor. Never put a shared hover
        // group above mark triggers or their captions: group membership is inherited.
        val gaze = spatial && pointerDp == null && !expanded && reveal == 0f
        val links = remember(tracks,gaze) {
            if (!gaze) emptyMap() else tracks.flatMap { it.marks }.associateWith { SpatialHoverEffectGroup.obtain() }
        }
        var focusedMark by remember(tracks,expanded) { mutableStateOf<VideoMark?>(null) }
        val inspected = if (!expanded) null else if (inside) pointerDp?.let {
            inspectedTarget(targets,it.x-RAIL_INSET-SOURCE_WIDTH,it.y)
        } else focusedMark
        val disclosure = if (!gaze) Modifier.graphicsLayer {
            alpha = reveal
            translationY = size.height * (1-reveal) * .26f
        } else Modifier.spatialHoverEffect { hover ->
            val open = hover.isActive
            val top = hoverClipTop(hover.size.height,capsulePx,open)
            animation(spatialTween(durationMillis = 180,delayMillis = if (open) 0 else COLLAPSE_DELAY.toInt())) {
                clipShape(RoundedCornerShape(22.dp),IntSize(hover.size.width,hover.size.height-top),IntOffset(0,top))
            }
        }
        val pinch = if (!gaze || locked || tracks.isEmpty()) Modifier else Modifier.pointerInput(targets,state) {
            detectSpatialTapGesture(context) { tap ->
                if (tap.interactionKind == InteractionKind.GazePinch) {
                    val x = tap.position.x / density - RAIL_INSET - SOURCE_WIDTH
                    pinchTarget(targets,x,tap.position.y / density)?.let { state.jump(it) }
                }
            }
        }
        val renderRows = spatial || expanded || reveal > 0f
        val summary = current?.description(false) ?: "全片进度   ${timeLabel(position/1000)} / ${timeLabel(duration/1000)}"
        Box(Modifier.width(panel).height(timelineHeight(tracks.size,renderRows).dp)
            .then(pointer).then(if (gaze) disclosure else Modifier).then(pinch)
            .onFocusChanged { focus = it.hasFocus }.focusGroup(),
            contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.fillMaxWidth().height(CAPSULE_HEIGHT.dp).timelineSurface(CircleShape).focusable()
                .padding(horizontal = RAIL_INSET.dp)) {
                if (tracks.isNotEmpty()) Text(timeLabel(position/1000),
                    Modifier.align(Alignment.CenterStart).width(gutter),fontSize = 15.sp,color = primary,maxLines = 1)
                Box(Modifier.align(Alignment.TopCenter).height(21.dp).fillMaxWidth().padding(horizontal = gutter),contentAlignment = Alignment.Center) {
                    if (expanded) {
                        Text(inspected?.let { it.description(timeline.dim(it)) } ?: summary,
                            fontSize = 15.sp,color = primary,maxLines = 1,overflow = TextOverflow.Ellipsis)
                    }
                    links.forEach { (mark,link) ->
                        Text(mark.description(timeline.dim(mark)),Modifier
                            .spatialHoverEffectGroup(link.behavior(SpatialHoverEffectGroup.Behavior.Responder))
                            .spatialHoverEffect { hover ->
                                animation(spatialTween(durationMillis = 80)) { alpha(if (hover.isActive) 1f else 0f) }
                            },color = primary,fontSize = 15.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
                    }
                    // The caption is a readout. Give the base its own hit surface so
                    // looking at the readout cannot light up the last responder.
                    if (gaze) Box(Modifier.matchParentSize().spatialHoverEffect { hover ->
                        alpha(if (hover.isActive) 1f else 0f)
                    }.timelineSurface(CircleShape),contentAlignment = Alignment.Center) {
                        Text(summary,
                            fontSize = 15.sp,color = primary,maxLines = 1,overflow = TextOverflow.Ellipsis)
                    }
                }
                tracks.forEachIndexed { i, track ->
                    val inset = miniTrackInset(i).dp
                    val miniWidth = rail - inset*2
                    Box(Modifier.align(Alignment.BottomEnd).offset(x = -inset,y = -miniTrackBottom(i).dp)
                        .width(miniWidth).height(2.dp).clip(CircleShape)) {
                        track.marks.forEach { mark ->
                            val x = miniWidth * (mark.start.toFloat()/duration)
                            val w = (miniWidth * ((mark.end-mark.start).toFloat()/duration)).coerceAtLeast(3.dp)
                            Spacer(Modifier.offset(x = x.coerceAtMost(miniWidth-3.dp)).width((w-1.dp).coerceAtLeast(2.dp))
                                .fillMaxHeight().background(mark.tint().copy(if (timeline.dim(mark)) .27f else .63f),CircleShape))
                        }
                    }
                }
                val ratio = (position.toFloat()/duration).coerceIn(0f,1f)
                Box(Modifier.align(Alignment.BottomEnd).padding(bottom = 6.dp).width(rail).height(6.dp)
                    .background(primary.copy(.15f),CircleShape)) {
                    Spacer(Modifier.fillMaxWidth(ratio).fillMaxHeight().background(pink,CircleShape))
                    Spacer(Modifier.align(Alignment.CenterStart).offset(x = (rail-12.dp)*ratio)
                        .requiredSize(12.dp).background(Color.White,CircleShape))
                }
            }
            if (renderRows) tracks.forEachIndexed { i,track ->
                val distance = ((i+1)*ROW_PITCH).dp
                val inset = ((i+1)*3).dp
                Row(Modifier.offset(y = -distance).width(panel-inset*2).height(ROW_HEIGHT.dp)
                    .then(if (gaze) Modifier else disclosure).timelineSurface(CircleShape).padding(horizontal = RAIL_INSET.dp-inset),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(track.source.label,Modifier.width(gutter),color = secondary,fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,maxLines = 1)
                    Box(Modifier.width(rail).fillMaxHeight(),contentAlignment = Alignment.CenterStart) {
                        if (track.source != MarkSource.UP)
                            Spacer(Modifier.fillMaxWidth().height(3.dp).background(primary.copy(.10f),CircleShape))
                        MarkRow(targets[i],timeline,current,inspected,expanded,locked,state,links) { mark,active ->
                            if (active) focusedMark = mark else if (focusedMark == mark) focusedMark = null
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkRow(targets: List<MarkTarget>,timeline: VideoTimeline,current: VideoMark?,inspected: VideoMark?,
                    expanded: Boolean,locked: Boolean,state: PlayerMarks,gazeTargets: Map<VideoMark,SpatialHoverEffectGroup>,
                    onFocus: (VideoMark,Boolean) -> Unit) {
    val rowHeight = ROW_HEIGHT.dp
    fun Modifier.inspectMark(mark: VideoMark): Modifier {
        val link = gazeTargets[mark] ?: return this
        return this
            .spatialHoverEffectGroup(link.behavior(SpatialHoverEffectGroup.Behavior.Trigger))
            .spatialHoverEffect { gaze ->
                animation(spatialTween(durationMillis = 110)) { alpha(if (gaze.isActive) 1f else .94f) }
            }
    }
    // The interval itself is inspectable, but only its end button can skip.
    targets.forEach { target ->
        val mark = target.mark
        if (mark.skippable) {
            Box(Modifier.offset(x = target.stripLeft.dp).width(target.stripWidth.dp).height(rowHeight)
                .inspectMark(mark),contentAlignment = Alignment.Center) {
                Spacer(Modifier.fillMaxWidth().height(6.dp)
                    .background(mark.tint().copy(if (timeline.dim(mark)) .32f else .84f),CircleShape))
            }
        }
    }
    targets.forEach { target ->
        val mark = target.mark
        val tint = mark.tint()
        val dim = timeline.dim(mark)
        val selected = mark == current
        val left = target.left.dp
        val size = target.width.dp
        val hot = inspected == mark
        val action = if (expanded && !locked && mark.kind != MarkKind.FULL) Modifier
            .semantics { contentDescription = mark.description(dim); this.selected = selected }
            .onFocusChanged { onFocus(mark,it.isFocused) }
            .clickable(interactionSource = null,indication = null,role = Role.Button) { state.jump(mark) }
            else Modifier
        val button = Modifier.offset(x = left).size(size,rowHeight).graphicsLayer { alpha = if (dim && !hot) .56f else 1f }
            .clip(CircleShape).inspectMark(mark).then(action)
        if (mark.source == MarkSource.UP) {
            Box(button.padding(4.dp).background(if (selected || hot) panelBacking.copy(.68f) else Color.Transparent,CircleShape),
                contentAlignment = Alignment.Center) {
                Text(mark.chapterLabel,color = if (selected) pink else primary,
                    fontWeight = if (selected || hot) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 16.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
        } else {
            val labelLeft = target.labelLeft
            if (labelLeft != null) Box(Modifier.offset(x = labelLeft.dp).size(target.labelWidth.dp,rowHeight)
                .inspectMark(mark),contentAlignment = Alignment.Center) {
                Text(target.name,Modifier.background(panelBacking.copy(.82f),CircleShape).padding(horizontal = 7.dp,vertical = 4.dp),
                    color = if (dim && !hot) secondary else tint,fontSize = 15.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
            Box(button,contentAlignment = Alignment.Center) {
                Box(Modifier.size(if (hot) 36.dp else 32.dp).background(tint,CircleShape),
                    contentAlignment = Alignment.Center) {
                    val ink = if (primary.red > .5f) Color.Black else Color.White
                    when (mark.kind) {
                        MarkKind.HIGHLIGHT -> Text("★",color = ink,fontSize = 17.sp)
                        MarkKind.FULL -> Text("标",color = ink,fontSize = 15.sp)
                        else -> Icon(painterResource(R.drawable.ic_player_next),"跳至结束",Modifier.size(19.dp),tint = ink)
                    }
                }
            }
        }
    }
}
