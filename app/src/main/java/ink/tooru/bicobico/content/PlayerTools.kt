package ink.tooru.bicobico.content

import androidx.compose.foundation.layout.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import com.pico.spatial.ui.design.menu.Menu
import com.pico.spatial.ui.design.menu.rememberMenuPositionProvider
import com.pico.spatial.ui.design.windows.popup.*
import ink.tooru.bicobico.data.Stream
import ink.tooru.bicobico.data.VideoMark
import ink.tooru.bicobico.data.chapterAt
import ink.tooru.bicobico.data.qualityLabel
import ink.tooru.bicobico.data.liveQualityLabel
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.*
import com.pico.spatial.ui.design.windows.*
import com.pico.spatial.ui.foundation.tooltip
import com.pico.spatial.ui.graphics.TooltipDirection
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.geometry.Rotation3D
import com.pico.spatial.ui.foundation.geometry.RotationAxis3D
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.platform.Material
import ink.tooru.bicobico.R
import ink.tooru.bicobico.data.timeLabel
import ink.tooru.bicobico.player.Playback
import ink.tooru.bicobico.player.PlayerSize
import kotlin.math.roundToInt

internal class PlayerNavigation(val previous: (() -> Unit)?, val next: (() -> Unit)?)

/** Only a tap on the picture reveals the bar. Hover from eye tracking never renews the timer. */
internal class FocusControls {
    var visible by mutableStateOf(false)
        private set
    var interaction by mutableIntStateOf(0)
        private set
    var pressed by mutableStateOf(false)

    fun reveal() {
        visible = true
        interaction++
    }

    fun hideIfIdle(since: Int) {
        if (!pressed && interaction == since) visible = false
    }
}

// Observe the initial pass without consuming the actual slider, button or video gesture.
internal fun Modifier.trackActivity(controls: FocusControls?): Modifier {
    if (controls == null) return this
    return pointerInput(controls) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            controls.pressed = true
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                } while (event.changes.any { it.pressed })
            } finally {
                controls.pressed = false
                if (controls.visible) controls.reveal()
            }
        }
    }
}

internal val LocalPlayerBar = staticCompositionLocalOf { false }
internal class PlayerPopupAnchor(val content: State<@Composable () -> Unit>) {
    var center by mutableStateOf<Dp?>(null)
    var width by mutableStateOf(0.dp)
    var top by mutableStateOf(0.dp)
    var height by mutableStateOf(0.dp)
}

internal val LocalPlayerPopups = staticCompositionLocalOf<MutableList<PlayerPopupAnchor>?> { null }

// A popup inherits the spatial orientation of its anchor. Only measure the
// trigger in the tilted window. Render the popup in a sibling with its own depth.
@Composable
internal fun PlayerPopup(content: @Composable () -> Unit) {
    val popups = LocalPlayerPopups.current
    if (popups == null) {
        content()
        return
    }
    val latest = rememberUpdatedState(content)
    val popup = remember { PlayerPopupAnchor(latest) }
    val density = LocalDensity.current
    Spacer(Modifier.size(1.dp).onGloballyPositioned { marker ->
        val button = marker.parentLayoutCoordinates ?: return@onGloballyPositioned
        val rootWidth = button.findRootCoordinates().size.width
        with(density) {
            popup.width = button.size.width.toDp()
            popup.top = button.positionInRoot().y.toDp()
            popup.height = button.size.height.toDp()
            popup.center = (button.positionInRoot().x + (button.size.width - rootWidth) / 2f).toDp()
        }
    })
    DisposableEffect(popups,popup) {
        popups.add(popup)
        onDispose { popups.remove(popup) }
    }
}

internal val LocalToolTipDirection = staticCompositionLocalOf { TooltipDirection.Bottom }

@Composable
internal fun Tool(icon: Int, label: String, enabled: Boolean = true, selected: Boolean = false,
                  description: String = "", click: () -> Unit) {
    ToolButton(label,enabled,selected,click,description) {
        Icon(painterResource(icon), null, Modifier.size(if (LocalPlayerBar.current) 23.dp else 20.dp))
    }
}

