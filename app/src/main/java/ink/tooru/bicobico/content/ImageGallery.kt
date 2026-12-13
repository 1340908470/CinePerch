package ink.tooru.bicobico.content

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.layout.zOffset
import ink.tooru.bicobico.R
import ink.tooru.bicobico.data.Picture
import kotlinx.coroutines.launch

internal val LocalGallery = staticCompositionLocalOf<(List<Picture>,Int) -> Unit> { { _,_ -> } }

@Composable
internal fun GalleryHost(compact: Boolean = false, content: @Composable () -> Unit) {
    var gallery by remember { mutableStateOf<Pair<List<Picture>,Int>?>(null) }
    CompositionLocalProvider(LocalGallery provides { images,index -> gallery = images to index }) {
        Box(Modifier.fillMaxSize()) {
            content()
            gallery?.let { (images,index) -> ImageGallery(images,index,compact) { gallery = null } }
        }
    }
}

@Composable
private fun ImageGallery(images: List<Picture>,start: Int,compact: Boolean,close: () -> Unit) {
    val pager = rememberPagerState(initialPage = start,pageCount = { images.size })
    val scope = rememberCoroutineScope()
    var zoom by remember(pager.currentPage) { mutableFloatStateOf(1f) }
    var pan by remember(pager.currentPage) { mutableStateOf(Offset.Zero) }
    fun scale(amount: Float) { zoom = amount.coerceIn(1f,6f); pan = Offset.Zero }
    Column(Modifier.fillMaxSize().zOffset { 24.dp.toPx() }.background(Color.Black)
        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Final) } }) {
        CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().background(panelBacking).padding(horizontal = if (compact) 6.dp else 14.dp,vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 14.dp)) {
                if (!compact) BackButton(close)
                Text("${pager.currentPage+1} / ${images.size}",color = primary,fontSize = 17.sp)
                Spacer(Modifier.weight(1f))
                Tool(R.drawable.ic_player_previous,"上一张",pager.currentPage>0) { scope.launch { pager.animateScrollToPage(pager.currentPage-1) } }
                Tool(R.drawable.ic_player_next,"下一张",pager.currentPage<images.lastIndex) { scope.launch { pager.animateScrollToPage(pager.currentPage+1) } }
                Tool(R.drawable.ic_collapse,"缩小图片",zoom>1f) { scale(zoom/1.5f) }
                if (!compact) Text("${(zoom*100).toInt()}%",color = primary)
                Tool(R.drawable.ic_expand,"放大图片",zoom<6f) { scale(zoom*1.5f) }
                Tool(R.drawable.ic_cross,"关闭图片",click = close)
            }
        }
        HorizontalPager(pager,Modifier.fillMaxSize(),userScrollEnabled = zoom == 1f) { page ->
            val current = page == pager.currentPage
            Box(Modifier.fillMaxSize().clipToBounds().pointerInput(page) {
                detectTapGestures(onDoubleTap = { scale(if (zoom>1f) 1f else 2.5f) },onTap = { close() })
            }.pointerInput(zoom>1f,page) {
                if (zoom>1f) detectDragGestures { change,delta ->
                    change.consume()
                    val x = size.width*(zoom-1)/2
                    val y = size.height*(zoom-1)/2
                    pan = Offset((pan.x+delta.x).coerceIn(-x,x),(pan.y+delta.y).coerceIn(-y,y))
                }
            }.pointerInput(page) {
                awaitPointerEventScope { while (true) {
                    val e = awaitPointerEvent()
                    if (e.type == PointerEventType.Scroll) e.changes.forEach {
                        scale(zoom-it.scrollDelta.y.coerceIn(-1f,1f)*.25f)
                        it.consume()
                    }
                } }
            }) {
                AsyncImage(images[page].url,"图片 ${page+1}",Modifier.fillMaxSize().graphicsLayer {
                    if (current) { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }
                },contentScale = ContentScale.Fit)
            }
        }
    }
}
