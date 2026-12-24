package ink.tooru.bicobico.content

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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import com.pico.spatial.ui.foundation.layout.zOffset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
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
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.*

import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.SliderDefaults

import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle

private val captionSize = 16.sp
private val timeSize = 13.sp

@Composable
private fun StemBackdrop(placements: List<PlacedCaption>, inset: Dp, rail: Dp, modifier: Modifier) {
    val image = remember(placements,inset,rail) {
        val ridge = stemRidge(placements,inset.value,rail.value.roundToInt())
        val height = ridge.max().roundToInt().coerceAtLeast(1)
        val pixels = IntArray(ridge.size * height)
        ridge.forEachIndexed { x, peak ->
            val edge = (minOf(x,ridge.lastIndex-x) / 36f).coerceAtMost(1f)
            val base = 51f * edge * edge * (3f - 2f * edge)
            for (y in 0 until peak.roundToInt()) {
                val alpha = (base * (1f - y / peak)).roundToInt()
                pixels[(height - 1 - y) * ridge.size + x] = (alpha shl 24) or 0xFFFFFF
            }
        }
        android.graphics.Bitmap.createBitmap(pixels,ridge.size,height,android.graphics.Bitmap.Config.ARGB_8888)
            .asImageBitmap()
    }
    Canvas(modifier.width(rail).height(image.height.dp)) {
        drawImage(image,dstSize = IntSize(size.width.roundToInt(),size.height.roundToInt()))
    }
}