@Composable
private fun ToolButton(label: String, enabled: Boolean, selected: Boolean, click: () -> Unit,
                       description: String = "", content: @Composable () -> Unit) {
    IconButton(onClick = click, shape = CircleShape, enabled = enabled,
        modifier = Modifier.clip(CircleShape)
            .semantics { contentDescription = if (description.isEmpty()) label else "$label，$description" }
            .tooltip(text = label,description = description,direction = LocalToolTipDirection.current),
        size = IconButtonDefaults.iconButtonSize(if (LocalPlayerBar.current) 48.dp else 38.dp),
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = Color.Transparent, contentColor = when {
                selected -> pink
                enabled && LocalPlayerBar.current && primary.red < .5f -> primary.copy(alpha = primary.alpha * .80f)
                else -> primary
            })) {
        content()
    }
}

@Composable
internal fun PlayPauseTool(player: Playback?, active: Boolean, loading: Boolean) {
    val playing = player?.playing == true
    val label = when {
        loading -> "正在加载视频"
        playing -> "暂停"
        player?.ended == true -> "重播"
        else -> "播放"
    }
    // Keep the same transparent PICO button and gaze target across decoder state changes.
    ToolButton(label, enabled = active && !loading, selected = false, click = { player?.toggle() }) {
        val size = Modifier.size(if (LocalPlayerBar.current) 23.dp else 20.dp)
        if (loading) {
            val transition = rememberInfiniteTransition(label = "播放加载旋转")
            val angle by transition.animateFloat(0f, 360f,
                infiniteRepeatable(tween(760, easing = LinearEasing)), label = "播放加载旋转")
            Icon(painterResource(R.drawable.ic_refresh), null, size.graphicsLayer { rotationZ = angle })
        } else {
            Icon(painterResource(if (playing) R.drawable.ic_player_pause else R.drawable.ic_player_play), null, size)
        }
    }
}

