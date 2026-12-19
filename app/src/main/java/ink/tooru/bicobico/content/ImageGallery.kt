package ink.tooru.bicobico.content

import android.os.Bundle
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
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
import com.pico.spatial.ui.graphics.TooltipDirection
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
        val pager = rememberPagerState(initialPage=args!!.getInt("index").coerceIn(urls.indices)) { urls.size }
        val index = pager.settledPage
        val views = remember(urls) { List(urls.size) { PhotoView() } }
        val view = views[index]
        val strip = rememberLazyListState()
        LaunchedEffect(index) { strip.animateScrollToItem(max(0,index-4)) }
        val scope = rememberCoroutineScope()
        val export = remember { PhotoExport(scope) }
        fun goTo(page: Int) {
            if (page in urls.indices) scope.launch { pager.animateScrollToPage(page) }
        }
        val source = key(index) { rememberPhotoSource(urls[index],view) }
        LaunchedEffect(view) {
            snapshotFlow { view.previewReady && !view.frame.isEmpty() }.first { it }
            if (view.longImage && view.original == null) source.load()
        }
        Row(Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Reserve the side slot so zooming never shifts the canvas.
            Box(Modifier.width(108.dp),contentAlignment=Alignment.TopEnd) {
                if (view.zoom>1.001f) MiniMap(urls[index],view)
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(10.dp),
                horizontalAlignment=Alignment.CenterHorizontally) {
                val controlsWidth = 40.dp
                val gap = 12.dp
                Row(Modifier.weight(1f).fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(gap)) {
                    HorizontalPager(state=pager,modifier=Modifier.weight(1f).fillMaxHeight(),
                        pageSpacing=16.dp,beyondViewportPageCount=1,
                        userScrollEnabled=urls.size>1 && view.canPage) { page ->
                        PhotoCanvas(urls[page],views[page],Modifier.fillMaxSize())
                    }
                    Column(Modifier.width(controlsWidth).fillMaxHeight(),horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        FloatingTool(R.drawable.ic_cross,"关闭图片") { navigator.closeWindowContainer() }
                        Spacer(Modifier.weight(1f))
                        FloatingTool(R.drawable.ic_gallery_rotate,"顺时针旋转 90°") { view.rotate() }
                        FloatingTool(R.drawable.ic_gallery_plus,"放大",view.zoom<view.limit) { view.change(1.5f) }
                        ZoomControl(view,controlsWidth)
                        FloatingTool(R.drawable.ic_gallery_minus,"缩小",view.zoom>view.minimum) { view.change(1/1.5f) }
                        FloatingTool(R.drawable.ic_gallery_pixel,"原始尺寸") { source.load(pixel=true) }
                        FloatingTool(R.drawable.ic_gallery_fit,"自适应") { view.fit() }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(end=controlsWidth+gap),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    if (urls.size > 1) LazyRow(Modifier.widthIn(max=780.dp).glass(RoundedCornerShape(20.dp)).padding(6.dp),
                        state=strip,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        items(urls.size) { i ->
                            val shape = RoundedCornerShape(14.dp)
                            ListImage(urls[i],Modifier.size(52.dp).clip(shape)
                                .then(if (i==index) Modifier.border(3.dp,pink,shape) else Modifier.alpha(.72f))
                                .target { goTo(i) },160,"第 ${i+1} 张")
                        }
                    }
                    Row(Modifier.align(Alignment.CenterHorizontally).glass(CircleShape).padding(8.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Tool(R.drawable.ic_player_previous,"上一张",index>0) { goTo(index-1) }
                        Text("${index+1} / ${urls.size}",color=primary,fontSize=16.sp)
                        Tool(R.drawable.ic_player_next,"下一张",index<urls.lastIndex) { goTo(index+1) }
                        Spacer(Modifier.width(1.dp).height(22.dp).background(primary.copy(.2f)))
                        Tool(R.drawable.ic_gallery_original,"查看原图",selected=view.detail) {
                            if (view.detail) view.detail=false else source.load()
                        }
                        PhotoActions(export,urls[index],index+1)
                    }
                }
            }
        }
    }
}

internal fun zoomTrackLevel(y: Float, downY: Float, start: Float, height: Float, width: Float): Float =
    timelineRatio(height-y,height-downY,start,height,width/2f)

@Composable
private fun ZoomControl(view: PhotoView,width: Dp) {
    val height=132.dp
    // Capture in the unrotated slot so the pointer stays attached outside the narrow track.
    Box(Modifier.size(width,height).pointerInput(view) {
        awaitEachGesture {
            val down=awaitFirstDown(pass=PointerEventPass.Initial)
            val start=view.level
            val downY=down.position.y
            fun update(y: Float) {
                val level=zoomTrackLevel(y,downY,start,size.height.toFloat(),size.width.toFloat())
                if (level != view.level) view.slide(level)
            }
            down.consume()
            update(downY)
            while (true) {
                val event=awaitPointerEvent(PointerEventPass.Initial)
                val pointer=event.changes.firstOrNull { it.id==down.id } ?: break
                if (event.changes.any { it.id!=down.id && it.pressed }) break
                pointer.consume()
                update(pointer.position.y)
                if (!pointer.pressed) break
            }
        }
    }) {
        VerticalControl(view.level,"图片缩放",height,width) { view.slide(it) }
    }
}

