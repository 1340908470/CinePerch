package ink.tooru.bicobico.content

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.layout.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import com.pico.spatial.ui.design.menu.rememberMenuPositionProvider
import com.pico.spatial.ui.design.windows.popup.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.*
import ink.tooru.bicobico.player.Playback
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import ink.tooru.bicobico.player.Packing
import ink.tooru.bicobico.player.Projection
import ink.tooru.bicobico.player.VideoFormat
import ink.tooru.bicobico.player.ViewAngle
import ink.tooru.bicobico.player.ViewingPosture
import kotlin.math.roundToInt

@Composable
internal fun FormatPopup(format: VideoFormat, player: Playback?, portrait: Boolean,
                        dismiss: () -> Unit, toggleStage: () -> Unit, select: (VideoFormat?) -> Unit) {
    val position = LocalPlayerMenuPosition.current ?: rememberMenuPositionProvider(
        horizontalPlacement = HorizontalPlacement.center(),
        verticalPlacement = VerticalPlacement.above(offset = (-12).dp))
    PlayerMenu(positionProvider = position,onDismissRequest = dismiss) {
        val immersive = player?.immersive == true
        val shape = RoundedCornerShape(15.dp)
        Column(Modifier.width(if (portrait) 288.dp else 352.dp).heightIn(max = if (portrait) 336.dp else 448.dp)
            .verticalScroll(rememberScrollState()).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FormatRow("视频类型",if (immersive) Projection.entries.filter { it != Projection.FLAT } else Projection.entries,format.projection,{ it.label }) {
                select(format.project(it))
            }
            if (format.vr && !immersive) {
                val ready = player?.ready == true && player.format == format
                Box(Modifier.fillMaxWidth().height(42.dp).background(pink.copy(.12f),shape)
                    .then(if (ready) Modifier.target(shape) { dismiss(); toggleStage() } else Modifier),
                    contentAlignment = Alignment.Center) {
                    Text("进入全景",color = if (ready) pink else secondary,fontSize = 15.sp)
                }
            }
            FormatRow("3D 类型",format.layouts,format.packing,{ it.label }) {
                select(format.copy(packing = it))
            }
            val view = player?.angle ?: ViewAngle()
            if (format.split) {
                Setting("3D 效果",view.effect) { player?.look(view.copy(effect = it)) }
                if (view.effect) {
                    FormatSlider("眼距调节",view.separation,-.04f.. .04f) {
                        player?.look(view.copy(separation = it))
                    }
                }
            }
            if (format.vr) {
                FormatSlider("画面远近",view.zoom,.6f..2f) { player?.look(view.copy(zoom = it)) }
                val horizontal = if (immersive) view.heading else (view.yaw + 540f) % 360f - 180f
                val vertical = if (immersive) view.elevation else view.pitch
                if (immersive) {
                    FormatRow("观影姿势",ViewingPosture.entries,
                        ViewingPosture.entries.find { it.elevation == vertical },{ it.label }) {
                        player?.look(view.orient(it))
                    }
                }
                val limit = if (immersive || format.projection == Projection.FULL) 180f else 90f
                FormatSlider("横向视角调整",horizontal.coerceIn(-limit,limit),-limit..limit) {
                    player?.look(if (immersive) view.copy(heading = it) else view.copy(yaw = it))
                }
                FormatSlider("纵向视角调整",vertical,-90f..90f) {
                    player?.look(if (immersive) view.copy(elevation = it) else view.copy(pitch = it))
                }
            }
            Box(Modifier.fillMaxWidth().height(44.dp).background(primary.copy(.08f),shape)
                .target(shape) { select(null) },contentAlignment = Alignment.Center) {
                Text("重置",color = pink,fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun FormatSlider(label: String,value: Float,range: ClosedFloatingPointRange<Float>,change: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
        Text(label,color = secondary,fontSize = 14.sp,modifier = Modifier.width(92.dp))
        Slider(value = value,valueRange = range,onValueChange = change,
            modifier = Modifier.weight(1f).height(40.dp).semantics { contentDescription = label })
        val reading = when {
            range.start >= 0f -> "${(value*100).roundToInt()}%"
            range.endInclusive < 1f -> "${(value*1000).roundToInt()}‰"
            else -> "${value.roundToInt()}°"
        }
        Text(reading,Modifier.width(48.dp),color = primary,fontSize = 13.sp,textAlign = TextAlign.End)
    }
}

@Composable
private fun <T> FormatRow(title: String,items: List<T>,current: T?,label: (T) -> String,select: (T) -> Unit) {
    Text(title,color = secondary,fontSize = 14.sp)
    val shape = RoundedCornerShape(12.dp)
    // Keep every tile in a row aligned when longer packing labels wrap.
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(primary.copy(.06f),shape).padding(3.dp)) {
        items.forEach { item ->
            val on = current == item
            val tint = if (on) primary else secondary
            val contrast = if (primary.red > .5f) Color.Black else Color.White
            val highlight = if (primary.red > .5f) Color.White.copy(.18f) else Color.White.copy(.72f)
            val name = label(item)
            Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = if (item is ViewingPosture) 40.dp else 52.dp)
                .background(if (on) highlight else Color.Transparent,shape)
                .semantics(mergeDescendants = true) { selected = on }
                .target(shape) { if (!on) select(item) },
                horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.Center) {
                if (item is ViewingPosture) {
                    Text(name,color = tint,fontSize = 14.sp)
                    return@Column
                }
                if (item == Projection.HALF || item == Projection.FULL) {
                    Box(Modifier.height(22.dp),contentAlignment = Alignment.Center) {
                        Text(name.removePrefix("VR "),Modifier.clearAndSetSemantics { },fontSize = 12.sp,color = tint,fontWeight = FontWeight.Bold)
                        Canvas(Modifier.size(28.dp,22.dp)) {
                            drawArc(tint,10f,160f,false,Offset(0f,size.height*.55f),
                                Size(size.width,size.height*.45f),style = Stroke(1.5.dp.toPx()))
                        }
                    }
                } else Canvas(Modifier.size(22.dp)) {
                    val w = size.width
                    val halves = item == Packing.LR || item == Packing.HALF_LR || item == Packing.YOUTUBE_LR
                    val stacked = item == Packing.TB || item == Packing.HALF_TB
                    val r = CornerRadius(w*.07f)
                    val tile = Size(w*(if (halves) .45f else 1f),w*(if (stacked) .31f else if (item == Packing.LR) .55f else .7f))
                    drawRoundRect(tint,Offset(0f,w*.15f),tile,r)
                    if (halves) drawRoundRect(tint,Offset(w*.55f,w*.15f),tile,r)
                    if (stacked) drawRoundRect(tint,Offset(0f,w*.54f),tile,r)
                    if (item == Projection.FLAT || item == Packing.YOUTUBE || item == Packing.YOUTUBE_LR) {
                        val play = Path().apply {
                            moveTo(w*.4f,w*.31f)
                            lineTo(w*.68f,w*.5f)
                            lineTo(w*.4f,w*.69f)
                            close()
                        }
                        drawPath(play,contrast)
                    }
                    if (item == Packing.LR) {
                        drawArc(tint,12f,156f,false,Offset(0f,w*.64f),
                            Size(w,w*.34f),style = Stroke(1.5.dp.toPx()))
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(name,color = tint,fontSize = 13.sp,lineHeight = 16.sp,maxLines = 2,textAlign = TextAlign.Center)
            }
        }
    }
}