@Composable
internal fun PlayerTools(p: Playback?, active: Boolean, live: Boolean, layout: PlayerSize,
                         stacked: Boolean, focusControls: FocusControls?, keepOpen: Boolean, onBarSize: (IntSize) -> Unit,
                         bottomTiltDegrees: Int,
                         settings: Boolean, focused: Boolean, locked: Boolean, unlock: () -> Unit, toggleFocus: () -> Unit,
                         reconnect: () -> Unit, toggleSettings: () -> Unit, settingsContent: @Composable () -> Unit,
                         subtitles: SubtitleState, navigation: PlayerNavigation?, quality: @Composable () -> Unit, stereoTool: @Composable () -> Unit, formatTool: @Composable () -> Unit, danTool: @Composable () -> Unit, speedTool: @Composable () -> Unit,
                         loading: Boolean = false) {
    PlayerBarWindow(layout, bottomTiltDegrees, focusControls, keepOpen || settings) {
        CompositionLocalProvider(LocalPlayerBar provides true) {
            val surface = Modifier.trackActivity(focusControls).onSizeChanged(onBarSize)
                .glassWindow(RoundedCornerShape(24.dp),Material.Thin).padding(4.dp)
            val showSkips = stacked || layout.showSkips
            val transport: @Composable () -> Unit = {
                if (live) RefreshButton("重新连接直播", onClick = reconnect)
                else if (navigation != null) Tool(R.drawable.ic_player_previous,"上一个",navigation.previous != null) { navigation.previous?.invoke() }
                if (!live && showSkips) Tool(R.drawable.ic_skip_back_10, "后退 10 秒", active) { p?.seek(p.position - 10000) }
                PlayPauseTool(p, active, loading)
                if (!live && showSkips) Tool(R.drawable.ic_skip_forward_10, "前进 10 秒", active) { p?.seek(p.position + 10000) }
                if (navigation != null) Tool(R.drawable.ic_player_next,"下一个",navigation.next != null) { navigation.next?.invoke() }
            }
            val settingsTool: @Composable () -> Unit = {
                Box {
                    Tool(R.drawable.ic_player_gear,"播放与弹幕设置",selected = settings,click = toggleSettings)
                    if (focused && settings) PlayerPopup {
                        SpatialPopup(
                            popupPositionProvider = LocalPlayerMenuPosition.current ?: rememberSpatialPopupPositionProvider(
                                horizontalPlacement = HorizontalPlacement.alignEnd(),
                                verticalPlacement = VerticalPlacement.above(offset = (-12).dp)),
                            onDismissRequest = toggleSettings) {
                            Box(Modifier.size(356.dp,446.dp)) {
                                CompositionLocalProvider(LocalPlayerBar provides false) { settingsContent() }
                            }
                        }
                    }
                }
            }
            val focusTool: @Composable () -> Unit = {
                Tool(if (focused) R.drawable.ic_player_focus_exit else R.drawable.ic_player_focus_enter,
                    if (focused) "退出聚焦模式" else "聚焦模式",selected = focused,click = toggleFocus)
            }
            if (stacked) {
                // Match both side groups to the three actions on the right.
                val minimum = when {
                    live -> 432
                    else -> 500
                }
                val width = (layout.windowWidth * .8f).roundToInt().coerceIn(minimum,800)
                Column(surface.width(width.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                    // Keep hints outside the two rows so they never cover the timeline controls.
                    val direction = if (live) TooltipDirection.Bottom else TooltipDirection.Top
                    CompositionLocalProvider(LocalToolTipDirection provides direction) {
                        Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f),verticalAlignment = Alignment.CenterVertically) {
                                formatTool()
                                stereoTool()
                                quality()
                            }
                            transport()
                            Row(Modifier.weight(1f),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically) {
                                if (live) {
                                    VolumeTool(p,active)
                                    danTool()
                                    settingsTool()
                                    focusTool()
                                } else {
                                    speedTool()
                                    SubtitleTool(subtitles)
                                    danTool()
                                }
                            }
                        }
                    }
                    if (!live) {
                        val gap = 8
                        val timelineWidth = (width - 3 * 48 - 3 * gap).coerceAtLeast(120)
                        Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                            VolumeTool(p,active)
                            Spacer(Modifier.width(gap.dp))
                            Timeline(p,timelineWidth)
                            Spacer(Modifier.width((2 * gap).dp))
                            focusTool()
                            settingsTool()
                        }
                    }
                }
            } else {
                Row(surface,verticalAlignment = Alignment.CenterVertically) {
                    if (locked) {
                        Tool(R.drawable.ic_lock,"解锁播放控制",selected = true,click = unlock)
                        return@Row
                    }
                    transport()
                    if (!live) {
                        if (layout.showTimeline) Timeline(p, layout.timelineWidth)
                        else Text(timeLabel((p?.position ?: 0L)/1000),fontSize = 14.sp,color = secondary,maxLines = 1,
                            modifier = Modifier.padding(horizontal = 7.dp))
                    }
                    quality()
                    if (layout.showExtras) {
                        stereoTool()
                        formatTool()
                        VolumeTool(p,active)
                        danTool()
                    }
                    if (!live) SubtitleTool(subtitles)
                    Spacer(Modifier.width(1.dp).height(19.dp).background(primary.copy(.18f)))
                    settingsTool()
                    focusTool()
                }
            }
        }
    }
}

