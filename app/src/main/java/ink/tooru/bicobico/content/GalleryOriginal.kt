package ink.tooru.bicobico.content

import android.graphics.ImageDecoder
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.*

internal class PhotoSource(private val view: PhotoView, private val request: (Boolean)->Unit) {
    fun load(pixel: Boolean=false) {
        if (view.original==null) request(pixel)
        else {
            view.detail=true
            if (pixel) view.actualSize()
        }
    }
}

@Composable
internal fun rememberPhotoSource(url: String,v: PhotoView): PhotoSource {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    DisposableEffect(v) { onDispose { v.original?.delete() } }
    return remember(v) {
        var pending: Job?=null
        PhotoSource(v) { pixel ->
            pending?.cancel()
            pending=scope.launch {
                v.notice="正在读取原图…"
                var file: File?=null
                try {
                    val size=withContext(Dispatchers.IO) {
                        val temp=File.createTempFile("gallery-", ".img",context.cacheDir)
                        file=temp
                        fetchPhoto(url,temp)
                        var dimensions=Size.Zero
                        ImageDecoder.decodeBitmap(ImageDecoder.createSource(temp)) { decoder,info,_ ->
                            dimensions=Size(info.size.width.toFloat(),info.size.height.toFloat())
                            decoder.setTargetSize(1,1)
                        }
                        dimensions
                    }
                    v.pixels=size
                    v.aspect=size.width/size.height
                    v.original=file
                    v.detail=true
                    v.notice=""
                    if (pixel) v.actualSize() else if (v.reading) v.read() else v.change(1f)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    v.notice="原图读取失败，请重试"
                } finally {
                    if (file!=v.original) file?.delete()
                }
            }
        }
    }
}

// Decode only the visible rectangle after movement settles. The preview tracks every gesture.
@Composable
internal fun OriginalLayer(v: PhotoView) {
    val file=v.original ?: return
    val zoom=v.zoom
    val frame=v.frame
    val pan=v.pan
    val turns=v.turns
    if (frame.width<=0f || frame.height<=0f) return
    val scale=zoom/v.nativeZoom
    val center=when(turns) {
        1 -> Offset(pan.y,-pan.x)
        2 -> -pan
        3 -> Offset(-pan.y,pan.x)
        else -> pan
    }
    val window=if (v.sideways) Size(frame.height,frame.width) else frame
    val origin=window.center + center - v.pixels.center*scale
    val sample=max(1,(1f/scale).toInt())
    val step=scale*sample
    val crop=Rect(max(0,floor(-origin.x/step).toInt()),max(0,floor(-origin.y/step).toInt()),
        min((v.pixels.width/sample).toInt(),ceil((window.width-origin.x)/step).toInt()),
        min((v.pixels.height/sample).toInt(),ceil((window.height-origin.y)/step).toInt()))
    if (crop.isEmpty) return
    key(file,crop,sample) {
        var image by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
        LaunchedEffect(Unit) {
            delay(100)
            try {
                image=withContext(Dispatchers.IO) {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder,_,_ ->
                        decoder.setTargetSampleSize(sample)
                        decoder.crop=crop
                    }.asImageBitmap()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                v.notice="该格式无法局部解码，已显示预览"
                v.detail=false
            }
        }
        image?.let { bitmap ->
            Canvas(Modifier.fillMaxSize().oriented(v)) {
                drawImage(bitmap,dstOffset=IntOffset((origin.x+crop.left*step).roundToInt(),
                    (origin.y+crop.top*step).roundToInt()),
                    dstSize=IntSize((bitmap.width*step).roundToInt(),(bitmap.height*step).roundToInt()))
            }
        }
    }
}