@Composable
internal fun TopTimeline(player: Playback, timeline: VideoTimeline, state: PlayerMarks, width: Dp, locked: Boolean,
                         showLabels: Boolean, geometry: ScreenGeometry) {
    Augment(anchor = NormalizedPoint3D.TopFront,alignment = AugmentContentAlignment.BottomCenter,
        offset = DpOffset3D(0.dp,(-6).dp,geometry.rise.dp),enableMaterialBackground = false) {
        val time = player.previewMs ?: player.position
        val length = player.duration.coerceAtLeast(1L)
        val rail = (width*.89f).coerceAtLeast(292.dp)
        val bar = 6.dp
        val panel=if (showLabels) width+216.dp else rail
        val inset=(panel-rail)/2f
        fun x(t:Long) = inset + 8.dp + (rail - 16.dp) * (t.toFloat()/length).coerceIn(0f,1f)
        val marks = remember(timeline) { timeline.labelMarks.sortedBy { it.jumpTime } }
        val stops = remember(marks,length) {
            marks.flatMap { listOf(it.start,it.end) }.filter { it in 0..length }.distinct()
        }
        val primaryInk = primary
        val light = primaryInk.red < .5f
        val labels = if (showLabels) marks else emptyList()
        val density = LocalDensity.current
        val meter = rememberTextMeasurer()
        val placements = remember(labels,width,length,density,meter) {
            fun measure(s:String,style: TextStyle) = with(density) {
                meter.measure(s,style=style,maxLines=1,softWrap=false).size.width.toDp().value
            }
            val data=labels.map { mark ->
                val target = mark.jumpTime
                val stamp = timeLabel(target/1000)
                val nameWidth=measure(mark.title.trim(),TextStyle(fontSize=captionSize,fontWeight=FontWeight.Medium))
                val numberWidth=measure(stamp,TextStyle(fontSize=timeSize))
                val anchor=x(target).value
                val maxWidth=minOf(290f,panel.value-anchor-9f)
                TimelineCaption(mark,anchor,(nameWidth+numberWidth+15f).coerceIn(76f,maxWidth),stamp)
            }
            arrangeCaptions(data)
        }
        val levels=1+(placements.maxOfOrNull { it.level } ?: -1)
        val links = remember(labels) { labels.associateWith { SpatialHoverEffectGroup.obtain() } }
        var pointed by remember(labels) { mutableStateOf<VideoMark?>(null) }
        val spatial = remember { SpatialBuild.isSpatialPlatform() }
        fun Modifier.respond(mark: VideoMark, active: Boolean): Modifier {
            if (!spatial || pointed != null) return graphicsLayer {
                alpha = if ((pointed == mark) == active) 1f else 0f
            }
            return spatialHoverEffectGroup(links.getValue(mark).behavior(SpatialHoverEffectGroup.Behavior.Responder))
                .spatialHoverEffect { hover -> alpha(if (hover.isActive == active) 1f else 0f) }
        }
        Box(Modifier.width(panel).height((34+levels*35).dp).zOffset { 48.dp.toPx() }
            .focusGroup(),contentAlignment=Alignment.BottomStart) {
            val gap = 15.dp - bar / 2
            val track = if(light) Color(0xFFC0C1BF) else Color(0xFF555659)
            val played = if(light) Color(0xFFE0E1E0) else Color(0xFF9C9DA1)
            if (placements.isNotEmpty()) {
                StemBackdrop(placements,inset,rail,Modifier.offset(x=inset,y= -gap-bar))
            }
            Box(Modifier.offset(x=inset,y= -gap).width(rail).height(bar).clip(CircleShape).background(track)) {
                Spacer(Modifier.width(x(time)-inset).fillMaxHeight().background(played))
            }
            Slider(value = (time.toFloat()/length).coerceIn(0f,1f),
                modifier = Modifier.offset(x=inset,y= -5.5.dp).width(rail).height(19.dp)
                    .semantics { contentDescription = "顶部播放进度" }
                    .timelineInput(player,!locked && player.ready,8.dp,timeline.chapters),
                sliderSpec = SliderDefaults.sliderSpec(thumbAreaSize=16.dp,thumbSize=10.dp,
                    thumbHoverSize=11.5.dp,thumbPressedSize=12.dp,trackHeight=bar),
                colors=SliderDefaults.sliderColors(trackColor=track,progressColor=played,
                    progressHighColor=played,thumbColor=Color.Transparent,thumbHighColor=Color.Transparent),
                enabled=!locked,onValueChange={ ratio ->
                    if (!locked && player.ready && player.previewMs == null) {
                        val position = (length * ratio.toDouble()).toLong()
                        val chapter = timeline.chapters.chapterAt(position)
                        if (chapter != null) state.jump(chapter) else player.seek(position)
                    }
                })
            val accent = Color(0xFFFF398C)
            @Composable
            fun Tick(t: Long, color: Color, modifier: Modifier = Modifier) {
                Spacer(modifier.offset(x=x(t)-.5.dp,y= -gap-1.5.dp)
                    .width(1.dp).height(bar-3.dp)
                    .background(color,CircleShape))
            }
            stops.forEach { t -> Tick(t,primaryInk.copy(.22f)) }
            if (labels.isEmpty()) return@Box
            labels.forEach { m ->
                listOf(m.start,m.end).distinct().filter { it in 0..length }.forEach { t ->
                    Tick(t,accent,Modifier.respond(m,true))
                }
            }
            for (spot in placements) key(spot.item.mark) {
                val mark=spot.item.mark
                val anchor=spot.item.tick.dp
                val bottom=(spot.level*35+4).dp
                val high=spot.stemHeight.dp
                val stamp=spot.item.stamp
                val blocked=remember(spot,placements) {
                    placements.filter { it.level<spot.level && it.crosses(spot.item.tick) }
                        .map { it.level }.distinct().sorted()
                }
                val label=Modifier.offset(x=spot.left.dp,y= -gap-bar-bottom)
                for(active in listOf(false,true)) {
                    val dim = timeline.dim(mark)
                    val ink = if(active) accent else primaryInk.copy(if(dim) .25f else .45f)
                    Canvas(Modifier.offset(x=anchor-1.5.dp,y= -gap-bar).width(3.dp).height(high)
                        .respond(mark,active)) {
                        fun stem(a:Float,b:Float) {
                            if(b>a) drawLine(ink,Offset(size.width/2,size.height-a),Offset(size.width/2,size.height-b),
                                strokeWidth=1.45.dp.toPx(),cap=androidx.compose.ui.graphics.StrokeCap.Round)
                        }
                        var from=0f
                        blocked.forEach { level ->
                            stem(from,(level*35+7).dp.toPx())
                            from=(level*35+34).dp.toPx()
                        }
                        stem(from,size.height)
                    }
                    Row(label.width(spot.item.width.dp).height(34.dp)
                        .respond(mark,active).clearAndSetSemantics {},
                        verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.Start) {
                        Text(mark.title.trim(),modifier=Modifier.weight(1f,fill=false),
                            color=if(active) accent else primaryInk.copy(if(dim) .56f else 1f),fontSize=captionSize,
                            fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Spacer(Modifier.width(6.dp))
                        Text(stamp,color=if(active) accent else primaryInk.copy(if(dim) .42f else .67f),fontSize=timeSize,maxLines=1)
                    }
                }
                Box(label
                    .semantics { contentDescription=mark.description(timeline.dim(mark)) }
                    .width(spot.item.width.dp).height(34.dp)
                    .spatialHoverEffectGroup(links.getValue(mark).behavior(SpatialHoverEffectGroup.Behavior.Trigger))
                    .spatialHoverEffect { _ -> alpha(1f) }
                    .pointerInput(mark) {
                        awaitPointerEventScope {
                            while(true) {
                                when(awaitPointerEvent().type) {
                                    PointerEventType.Enter,PointerEventType.Move -> { pointed=mark }
                                    PointerEventType.Exit -> if(pointed==mark) pointed=null
                                }
                            }
                        }
                    }
                    .onFocusChanged { if(it.isFocused) pointed=mark else if(pointed==mark) pointed=null }
                    .clickable(enabled=!locked) { state.jump(mark) })
            }
        }
    }
}
