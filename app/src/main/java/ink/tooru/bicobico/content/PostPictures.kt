package ink.tooru.bicobico.content

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.decode.BitmapFactoryDecoder
import coil.request.ImageRequest
import coil.size.Scale
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import ink.tooru.bicobico.R
import ink.tooru.bicobico.data.Picture

// Interpolate heights, not aspect ratios, so both drag directions meet at the same point.
internal fun postPictureHeight(width: Float, aspect: Float, adjacent: Float, offset: Float): Float {
    val height = width / aspect
    return height + (width / adjacent - height) * kotlin.math.abs(offset)
}

@Composable
internal fun PostPictures(images: List<Picture>, pager: PagerState) {
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    val index = pager.currentPage.coerceIn(images.indices)
    val aspects = remember(images) { images.map { it.aspect }.toMutableStateList() }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val context = LocalContext.current
    Box(Modifier.fillMaxWidth().clip(shape).background(primary.copy(.05f))
        .hoverable(hover).onFocusChanged { focused = it.hasFocus }) {
        HorizontalPager(state = pager,userScrollEnabled = images.size > 1,
            modifier = Modifier.fillMaxWidth().layout { measurable, constraints ->
                val page = pager.currentPage.coerceIn(images.indices)
                val offset = pager.currentPageOffsetFraction
                val adjacent = (page + if (offset < 0) -1 else 1).coerceIn(images.indices)
                val height = postPictureHeight(constraints.maxWidth.toFloat(),aspects[page],
                    aspects[adjacent],offset).roundToInt().coerceAtLeast(1)
                val child = measurable.measure(constraints.copy(minHeight = height,maxHeight = height))
                layout(child.width,child.height) { child.place(0,0) }
            }) { page ->
            val picture = images[page]
            val request = remember(context,picture) {
                ImageRequest.Builder(context).data(picture.url)
                    .size(1600,4096).scale(Scale.FIT).build()
            }
            var failed by remember(picture) { mutableStateOf(false) }
            Box(Modifier.fillMaxSize().target(shape) { navigator.openGallery(images,page) },
                contentAlignment = Alignment.Center) {
                AsyncImage(request,"查看大图 ${page+1} / ${images.size}",Modifier.fillMaxSize(),
                    contentScale = ContentScale.FillWidth,alignment = Alignment.TopCenter,
                    onSuccess = { result ->
                        val size = result.painter.intrinsicSize
                        if (size.isSpecified && size.width > 0 && size.height > 0) {
                            aspects[page] = size.width / size.height
                        }
                    },onError = { failed = true })
                if (failed) Text("图片加载失败，点击查看原图",color = secondary,fontSize = 16.sp)
            }
        }
        if (images.size > 1) {
            Text("${index+1} / ${images.size}",color = Color.White,fontSize = 14.sp,
                modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp)
                    .background(Color.Black.copy(.54f),CircleShape).padding(11.dp,5.dp))
            if (hovered || focused) {
                if (index > 0) PictureArrow(Modifier.align(Alignment.CenterStart),false) {
                    scope.launch { pager.animateScrollToPage(index-1) }
                }
                if (index < images.lastIndex) PictureArrow(Modifier.align(Alignment.CenterEnd),true) {
                    scope.launch { pager.animateScrollToPage(index+1) }
                }
            }
        }
    }
}

@Composable
private fun PictureArrow(modifier: Modifier, next: Boolean, click: () -> Unit) {
    Box(modifier.padding(horizontal = 12.dp).size(48.dp).background(Color.Black.copy(.48f),CircleShape)
        .target(CircleShape,click),contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_chevron_down),if (next) "下一张" else "上一张",
            Modifier.size(22.dp).rotate(if (next) -90f else 90f),tint = Color.White)
    }
}

@Composable
internal fun PictureStrip(images: List<Picture>, pager: PagerState) {
    val index = pager.currentPage.coerceIn(images.indices)
    val scope = rememberCoroutineScope()
    val strip = rememberLazyListState()
    val context = LocalContext.current
    val decoder = remember { BitmapFactoryDecoder.Factory() }
    val shape = RoundedCornerShape(12.dp)
    LaunchedEffect(index) {
        val layout = strip.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
        if (item == null || item.offset < 0 || item.offset + item.size > layout.viewportEndOffset) {
            strip.animateScrollToItem(index,-((layout.viewportEndOffset - (item?.size ?: 0)) / 2).coerceAtLeast(0))
        }
    }
    LazyRow(Modifier.fillMaxWidth(),state = strip,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(images.size) { i ->
            val url = images[i].url
            var source by remember(url) { mutableStateOf(thumbnailUrl(url,192)) }
            val thumbnail = remember(context,source) {
                ImageRequest.Builder(context).data(source).size(192).scale(Scale.FIT)
                    .decoderFactory(decoder).memoryCacheKey("post-thumb:$url").build()
            }
            AsyncImage(thumbnail,"第 ${i+1} 张",Modifier.size(60.dp).choiceTarget(i == index,shape) {
                scope.launch { pager.scrollToPage(i) }
            }
                .then(if (i == index) Modifier.border(3.dp,pink,shape) else Modifier),
                contentScale = ContentScale.Crop,onError = { if (source != url) source = url })
        }
    }
}
