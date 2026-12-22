package ink.tooru.bicobico.content

import android.graphics.drawable.BitmapDrawable
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.round
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Scale
import ink.tooru.bicobico.data.*
import kotlinx.coroutines.*
import org.json.JSONObject
import com.pico.spatial.ui.foundation.hover.SpatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.hover.spatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.tween
import com.pico.spatial.ui.platform.LocalSpatialContainerStateManager
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal class ShotGrid(info: JSONObject) {
    val times = info.optJSONArray("index")
    private val urls = info.optJSONArray("image")
    val columns = info.optInt("img_x_len",10).coerceIn(1,100)
    val rows = info.optInt("img_y_len",10).coerceIn(1,100)
    val capacity = columns * rows
    fun url(sheet: Int) = urls?.optString(sheet)?.secureUrl()?.takeIf { it.startsWith("https://") }

    // The seek index sometimes has a leading sentinel followed by the first 0.
    val firstSheetCount = minOf(capacity,(times?.length() ?: 0) -
        if (times != null && times.length() > 1 && times.optLong(1) == 0L) 1 else 0)
}

private fun videoSelector(bvid: String, aid: Long) = when {
    bvid.startsWith("BV") && bvid.all { it.isLetterOrDigit() } -> "bvid=$bvid"
    aid > 0 -> "aid=$aid"
    else -> null
}

internal suspend fun Clip.previewGrid(read: suspend (String) -> JSONObject): ShotGrid? {
    if (live) return null
    var id = videoSelector(bvid,aid)
    var part = cid
    if ((id == null || part <= 0) && (episode > 0 || season > 0)) {
        val selector = if (episode > 0) "ep_id=$episode" else "season_id=$season"
        val episodes = read("/pgc/view/web/season?$selector").optJSONArray("episodes").objects()
            .filter { it.optLong("cid") > 0 }
        val ep = if (episode > 0) episodes.firstOrNull { it.optLong("id") == episode }
            else episodes.firstOrNull { it.str("badge") !in setOf("预告","花絮","预告片") }
        if (ep == null) return null
        id = videoSelector(ep.str("bvid"),ep.optLong("aid"))
        part = ep.optLong("cid")
    }
    if (id == null) return null
    if (part <= 0) {
        val view = read("/x/web-interface/view?$id")
        part = view.optLong("cid").takeIf { it > 0 }
            ?: view.optJSONArray("pages")?.optJSONObject(0)?.optLong("cid") ?: return null
    }
    if (part <= 0) return null
    val grid = ShotGrid(read("/x/player/videoshot?$id&cid=$part&index=1"))
    return grid.takeIf { it.firstSheetCount > 1 && it.url(0) != null }
}

// Bound both simultaneous downloads and retained frames. Never retain a full
// 100-frame sheet for every card, and do not compete with the cover image cache.
private val previewLoads = Semaphore(2)
// Only record the first success and failure per process. No card or account identifiers.
private var loggedReady = false
private var loggedFailure = false

private fun reportPreview(count: Int, failure: String = "no images") {
    if (count > 0 && !loggedReady) {
        loggedReady = true
        Log.i("BiCoBiCo","Cover preview frames=$count")
    } else if (count == 0 && !loggedFailure) {
        loggedFailure = true
        Log.i("BiCoBiCo","Cover preview unavailable $failure")
    }
}

internal fun previewSamples(total: Int): List<Int> {
    if (total < 2) return emptyList()
    val count = minOf(total,6)
    return List(count) { it * (total - 1) / (count - 1) }
}

private suspend fun ShotGrid.frames(context: android.content.Context): List<ImageBitmap> {
    val request = ImageRequest.Builder(context).data(url(0))
        .addHeader("Referer","https://www.bilibili.com/")
        .size(columns * 128,rows * 96).scale(Scale.FIT)
        .allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED).build()
    val image = (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap
        ?: return emptyList()
    val w = image.width / columns
    val h = image.height / rows
    if (w == 0 || h == 0) return emptyList()
    return withContext(Dispatchers.Default) {
        previewSamples(firstSheetCount).map { index ->
            Bitmap.createBitmap(image,index % columns * w,index / columns * h,w,h).asImageBitmap()
        }
    }
}

@Composable
internal fun VideoCover(clip: Clip, focus: PreviewFocus, modifier: Modifier, width: Int = 640) {
    Box(modifier) {
        ListImage(clip.cover,Modifier.fillMaxSize(),width,animate = false)
        if (!clip.live) PreviewSheet(clip,focus)
    }
}

// The compositor evaluates both states up front and applies the active branch
// to the selected group. No callback, polling or per-card animation clock.
@Composable
internal fun HoverFrames(focus: PreviewFocus, frames: List<ImageBitmap>, dwellMs: Int, stepMs: Int,
                         scale: ContentScale = ContentScale.Crop) {
    frames.forEachIndexed { index, frame ->
        Image(frame,null,Modifier.fillMaxSize()
            .spatialHoverEffectGroup(focus.group.behavior(SpatialHoverEffectGroup.Behavior.Responder))
            .spatialHoverEffect { state ->
                animation(tween(durationMillis = 45,
                    delayMillis = if (state.isActive) dwellMs + index * stepMs else 0)) {
                    alpha(if (state.isActive) 1f else 0f)
                }
            },contentScale = scale)
    }
}

@Composable
private fun PreviewSheet(clip: Clip, focus: PreviewFocus) {
    val account = LocalAccount.current
    val context = LocalContext.current
    val window = LocalSpatialContainerStateManager.current
    val direct = focus.visible()
    if (!direct && (!focus.spatial || !(window.isFocused.value || window.isOnstage.value))) return
    var position by remember(focus) { mutableStateOf<IntOffset?>(null) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { layout ->
        val bounds = layout.boundsInWindow()
        position = if (bounds.width >= layout.size.width * .25f && bounds.height >= layout.size.height * .25f)
            layout.positionInWindow().round() else null
    }) {
        val at = position
        if (at != null) key(focus,clip.key,clip.cid,clip.aid,account.revision) {
            var frames by remember { mutableStateOf<List<ImageBitmap>?>(null) }
            val generation = focus.generation
            var ready by remember(at,direct,generation) { mutableStateOf(false) }
            LaunchedEffect(at,direct,generation) {
                if (direct) {
                    if (!focus.awaitDwell(generation)) return@LaunchedEffect
                } else delay(450)
                if (frames == null) {
                    try {
                        frames = previewLoads.withPermit {
                            val grid = clip.previewGrid(account::read)
                            val result = grid?.frames(context).orEmpty()
                            reportPreview(result.size,if (grid == null) "missing index" else "sheet decode")
                            result
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        reportPreview(0,e.javaClass.simpleName)
                    }
                }
                ready = true
            }
            val images = frames
            if (ready && !images.isNullOrEmpty()) {
                if (direct) {
                    var frame by remember { mutableIntStateOf(0) }
                    LaunchedEffect(images) {
                        while (isActive) {
                            delay(500)
                            frame = (frame + 1) % images.size
                        }
                    }
                    Image(images[frame],null,Modifier.fillMaxSize(),contentScale = ContentScale.Crop)
                } else HoverFrames(focus,images,1000,500)
            }
        }
    }
}