@Composable
private fun PlayerBarWindow(layout: PlayerSize, bottomTiltDegrees: Int, controls: FocusControls?, keepOpen: Boolean,
                            content: @Composable () -> Unit) {
    val popups = remember { mutableStateListOf<PlayerPopupAnchor>() }
    val opacity = remember(controls) { Animatable(if (controls == null) 1f else 0f) }
    if (controls != null) {
        val since = controls.interaction
        val busy = keepOpen || controls.pressed || popups.isNotEmpty()
        LaunchedEffect(controls,since,busy) {
            opacity.animateTo(1f,tween(120))
            if (!busy) {
                delay(3000)
                opacity.animateTo(0f,tween(140))
                controls.hideIfIdle(since)
            }
        }
    }
    Augment(anchor = NormalizedPoint3D.BottomFront, alignment = AugmentContentAlignment.TopCenter,
        // Keep the bar in front of the video window where the tilted top
        // row overlaps its lower edge. +Z points toward the viewer.
        offset = DpOffset3D(0.dp,layout.barOffset.dp,24.dp),
        // Keep the upper control row anchored beside the picture, then tilt
        // the rest of the bar upward around that edge.
        rotation3D = Rotation3D(bottomTiltDegrees.toFloat(),RotationAxis3D.X,NormalizedPoint3D.TopFront),
        cornerRadius = 24.dp,
        enableMaterialBackground = false) {
        val fade = if (controls == null) Modifier else Modifier.graphicsLayer { alpha = opacity.value }
        Box(fade) {
            CompositionLocalProvider(LocalPlayerPopups provides popups) { content() }
        }
    }
    // Move the anchor and its material together. Offsetting just the popup
    // content in Z separates its corners from the system's rounded surface.
    val parallax = (layout.height * .033f).dp
    val tilt = Math.toRadians(bottomTiltDegrees.toDouble())
    popups.forEach { popup ->
        val x = popup.center ?: return@forEach
        key(popup) {
            // Project the trigger's top edge onto the flat popup plane.
            // Controls in row two have their own anchor below row one.
            val buttonTop = popup.top * kotlin.math.cos(tilt).toFloat()
            Augment(anchor = NormalizedPoint3D.BottomFront, alignment = AugmentContentAlignment.BottomCenter,
                offset = DpOffset3D(x,layout.barOffset.dp + buttonTop - parallax,48.dp),
                enableMaterialBackground = false) {
                Box(Modifier.width(popup.width).height(1.dp)) {
                    val position = barPopupPosition(x, layout.windowWidth)
                    CompositionLocalProvider(LocalPlayerBar provides true,
                        LocalPlayerMenuPosition provides position) { popup.content.value() }
                }
            }
        }
    }
}

// Center each popup on its button. The forward plane projects a little
// wider than the picture, so keep its edges inside the projected video.
@Composable
private fun barPopupPosition(buttonX: Dp, pictureWidth: Int): PopupPositionProvider {
    val density = LocalDensity.current
    return remember(buttonX,pictureWidth,density) {
        val x = with(density) { buttonX.roundToPx() }
        val limit = with(density) { (pictureWidth * .46f).dp.roundToPx() }
        val gap = with(density) { 5.dp.roundToPx() }
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val half = popupContentSize.width / 2
                val room = (limit - half).coerceAtLeast(0)
                val center = (x * .93f).roundToInt().coerceIn(-room,room)
                return IntOffset(anchorBounds.center.x - x + center - half,
                    anchorBounds.top - gap - popupContentSize.height)
            }
        }
    }
}

@Composable
internal fun DanmakuTool(opts: PlaybackOptions) {
    var expanded by remember(opts) { mutableStateOf(false) }
    Box(contentAlignment = Alignment.Center) {
        QuickToggleTool(R.drawable.ic_danmaku, "弹幕", opts.dan.value,
            owner = opts, open = { expanded = !expanded }) {
            expanded = false
            opts.dan.value = it
        }
        if (expanded) PlayerSettingsPopup(312.dp, { expanded = false },offsetX = (-30).dp) {
            DanmakuSettings(opts,popup = true)
        }
    }
}

@Composable
internal fun PlaybackSpeedTool(p: Playback?, opts: PlaybackOptions, active: Boolean) {
    var expanded by remember(p) { mutableStateOf(false) }
    val speeds = listOf(.5f,.75f,1f,1.25f,1.5f,1.75f,2f,3f)
    val current = p?.speed ?: opts.normalSpeed
    val label = current.toString().removeSuffix(".0") + "×"
    Box(contentAlignment = Alignment.Center) {
        ToolButton("播放倍速 $label",active,expanded,{ expanded = !expanded }) {
            Text(label,fontSize = if (label.length > 4) 13.sp else 15.sp,fontWeight = FontWeight.Bold,maxLines = 1,
                modifier = Modifier.clearAndSetSemantics { })
        }
        if (expanded && active) PlayerSettingsPopup(312.dp, { expanded = false }) {
            Text("播放倍速",color = secondary,fontSize = 15.sp)
            OptionGrid(speeds.map { it.toString().removeSuffix(".0") + "×" },
                speeds.indexOfFirst { it == current }.coerceAtLeast(0),4) { index ->
                val speed = speeds[index]
                expanded = false
                opts.normalSpeed = speed
                p?.changeSpeed(speed)
            }
        }
    }
}