@Composable
private fun FloatingTool(icon: Int,label: String,enabled: Boolean=true,click: ()->Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape)
        .backgroundMaterial(enable=true,style=Material.Regular),contentAlignment=Alignment.Center) {
        CompositionLocalProvider(LocalToolTipDirection provides TooltipDirection.Right) {
            if (enabled) Tool(icon,label,click=click)
            else Icon(painterResource(icon),label,Modifier.size(38.dp)
                .tooltip(text=label,direction=LocalToolTipDirection.current)
                .semantics { disabled() }.padding(9.dp),tint=primary.copy(alpha=.48f))
        }
    }
}

@Composable
private fun Modifier.glass(shape: RoundedCornerShape = RoundedCornerShape(24.dp)) =
    clip(shape).backgroundMaterial(enable=true,style=Material.Regular)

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
    var previewReady by mutableStateOf(false)
    val longImage get() = tall && ratio <= .5f
    var scaling by mutableStateOf(false)
    val canPage get() = !scaling && (zoom <= 1f || (longImage && scaled.width <= frame.width+.5f))
    fun shouldPan(delta: Offset, slop: Float): Boolean {
        if (zoom <= 1f || max(abs(delta.x),abs(delta.y)) <= slop) return false
        return !canPage || abs(delta.y)>abs(delta.x)
    }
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
    fun slide(value: Float) {
        val target=when {
            value<=0f -> minimum
            value>=1f -> limit
            else -> minimum*(limit/minimum).pow(value)
        }
        change(target/zoom)
    }
    fun previewLoaded(size: Size, sampled: Boolean) {
        if (!size.isEmpty() && pixels.isEmpty()) {
            aspect=size.width/size.height
            // Downsampled previews provide an aspect ratio, not the original pixel dimensions.
            if (!sampled) pixels=size
        }
        if (!previewReady && longImage) fitWidth() else change(1f)
        previewReady=true
    }
    fun fit() {
        zoom=1f
        pan=Offset.Zero
    }
    fun rotate() {
        turns=(turns+1)%4
        if (longImage) fitWidth() else fit()
    }
    fun fitWidth() {
        if (!tall) return
        zoom=frame.width/base.width
        pan=Offset(0f,max(0f,(scaled.height-frame.height)/2))
    }
    fun originalSize(size: Size, pixel: Boolean) {
        val wasFullWidth = longImage && abs(scaled.width-frame.width) < .5f
        val distance = (scaled.height-frame.height)/2-pan.y
        pixels=size
        aspect=size.width/size.height
        when {
            pixel -> actualSize()
            wasFullWidth -> {
                fitWidth()
                change(1f,delta=Offset(0f,-distance))
            }
            else -> change(1f)
        }
    }
    fun viewport(map: Size): Rect {
        val image=scaled
        if (image.isEmpty()) return Rect.Zero
        val center=map.center-Offset(pan.x*map.width/image.width,pan.y*map.height/image.height)
        val extent=Size(map.width*min(1f,frame.width/image.width),map.height*min(1f,frame.height/image.height))
        return Rect(center-extent.center,extent)
    }
    fun moveViewport(map: Size, center: Offset) {
        if (map.isEmpty()) return
        val delta=map.center-center
        change(1f,delta=Offset(delta.x*scaled.width/map.width,delta.y*scaled.height/map.height)-pan)
    }
    fun actualSize() {
        fit()
        zoom=nativeZoom
    }
    fun change(factor: Float, focus: Offset = Offset.Zero, delta: Offset = Offset.Zero) {
        val old = zoom
        zoom = (old*factor).coerceIn(minimum,limit)
        if (zoom <= 1f) {
            pan = Offset.Zero
            return
        }
        val next = focus + (pan-focus)*(zoom/old) + delta
        val x = max(0f,(scaled.width-frame.width)/2)
        val y = max(0f,(scaled.height-frame.height)/2)
        pan = Offset(if (x == 0f) 0f else next.x.coerceIn(-x,x),
            if (y == 0f) 0f else next.y.coerceIn(-y,y))
    }
}

