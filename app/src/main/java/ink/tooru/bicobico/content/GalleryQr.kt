package ink.tooru.bicobico.content

import android.content.*
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.menu.Menu
import ink.tooru.bicobico.R
import kotlinx.coroutines.*

internal fun decodeQr(pixels: IntArray,w: Int,h: Int): String? {
    val source=RGBLuminanceSource(w,h,pixels)
    for (luma in listOf(source,source.invert())) {
        try {
            return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(luma)),
                mapOf(DecodeHintType.TRY_HARDER to true,DecodeHintType.CHARACTER_SET to "UTF-8")).text
        } catch (_: ReaderException) { }
    }
    return null
}

@Composable
internal fun QrTool(url: String) {
    val context=LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box {
        Tool(R.drawable.ic_gallery_qr,"识别二维码",selected=open) { open=true }
        if (open) Menu(positionProvider=panelMenuPosition(),onDismissRequest={ open=false }) {
            var result by remember { mutableStateOf<String?>(null) }
            var status by remember { mutableStateOf("正在识别…") }
            LaunchedEffect(url) {
                try {
                    result=withContext(Dispatchers.Default) {
                        val request=ImageRequest.Builder(context).data(url).size(2560,2560)
                            .scale(coil.size.Scale.FIT).allowHardware(false).build()
                        val bitmap=requireNotNull(context.imageLoader.execute(request).drawable).toBitmap()
                        val w=bitmap.width
                        val h=bitmap.height
                        val pixels=IntArray(w*h)
                        bitmap.getPixels(pixels,0,w,0,0,w,h)
                        decodeQr(pixels,w,h)
                    }
                    status=if (result==null) "未识别到二维码" else "二维码内容"
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { status="图片读取失败" }
            }
            Column(Modifier.width(340.dp).padding(16.dp)) {
                Text(status,color=primary,fontSize=16.sp)
                result?.let { value ->
                    Text(value,Modifier.padding(vertical=10.dp),color=primary,fontSize=15.sp,maxLines=6)
                    Row {
                        Tool(R.drawable.ic_copy,"复制内容") {
                            context.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("二维码",value))
                            status="已复制"
                        }
                        val uri=Uri.parse(value)
                        if (uri.scheme in listOf("https","http") && !uri.host.isNullOrBlank()) {
                            Tool(R.drawable.ic_link,"打开网页") {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW,uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    open=false
                                } catch (_: ActivityNotFoundException) { status="未找到浏览器" }
                            }
                        }
                    }
                }
            }
        }
    }
}