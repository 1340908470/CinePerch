package ink.tooru.bicobico.content

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import ink.tooru.bicobico.data.Clip
import ink.tooru.bicobico.data.Comment
import ink.tooru.bicobico.data.Post
import kotlinx.coroutines.*
import java.io.File
import java.io.OutputStream

private fun Bitmap.writePng(stream: OutputStream) {
    stream.use { check(compress(Bitmap.CompressFormat.PNG, 100, it)) }
}

internal fun Context.shareCardIntent(bitmap: Bitmap): Intent {
    val dir = File(cacheDir, "comment-cards").apply { mkdirs() }
    val cutoff = System.currentTimeMillis() - 86_400_000L
    dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
    val file = File.createTempFile("CinePerch-", ".png", dir)
    bitmap.writePng(file.outputStream())
    val uri = FileProvider.getUriForFile(this, "$packageName.commentcards", file)
    return Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newUri(contentResolver, "分享卡片", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

internal fun Context.saveCard(bitmap: Bitmap): Uri {
    val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "CinePerch-${System.currentTimeMillis()}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CinePerch")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = checkNotNull(contentResolver.insert(images, values))
    try {
        bitmap.writePng(checkNotNull(contentResolver.openOutputStream(uri)))
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        check(contentResolver.update(uri, values, null, null) == 1)
        return uri
    } catch (e: Exception) {
        contentResolver.delete(uri, null, null)
        throw e
    }
}

@Composable
internal fun MenuCardPreview(clip: Clip, post: Post?, close: () -> Unit) {
    ShareCardPreview(clip,post = post,close = close,
        modifier = Modifier.width(350.dp).heightIn(max = 460.dp).padding(horizontal = 12.dp))
}

@Composable
internal fun ShareCardPreview(clip: Clip, comment: Comment? = null, post: Post? = null,
                              modifier: Modifier = Modifier.fillMaxSize(), close: () -> Unit) {
    val kind = when {
        comment != null -> "评论"
        post != null && !post.submission -> "动态"
        else -> clip.cardKind
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("正在生成${kind}卡片…") }
    LaunchedEffect(clip,comment,post) {
        bitmap = null
        try {
            bitmap = when {
                comment != null -> context.commentCard(clip,comment,post)
                post != null && !post.submission -> context.postCard(post)
                else -> context.videoCard(clip)
            }
            message = ""
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { message = "卡片生成失败，请返回重试" }
    }
    fun export(save: Boolean) {
        val card = bitmap ?: return
        if (busy) return
        busy = true
        message = if (save) "正在保存…" else "正在准备分享…"
        scope.launch {
            try {
                if (save) {
                    withContext(Dispatchers.IO) { context.saveCard(card) }
                    message = "已保存到 Pictures/CinePerch"
                } else {
                    val send = withContext(Dispatchers.IO) { context.shareCardIntent(card) }
                    context.startActivity(Intent.createChooser(send,"分享$kind").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    message = ""
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                message = if (save) "保存失败，请检查存储空间" else "无法打开系统分享，请保存图片"
            } finally { busy = false }
        }
    }
    Column(modifier.padding(vertical = 10.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f,fill = false).fillMaxWidth().verticalScroll(rememberScrollState())) {
            bitmap?.let {
                Image(it.asImageBitmap(),"${kind}分享卡片",Modifier.fillMaxWidth().aspectRatio(it.width.toFloat()/it.height))
            }
        }
        if (message.isNotEmpty()) Notice(message)
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BackButton(close)
            Action("保存图片",enabled = bitmap != null && !busy,modifier = Modifier.weight(1f)) { export(true) }
            Action("系统分享",selected = true,enabled = bitmap != null && !busy,modifier = Modifier.weight(1f)) { export(false) }
        }
    }
}