@Composable
private fun MiniMap(url: String,v: PhotoView) {
    val accent = pink
    Column(Modifier.clip(RoundedCornerShape(10.dp)).backgroundMaterial(enable=true,style=Material.Regular)
        .padding(8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.width(92.dp).height((92f/v.ratio).coerceIn(44f,180f).dp)
            .pointerInput(v) {
                awaitEachGesture {
                    val down=awaitFirstDown(requireUnconsumed=false)
                    val map=Size(min(size.width.toFloat(),size.height*v.ratio),min(size.height.toFloat(),size.width/v.ratio))
                    val origin=size.toSize().center-map.center
                    val rect=v.viewport(map)
                    val point=down.position-origin
                    val grab=if ((rect.height >= map.height || point.y in rect.top..rect.bottom) &&
                        (rect.width >= map.width || point.x in rect.left..rect.right))
                        point-rect.center else Offset.Zero
                    v.moveViewport(map,point-grab)
                    down.consume()
                    while (true) {
                        val pointer=awaitPointerEvent().changes.firstOrNull { it.id==down.id } ?: break
                        if (!pointer.pressed) break
                        v.moveViewport(map,pointer.position-origin-grab)
                        pointer.consume()
                    }
                }
            },contentAlignment=Alignment.Center) {
            Box(Modifier.aspectRatio(v.ratio).clip(RoundedCornerShape(4.dp))) {
                AsyncImage(url,null,Modifier.fillMaxSize().oriented(v),contentScale=ContentScale.Fit)
                Canvas(Modifier.fillMaxSize()) {
                    val rect=v.viewport(size)
                    drawRect(accent.copy(.22f),rect.topLeft,rect.size)
                    drawRect(accent,rect.topLeft,rect.size,style=Stroke(2.dp.toPx()))
                }
            }
        }
        Text("${(v.zoom*100).roundToInt()}%",Modifier.padding(top=5.dp),color=primary,fontSize=13.sp)
    }
}

@Composable
private fun PhotoCanvas(url: String,v: PhotoView,modifier: Modifier) {
    val context = LocalContext.current
    var retry by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("加载中…") }
    DisposableEffect(v) { onDispose { v.scaling=false } }
    Box(modifier.clip(RoundedCornerShape(8.dp))
        .onSizeChanged { v.frame=it.toSize(); v.change(1f) }
        .pointerInput(context) {
            var initial = 1f
            detectSpatialScaleGesture(context,
                onScaleStart = { initial=v.zoom; v.scaling=true },
                onScaleEnd = { v.scaling=false },
                onScaleCancel = { v.scaling=false },
                onScale = {
                    if (it.scaleValue.isFinite() && it.scaleValue>0f)
                        v.change(initial*it.scaleValue/v.zoom)
                })
        }
        .pointerInput(Unit) {
            detectTapGestures(onDoubleTap={
                if (v.zoom!=1f) v.fit() else if (v.longImage) v.fitWidth() else v.change(2.5f,it-v.frame.center)
            })
        }.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed=false)
                var movement = Offset.Zero
                var panImage = false
                var multi = false
                do {
                    val e = awaitPointerEvent()
                    val delta = e.calculatePan()
                    multi = multi || v.scaling || e.changes.count { it.pressed }>=2
                    if (v.scaling) continue
                    movement += delta
                    panImage = panImage || multi || v.shouldPan(movement,viewConfiguration.touchSlop)
                    if (panImage && !e.changes.any { it.isConsumed }) {
                        val center = e.calculateCentroid(useCurrent=false)
                        if (center.isSpecified) v.change(e.calculateZoom(),center-v.frame.center,delta)
                        e.changes.forEach { it.consume() }
                    }
                } while (e.changes.any { it.pressed })
            }
        }.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent()
                    if (e.type==PointerEventType.Scroll) e.changes.forEach {
                        if (v.longImage && v.scaled.height > v.frame.height) v.change(1f,delta=Offset(0f,-it.scrollDelta.y*64.dp.toPx())) else
                        v.change(1-it.scrollDelta.y.coerceIn(-1f,1f)*.2f,it.position-v.frame.center)
                        it.consume()
                    }
                }
            }
        },contentAlignment=Alignment.Center) {
        key(retry) {
            AsyncImage(remember { ImageRequest.Builder(context).data(url).size(4096,4096)
                .precision(coil.size.Precision.INEXACT)
                .scale(coil.size.Scale.FIT).build() },"图片",Modifier.fillMaxSize().graphicsLayer {
                scaleX=v.zoom; scaleY=v.zoom; translationX=v.pan.x; translationY=v.pan.y
            }.oriented(v),contentScale=ContentScale.Fit,onSuccess={
                val d=it.result.drawable
                val bitmap=(d as? android.graphics.drawable.BitmapDrawable)?.bitmap
                val width=bitmap?.width ?: d.intrinsicWidth
                val height=bitmap?.height ?: d.intrinsicHeight
                v.previewLoaded(Size(width.toFloat(),height.toFloat()),it.result.isSampled)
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