@Composable
private fun SubtitleTool(state: SubtitleState) {
    DisposableEffect(state) { onDispose { state.expanded = false } }
    Box(contentAlignment = Alignment.Center) {
        QuickToggleTool(R.drawable.ic_player_subtitles, "字幕", state.enabled, state.expanded,
            owner = state, open = { state.expanded = !state.expanded }) {
            state.expanded = false
            state.toggle(it)
        }
        if (state.expanded) PlayerSettingsPopup(264.dp, { state.expanded = false }) {
            SubtitleSettings(state)
        }
    }
}

@Composable
private fun PlayerSettingsPopup(width: Dp, dismiss: () -> Unit, offsetX: Dp = (-6).dp,
                                content: @Composable () -> Unit) {
    PlayerPopup {
        SpatialPopup(
            popupPositionProvider = LocalPlayerMenuPosition.current ?: rememberSpatialPopupPositionProvider(
                horizontalPlacement = HorizontalPlacement.center(offset = offsetX),
                verticalPlacement = VerticalPlacement.above(offset = (-18).dp)),
            defaultMinHeight = Dp.Unspecified,defaultMinWidth = Dp.Unspecified,
            onDismissRequest = dismiss) {
            Column(Modifier.width(width).heightIn(max = 352.dp)
                .verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CompositionLocalProvider(LocalPlayerBar provides true) { content() }
            }
        }
    }
}

@Composable
internal fun VolumeTool(p: Playback?, active: Boolean) {
    var expanded by remember(p) { mutableStateOf(false) }
    val muted = p?.muted == true
    val toolbar = LocalPlayerBar.current
    Box(contentAlignment = Alignment.Center) {
        Tool(if (muted) R.drawable.ic_volume_slash else R.drawable.ic_volume_loud,
            "音量",active,expanded) { expanded = !expanded }
        if (expanded && p != null) PlayerPopup {
            SpatialPopup(
                popupPositionProvider = LocalPlayerMenuPosition.current ?: rememberSpatialPopupPositionProvider(
                    // The raised popup projects slightly outward from the toolbar's right side.
                    horizontalPlacement = HorizontalPlacement.center(offset = if (toolbar) (-6).dp else 0.dp),
                    verticalPlacement = VerticalPlacement.above(offset = (-18).dp)),
                defaultMinHeight = Dp.Unspecified,defaultMinWidth = Dp.Unspecified,
                disableMaterialBackground = true,onDismissRequest = { expanded = false }) {
                val level = if (muted) 0f else p.volume
                VerticalControl(level,"音量控制",174.dp) { p.adjustVolume(it) }
            }
        }
    }
}

@Composable
internal fun VerticalControl(level: Float,label: String,height: androidx.compose.ui.unit.Dp,width: androidx.compose.ui.unit.Dp=52.dp,change: (Float)->Unit) {
    val track = if (primary.red > .5f) Color.DarkGray else Color(0xFFC1BFBF) // design-style: fixed-figma-color PICO system player reference 4, volume track
    // Give the native slider horizontal constraints. Its outer slot and pointer transform are vertical.
    Slider(value = level,onValueChange = change,
        modifier = Modifier.size(width,height).clip(CircleShape)
            .semantics { contentDescription = label }
            .layout { measurable, bounds ->
                val child = measurable.measure(Constraints.fixed(bounds.maxHeight,bounds.maxWidth))
                layout(bounds.maxWidth,bounds.maxHeight) {
                    child.place((bounds.maxWidth-child.width)/2,(bounds.maxHeight-child.height)/2)
                }
            }.graphicsLayer { rotationZ = -90f },
        sliderSpec = SliderDefaults.sliderSpec(thumbAreaSize = width,thumbSize = width - 15.dp,
            thumbHoverSize = width - 13.dp,thumbPressedSize = width - 13.dp,trackHeight = width),
        colors = SliderDefaults.sliderColors(trackColor = track,progressColor = track,
            progressHighColor = track,thumbColor = Color.White,thumbHighColor = Color.White))
}

