package ink.tooru.bicobico.content

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.menu.Menu
import ink.tooru.bicobico.R
import ink.tooru.bicobico.player.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt

private const val SHOW_STEREO_PHOTO = false

internal class PhotoExport(val scope: CoroutineScope) {
    var job by mutableStateOf<Job?>(null)
    var message by mutableStateOf("")
}

@Composable
internal fun PhotoActions(state: PhotoExport,url: String,number: Int) {
    val context = LocalContext.current.applicationContext
    fun start(tuning: StereoTuning) {
        if (state.job!=null) return
        state.message="第 ${number} 张 · 转换中…"
        state.job=state.scope.launch {
            try {
                val result=withContext(Dispatchers.IO) {
                    val request=ImageRequest.Builder(context).data(url).size(2048,2048)
                        .scale(coil.size.Scale.FIT).allowHardware(false).bitmapConfig(Bitmap.Config.ARGB_8888).build()
                    val source=context.imageLoader.execute(request).drawable?.toBitmap(config=Bitmap.Config.ARGB_8888)
                        ?: error("图片读取失败")
                    saveStereo(context,source,tuning)
                }
                state.message="第 ${number} 张 · $result"
            } catch (e: CancellationException) {
                state.message="已停止等待"
                throw e
            } catch (e: Exception) {
                state.message=when {
                    e.message=="图片读取失败" -> "图片读取失败，请重试"
                    else -> "空间照片保存失败，请检查存储空间"
                }
            } finally {
                state.job=null
            }
        }
    }
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        if (state.job==null) {
            var sharing by remember(url) { mutableStateOf(false) }
            Box {
                Tool(R.drawable.ic_share,"分享图片",selected=sharing) { sharing=true }
                if (sharing) Menu(positionProvider=panelMenuPosition(),onDismissRequest={ sharing=false }) {
                    Row(Modifier.padding(6.dp)) {
                        Tool(R.drawable.ic_gallery_save,"保存到本地") {
                            sharing=false
                            state.original(context,url,number,false)
                        }
                        Tool(R.drawable.ic_share,"系统分享") {
                            sharing=false
                            state.original(context,url,number,true)
                        }
                    }
                }
            }
            if (SHOW_STEREO_PHOTO) Box {
                var editing by remember(url) { mutableStateOf(false) }
                Tool(R.drawable.ic_gallery_stereo,"转空间照片 · SBS",selected=editing) { editing=true }
                if (editing) Menu(positionProvider=panelMenuPosition(),onDismissRequest={ editing=false }) {
                    val prefs=remember { context.getSharedPreferences("stereoPhoto",Context.MODE_PRIVATE) }
                    val defaults=StereoTuning(disparity=.016f)
                    val tuningState = remember { mutableStateOf(StereoTuning(
                        prefs.getFloat("disparity",defaults.disparity),
                        prefs.getFloat("depth",1f),prefs.getFloat("pop",0f))) }
                    Column(Modifier.width(352.dp).padding(12.dp)) {
                        Text("空间照片 · 左右并排",color=primary,fontSize=16.sp)
                        StereoSliders(tuningState)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                            Tool(R.drawable.ic_refresh,"恢复照片默认值") { tuningState.value=defaults }
                            Tool(R.drawable.ic_cross,"取消") { editing=false }
                            Tool(R.drawable.ic_gallery_save,"生成并保存空间照片") {
                                val tuning=tuningState.value
                                prefs.edit().putFloat("disparity",tuning.disparity)
                                    .putFloat("depth",tuning.depth).putFloat("pop",tuning.pop).apply()
                                editing=false
                                start(tuning)
                            }
                        }
                    }
                }
            }
        } else {
            Tool(R.drawable.ic_cross,"取消操作") { state.job?.cancel() }
        }
        if (state.message.isNotEmpty()) Text(state.message,color=primary.copy(.65f),fontSize=14.sp)
    }
}

private suspend fun saveStereo(context: Context,source: Bitmap,tuning: StereoTuning): String {
    fun estimate(size: DepthProfile): ByteArray {
        val rgba=direct(size.pixels*4)
        Bitmap.createScaledBitmap(source,size.width,size.height,true).copyPixelsToBuffer(rgba)
        val depth=direct(size.pixels)
        DepthEstimator(context,size).use { it.estimate(rgba,depth,0) }
        return ByteArray(size.pixels).also { depth.get(it) }
    }
    var size=if (DepthRuntime.available(context)) DepthProfile.photo(source.width.toFloat()/source.height)
        else DepthProfile.cpu
    val depth=if (tuning.disparity == 0f) ByteArray(size.pixels) else try { estimate(size) } catch (error: Throwable) {
        DepthRuntime.fallback(size,error)
        currentCoroutineContext().ensureActive()
        size=DepthProfile.cpu
        estimate(size)
    }
    val w=source.width
    val h=source.height
    val result=Bitmap.createBitmap(w*2,h,Bitmap.Config.ARGB_8888)
    val row=IntArray(w)
    val pair=IntArray(w*2)
    for (y in 0 until h) {
        currentCoroutineContext().ensureActive()
        source.getPixels(row,0,w,0,y,w,1)
        val fy=((y+.5f)*size.height/h-.5f).coerceIn(0f,size.height-1f)
        val base=fy.toInt()*size.width
        val next=minOf(base+size.width,size.pixels-size.width)
        val ty=fy-fy.toInt()
        for (x in row.indices) {
            val fx=((x+.5f)*size.width/w-.5f).coerceIn(0f,size.width-1f)
            val left=fx.toInt()
            val right=minOf(left+1,size.width-1)
            val tx=fx-left
            fun sample(rowStart: Int) = (depth.get(rowStart+left).toInt() and 255)*(1-tx) +
                (depth.get(rowStart+right).toInt() and 255)*tx
            val near=(sample(base)*(1-ty)+sample(next)*ty)/255f
            val offset=(tuning.offset(near)*w).roundToInt()
            pair[x]=row[(x-offset).coerceIn(row.indices)]
            pair[x+w]=row[(x+offset).coerceIn(row.indices)]
        }
        result.setPixels(pair,0,w*2,0,y,w*2,1)
    }
    val resolver=context.contentResolver
    val values=ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME,"BiCoBiCo_${System.currentTimeMillis()}_SBS.jpg")
        put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/BiCoBiCo")
        put(MediaStore.Images.Media.IS_PENDING,1)
    }
    val uri=requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values))
    try {
        check(resolver.openOutputStream(uri)?.use { result.compress(Bitmap.CompressFormat.JPEG,95,it) }==true)
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING,0)
        check(resolver.update(uri,values,null,null)>0)
    } catch (e: Throwable) {
        resolver.delete(uri,null,null)
        throw e
    }
    return "已保存至 Pictures/BiCoBiCo"
}
