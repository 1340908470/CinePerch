package ink.tooru.bicobico.content

import android.os.Bundle
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.foundation.tooltip
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.gesture.detectSpatialScaleGesture
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material
import com.pico.spatial.ui.platform.containers.*
import ink.tooru.bicobico.R
import ink.tooru.bicobico.data.Picture
import kotlin.math.*

internal fun SpatialNavigator.openGallery(images: List<Picture>, index: Int) {
    openWindowContainer("Gallery",tag = java.util.UUID.randomUUID().toString(),bundle = Bundle().apply {
        putStringArrayList("urls",ArrayList(images.map { it.url }))
        putInt("index",index)
    })
}

@Composable
internal fun GalleryWindow(args: Bundle?) {
    val navigator = LocalSpatialNavigator.current
    val urls = args?.getStringArrayList("urls").orEmpty()
    if (urls.isEmpty()) {
        LaunchedEffect(Unit) { navigator.closeWindowContainer() }
        return
    }
    PicoTheme {
        WindowName("图片查看器")
        var index by remember { mutableIntStateOf(args!!.getInt("index").coerceIn(urls.indices)) }
        val strip = rememberLazyListState()
        LaunchedEffect(index) { strip.animateScrollToItem(max(0,index-4)) }
        val scope = rememberCoroutineScope()
        val export = remember { PhotoExport(scope) }
        Row(Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            key(index) {
                val view = remember { PhotoView() }
                val source = rememberPhotoSource(urls[index],view)
                // Reserve the side slot so zooming never shifts the canvas.
                Box(Modifier.width(108.dp),contentAlignment=Alignment.TopEnd) {
                    if (view.zoom>1.001f) MiniMap(urls[index],view)
                }
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(10.dp),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    val controlsWidth = 40.dp
                    val gap = 12.dp
                    Row(Modifier.weight(1f).fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(gap)) {
                        PhotoCanvas(urls[index],view,Modifier.weight(1f).fillMaxHeight()) {
                            index = (index + it).coerceIn(urls.indices)
                        }
                        Column(Modifier.width(controlsWidth).fillMaxHeight(),horizontalAlignment=Alignment.CenterHorizontally,
                            verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            FloatingTool(R.drawable.ic_cross,"关闭图片") { navigator.closeWindowContainer() }
                            Spacer(Modifier.weight(1f))
                            FloatingTool(R.drawable.ic_gallery_rotate,"顺时针旋转 90°") { view.rotate() }
                            FloatingTool(R.drawable.ic_gallery_plus,"放大",view.zoom<view.limit) { view.change(1.5f) }
                            VerticalControl(view.level,"图片缩放",132.dp,controlsWidth) { view.slide(it) }
                            FloatingTool(R.drawable.ic_gallery_minus,"缩小",view.zoom>view.minimum) { view.change(1/1.5f) }
                            FloatingTool(R.drawable.ic_gallery_pixel,"原始尺寸") { source.load(pixel=true) }
                            FloatingTool(R.drawable.ic_gallery_fit,"自适应") { view.fit() }
                        }
                    }
                    Column(Modifier.fillMaxWidth().padding(end=controlsWidth+gap),
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        if (urls.size > 1) LazyRow(Modifier.widthIn(max=780.dp).glass().padding(6.dp),
                            state=strip,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            items(urls.size) { i ->
                                val shape = RoundedCornerShape(14.dp)
                                ListImage(urls[i],Modifier.size(52.dp).clip(shape)
                                    .then(if (i==index) Modifier.border(3.dp,pink,shape) else Modifier.alpha(.72f))
                                    .target { index=i },160,"第 ${i+1} 张")
                            }
                        }
                        Row(Modifier.align(Alignment.CenterHorizontally).glass().padding(8.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            Tool(R.drawable.ic_player_previous,"上一张",index>0) { index-- }
                            Text("${index+1} / ${urls.size}",color=primary,fontSize=16.sp)
                            Tool(R.drawable.ic_player_next,"下一张",index<urls.lastIndex) { index++ }
                            Spacer(Modifier.width(1.dp).height(22.dp).background(primary.copy(.2f)))
                            Tool(R.drawable.ic_gallery_read,"长图阅读",view.tall,view.reading) {
                                if (view.reading) view.fit() else { view.read(); source.load() }
                            }
                            Tool(R.drawable.ic_gallery_original,"查看原图",selected=view.detail) {
                                if (view.detail) view.detail=false else source.load()
                            }
                            QrTool(urls[index])
                            PhotoActions(export,urls[index],index+1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingTool(icon: Int,label: String,enabled: Boolean=true,click: ()->Unit) {
    Box(Modifier.size(40.dp).clip(androidx.compose.foundation.shape.CircleShape)
        .backgroundMaterial(enable=true,style=Material.Regular),contentAlignment=Alignment.Center) {
        if (enabled) Tool(icon,label,click=click)
        else Icon(painterResource(icon),label,Modifier.size(38.dp).tooltip(text=label)
            .semantics { disabled() }.padding(9.dp),tint=primary.copy(alpha=.48f))
    }
}

@Composable
private fun Modifier.glass() = clip(RoundedCornerShape(24.dp)).backgroundMaterial(enable=true,style=Material.Regular)

internal class PhotoView {
    var zoom by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
    var frame by mutableStateOf(Size.Zero)
    var aspect by mutableFloatStateOf(1f)
    var turns by mutableIntStateOf(0)
    var original by mutableStateOf<java.io.File?>(null)
    var pixels by mutableStateOf(Size.Zero)
    var detail by mutableStateOf(false)
    var notice by mutableStateOf("")
    var reading by mutableStateOf(false)
    val sideways get() = turns%2==1
    val ratio get() = if (sideways) 1f/aspect else aspect
    val base get() = Size(min(frame.width,frame.height*ratio),min(frame.height,frame.width/ratio))
    val scaled get() = base*zoom
    val tall get() = base.width>0 && base.width<frame.width-.5f
    val nativeZoom get() = if (pixels.width>0 && base.width>0)
        (if (sideways) pixels.height else pixels.width)/base.width else 1f
    val minimum get() = min(1f,nativeZoom)
    val limit get() = maxOf(8f,nativeZoom,if (tall) frame.width/base.width else 1f)
    val level get() = (ln(zoom/minimum)/ln(limit/minimum)).coerceIn(0f,1f)
    fun slide(value: Float) = change(minimum*(limit/minimum).pow(value)/zoom)
    fun fit() {
        zoom=1f
        pan=Offset.Zero
        reading=false
    }
    fun rotate() { turns=(turns+1)%4; fit() }
    fun read() {
        if (!tall) return
        zoom=frame.width/base.width
        pan=Offset(0f,max(0f,(scaled.height-frame.height)/2))
        reading=true
    }
    fun actualSize() {
        fit()
        zoom=nativeZoom
    }
    fun change(factor: Float, focus: Offset = Offset.Zero, delta: Offset = Offset.Zero) {
        val old = zoom
        zoom = (old*factor).coerceIn(minimum,limit)
        if (zoom != old) reading=false
        if (zoom <= 1f) {
            pan = Offset.Zero
            return
        }
        val next = focus + (pan-focus)*(zoom/old) + delta
        val x = max(0f,(scaled.width-frame.width)/2)
        val y = max(0f,(scaled.height-frame.height)/2)
        pan = Offset(next.x.coerceIn(-x,x),next.y.coerceIn(-y,y))
    }
}

@Composable
private fun MiniMap(url: String,v: PhotoView) {
    val accent = pink
    Column(Modifier.glass().padding(8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.widthIn(max=92.dp).heightIn(max=180.dp).aspectRatio(v.ratio).clip(RoundedCornerShape(8.dp))) {
            AsyncImage(url,null,Modifier.fillMaxSize().oriented(v),contentScale=ContentScale.Fit)
            Canvas(Modifier.fillMaxSize()) {
                val s = v.scaled
                if (s.width<=0 || s.height<=0) return@Canvas
                val w = size.width*min(1f,v.frame.width/s.width)
                val h = size.height*min(1f,v.frame.height/s.height)
                val top = Offset((size.width-w)/2-v.pan.x*size.width/s.width,
                    (size.height-h)/2-v.pan.y*size.height/s.height)
                drawRect(accent.copy(.22f),top,Size(w,h))
                drawRect(accent,top,Size(w,h),style=Stroke(3.dp.toPx()))
            }
        }
        Text("${(v.zoom*100).roundToInt()}%",Modifier.padding(top=5.dp),color=primary,fontSize=13.sp)
    }
}

@Composable
private fun PhotoCanvas(url: String,v: PhotoView,modifier: Modifier,step: (Int)->Unit) {
    val context = LocalContext.current
    var retry by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("加载中…") }
    var spatial by remember { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(24.dp)).background(Color.Black)
        .onSizeChanged { v.frame=it.toSize(); v.change(1f) }
        .pointerInput(context) {
            var initial = 1f
            detectSpatialScaleGesture(context,
                onScaleStart = { initial=v.zoom; spatial=true },
                onScaleEnd = { spatial=false },
                onScaleCancel = { spatial=false },
                onScale = {
                    if (it.scaleValue.isFinite() && it.scaleValue>0f)
                        v.change(initial*it.scaleValue/v.zoom)
                })
        }
        .pointerInput(Unit) {
            detectTapGestures(onDoubleTap={ if (v.zoom!=1f) v.fit() else v.change(2.5f,it-v.frame.center) })
        }.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed=false)
                var swipe = 0f
                var moved = false
                var multi = false
                do {
                    val e = awaitPointerEvent()
                    val delta = e.calculatePan()
                    multi = multi || spatial || e.changes.count { it.pressed }>=2
                    if (spatial) continue
                    swipe += delta.x
                    if (multi || v.zoom>1f) {
                        val center = e.calculateCentroid(useCurrent=false)
                        if (center.isSpecified) v.change(e.calculateZoom(),center-v.frame.center,delta)
                    }
                    moved = moved || multi || abs(swipe)>viewConfiguration.touchSlop
                    if (moved) e.changes.forEach { it.consume() }
                } while (e.changes.any { it.pressed })
                if (!multi && v.zoom<=1f && abs(swipe)>64.dp.toPx()) step(if (swipe<0) 1 else -1)
            }
        }.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent()
                    if (e.type==PointerEventType.Scroll) e.changes.forEach {
                        if (v.reading) v.change(1f,delta=Offset(0f,-it.scrollDelta.y*64.dp.toPx())) else
                        v.change(1-it.scrollDelta.y.coerceIn(-1f,1f)*.2f,it.position-v.frame.center)
                        it.consume()
                    }
                }
            }
        },contentAlignment=Alignment.Center) {
        key(retry) {
            AsyncImage(remember { ImageRequest.Builder(context).data(url).size(4096,4096)
                .scale(coil.size.Scale.FIT).build() },"图片",Modifier.fillMaxSize().graphicsLayer {
                scaleX=v.zoom; scaleY=v.zoom; translationX=v.pan.x; translationY=v.pan.y
            }.oriented(v),contentScale=ContentScale.Fit,onSuccess={
                val d=it.result.drawable
                if (v.original==null && d.intrinsicWidth>0 && d.intrinsicHeight>0) v.aspect=d.intrinsicWidth.toFloat()/d.intrinsicHeight
                v.change(1f)
                status=""
            },onError={ status="加载失败，点击重试" })
        }
        if (v.detail) OriginalLayer(v)
        if (v.notice.isNotEmpty() || v.detail) Text(v.notice.ifEmpty { "${v.pixels.width.toInt()} × ${v.pixels.height.toInt()} · ${(v.original?.length() ?: 0)/1024} KB" },Modifier.align(Alignment.BottomCenter).padding(10.dp).glass().padding(10.dp),color=primary,fontSize=14.sp)
        if (status.isNotEmpty() && !v.detail) Text(status,Modifier.target { retry++; status="加载中…" }.padding(16.dp),color=Color.White)
    }
}

internal fun Modifier.oriented(v: PhotoView) = layout { measurable,c ->
        val child = measurable.measure(if (v.sideways) Constraints.fixed(c.maxHeight,c.maxWidth) else c)
        layout(c.maxWidth,c.maxHeight) {
            child.placeWithLayer((c.maxWidth-child.width)/2,(c.maxHeight-child.height)/2) { rotationZ=90f*v.turns }
        }
    }