// Consume a physical drag once, on release. Slider's setProgress action
// stays available for accessibility and uses the same playback seek path.
internal fun Modifier.timelineInput(player: Playback?, enabled: Boolean, thumbRadius: Dp,
                                    chapters: List<VideoMark> = emptyList()) =
    pointerInput(player,enabled,thumbRadius,chapters) {
        if (!enabled || player == null) return@pointerInput
        val radius = thumbRadius.toPx().coerceAtMost(size.width/4f)
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true,pass = PointerEventPass.Initial)
            val duration = player.duration
            if (duration <= 0 || player.locked || player.previewMs != null) return@awaitEachGesture
            val origin = player.position
            val base = (origin.toFloat()/duration).coerceIn(0f,1f)
            val widthPx = size.width.toFloat()
            down.consume()
            player.previewMs = origin
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val step = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (event.changes.any { it.id != down.id && it.pressed } || player.locked) break
                    if (step.isConsumed) {
                        if (!step.pressed) break
                        continue
                    }
                    val value = timelineRatio(step.position.x,down.position.x,base,widthPx,radius)
                    val target = (duration * value.toDouble()).toLong()
                    step.consume()
                    if (!step.pressed) {
                        player.seek(chapters.chapterAt(target)?.start ?: target,origin = origin,
                            gestureMs = step.uptimeMillis - down.uptimeMillis)
                        android.util.Log.i("CinePerch","Timeline seek committed")
                        break
                    }
                    player.previewMs = target
                }
            } finally { player.previewMs = null }
        }
    }

@Composable
internal fun Timeline(p: Playback?, width: Int = 322) {
    val duration = p?.duration ?: 0L
    val displayed = if (p == null) 0L else p.seekFeedback.displayedMs(p.position)
    val ratio = (displayed.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f)
    val elapsed = timeLabel(displayed/1000)
    val total = timeLabel(duration/1000)
    val enabled = p != null && duration > 0 && !p.locked
    Row(Modifier.width(width.dp).height(48.dp),verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        val timeWidth = if (duration >= 3600000L) 55.dp else 39.dp
        Text(elapsed,Modifier.width(timeWidth),fontSize = 14.sp,color = if (p?.previewMs != null) pink else primary,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,maxLines = 1)
        // Own the physical gesture at the track boundary. The native slider supplies
        // its PICO visuals and the accessible setProgress action.
        Box(Modifier.weight(1f).height(48.dp)
            .timelineInput(p,enabled,16.dp),contentAlignment = Alignment.Center) {
            Slider(value = ratio,modifier = Modifier.fillMaxWidth().height(38.dp).semantics { contentDescription = "播放进度" },
                sliderSpec = SliderDefaults.sliderSpec(thumbAreaSize = 32.dp,thumbSize = 20.dp,
                    thumbHoverSize = 23.dp,thumbPressedSize = 24.dp,trackHeight = 24.dp),
                enabled = enabled,onValueChange = { value ->
                    if (enabled && p?.previewMs == null) p?.seek((duration*value.toDouble()).toLong())
                })
        }
        if (width >= 190) Text(total,Modifier.width(timeWidth),fontSize = 14.sp,color = secondary,maxLines = 1)
    }
}

@Composable
internal fun Choice(label: String, selected: Boolean, select: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp)
        .choiceTarget(selected,RoundedCornerShape(14.dp),select).padding(14.dp,8.dp),verticalAlignment = Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),fontSize = 17.sp,color = if (selected) pink else primary)
        if (selected) Text("开",color = pink,fontSize = 18.sp)
    }
}

