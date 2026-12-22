package ink.tooru.bicobico.content

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import ink.tooru.bicobico.platform.FocusedAnimation
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay

@Composable
internal fun FocusImage(
    model: Any?, description: String?, modifier: Modifier,
    placeholder: Painter? = null, error: Painter? = null,
    alignment: Alignment = Alignment.Center, contentScale: ContentScale = ContentScale.Fit,
    alpha: Float = 1f, animate: Boolean = true,
    autoplay: Boolean = false, thumbnail: Boolean = false,
    onSuccess: ((AsyncImagePainter.State.Success) -> Unit)? = null,
    onError: ((AsyncImagePainter.State.Error) -> Unit)? = null
) {
    var animated by remember(model) { mutableStateOf<FocusedAnimation?>(null) }
    // Only animated formats need an extra input target. Detection follows
    // the decoded bytes, including animated WebP served under a signed URL.
    val image = animated
    val focus = if (image != null && animate && !autoplay) rememberPreviewFocus(image) else null
    val direct = focus?.visible() == true
    if (image != null && (autoplay || direct)) {
        LaunchedEffect(image,focus?.generation) {
            if (focus?.moved == true) delay(150)
            image.animation.start()
            try { awaitCancellation() } finally { image.animation.stop() }
        }
    }
    var cacheKey by remember(model) { mutableStateOf<String?>(null) }
    @Composable fun Content(target: Modifier) {
        AsyncImage(model,description,target,placeholder = placeholder,error = error,
            contentScale = contentScale,alignment = alignment,alpha = alpha,
            onSuccess = {
                animated = it.result.drawable as? FocusedAnimation
                if (thumbnail) cacheKey = it.result.diskCacheKey
                onSuccess?.invoke(it)
            },onError = {
                animated = null
                onError?.invoke(it)
            })
    }
    val target = if (focus == null) modifier else modifier.previewFocus(focus)
    if (!thumbnail) {
        Content(target)
    } else {
        val trigger = if (focus?.spatial == true) target.spatialHoverEffect { _ -> alpha(1f) } else target
        Box(trigger) {
            Content(Modifier.fillMaxSize())
            if (image != null) {
                val source = cacheKey
                if (focus != null && focus.spatial && !direct && source != null) {
                    val loader = LocalContext.current.imageLoader
                    val frames by produceState(emptyList(),source) {
                        value = gifSamples(loader,source)
                    }
                    HoverFrames(focus,frames,0,160,contentScale)
                }
                Text("动图",Modifier.align(Alignment.TopEnd).padding(5.dp)
                    .background(Color.Black.copy(.7f),RoundedCornerShape(5.dp)).padding(4.dp,2.dp),
                    color = Color.White,fontSize = 10.sp,lineHeight = 12.sp,maxLines = 1)
            }
        }
    }
}