@Composable
internal fun QualityMenu(input: Stream?, active: Boolean, live: Boolean, stackedInset: Dp?, change: (Int) -> Unit) {
    var expanded by remember(input) { mutableStateOf(false) }
    val quality = input?.quality ?: 0
    Box {
        val resolution = when {
            input == null -> "自动"
            live -> input.labels[quality] ?: liveQualityLabel(quality)
            quality == 125 || quality == 126 -> {
                val pixels = maxOf(input.width,input.height)
                (when { pixels >= 3800 -> "4K "; pixels >= 1900 -> "1080P "; else -> "" }) +
                    if (quality == 125) "HDR" else "未知"
            }
            quality == 112 -> "1080P+"
            quality == 116 -> "1080P60"
            quality == 74 -> "720P60"
            else -> qualityLabel(quality)
        }
        Box(Modifier.height(48.dp).widthIn(min = 62.dp).tooltip(text = "画质",direction = LocalToolTipDirection.current)
            .then(if (active) Modifier.target(CircleShape) { expanded = true } else Modifier).padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center) {
            Text(resolution,fontSize = 14.sp,fontWeight = FontWeight.Bold,color = if (expanded) pink else primary,maxLines = 1)
        }
        if (expanded && input != null) PlayerPopup {
            Menu(positionProvider = LocalPlayerMenuPosition.current ?: aboveBar(stackedInset),
                onDismissRequest = { expanded = false }) {
                Column(Modifier.width(212.dp).heightIn(max = 390.dp).verticalScroll(rememberScrollState())) {
                    Text("自动",Modifier.padding(14.dp,8.dp),color = secondary,fontSize = 15.sp)
                    input.options.sortedDescending().forEach { q ->
                        Choice(input.labels[q] ?: if (live) liveQualityLabel(q) else qualityLabel(q),q == quality) {
                            expanded = false
                            if (q != quality) change(q)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun aboveBar(stackedInset: Dp?) = rememberMenuPositionProvider(
    horizontalPlacement = if (stackedInset != null) HorizontalPlacement.alignStart(offset = stackedInset)
        else HorizontalPlacement.alignEnd(),
    verticalPlacement = VerticalPlacement.above(offset = (-12).dp)
)

@Composable
internal fun DepthMode(opts: PlaybackOptions) {
    OptionGrid(listOf("均衡","性能"),if (opts.depthPerformance) 1 else 0,2,"深度模式") {
        opts.depthPerformance = it == 1
    }
}

@Composable
internal fun StereoButton(active: Boolean, stereo: Boolean, opened: Boolean, open: () -> Unit, change: (Boolean) -> Unit) {
    QuickToggleTool(R.drawable.ic_player_cube, "实时转 3D", stereo, opened, active, open = open, change = change)
}

@Composable
private fun QuickToggleTool(icon: Int, label: String, checked: Boolean, highlightOpen: Boolean = false,
                            active: Boolean = true, owner: Any? = null, open: () -> Unit, change: (Boolean) -> Unit) {
    var pending by remember(owner,active,checked) { mutableStateOf(false) }
    val currentOpen by rememberUpdatedState(open)
    val timeout = LocalViewConfiguration.current.doubleTapTimeoutMillis
    // Keep the PICO button's native click handling for both hand and controller input.
    LaunchedEffect(owner,active,checked,pending) {
        if (pending) {
            delay(timeout)
            if (pending) {
                pending = false
                currentOpen()
            }
        }
    }
    Tool(icon,label,active,checked || highlightOpen,description = "双击快速切换") {
        if (pending) {
            pending = false
            change(!checked)
        } else pending = true
    }
}

@Composable
internal fun StereoPopup(active: Boolean, stereo: Boolean, opts: PlaybackOptions, portrait: Boolean,
                         dismiss: () -> Unit, change: (Boolean) -> Unit) {
    val position = LocalPlayerMenuPosition.current ?: rememberMenuPositionProvider(
        horizontalPlacement = HorizontalPlacement.center(offset = if (portrait) 0.dp else 72.dp),
        verticalPlacement = VerticalPlacement.above(offset = (-12).dp)
    )
    Menu(positionProvider = position,onDismissRequest = dismiss) {
        Column(Modifier.width(if (portrait) 272.dp else 312.dp).heightIn(max = 362.dp).padding(8.dp)) {
            Column(Modifier.weight(1f,fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Setting("实时转换",stereo) { if (active) change(it) }
                Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                    Text("深度模式",Modifier.width(72.dp),color = secondary,fontSize = 14.sp)
                    Box(Modifier.weight(1f)) { DepthMode(opts) }
                }
                StereoSliders(opts.tuningState,opts,compact = true)
            }
            val shape = RoundedCornerShape(20.dp)
            Box(Modifier.fillMaxWidth().height(40.dp).background(primary.copy(.09f),shape)
                .target(shape) { opts.resetStereo() },contentAlignment = Alignment.Center) {
                Text("重置为默认值",color = primary,fontSize = 15.sp)
            }
        }
    }
}
