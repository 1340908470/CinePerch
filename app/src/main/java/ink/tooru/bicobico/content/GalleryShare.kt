package ink.tooru.bicobico.content

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import ink.tooru.bicobico.data.Bili
import kotlinx.coroutines.*
import okhttp3.Request
import java.io.File

internal fun PhotoExport.original(context: Context, url: String, number: Int, share: Boolean) {
    if (job != null) return
    message = "第 ${number} 张 · 正在获取原图…"
    job = scope.launch {
        try {
            val intent = withContext(Dispatchers.IO) {
                val folder = File(context.cacheDir, "comment-cards").apply { mkdirs() }
                val cutoff = System.currentTimeMillis() - 86_400_000L
                folder.listFiles()?.filter { it.name.startsWith("Photo-") && it.lastModified() < cutoff }
                    ?.forEach { it.delete() }
                val temp = File.createTempFile("Photo-", ".tmp", folder)
                try {
                    fetchPhoto(url,temp)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(temp.path, bounds)
                    check(bounds.outWidth > 0 && bounds.outHeight > 0)
                    val mime = requireNotNull(bounds.outMimeType)
                    val ext = requireNotNull(MimeTypeMap.getSingleton().getExtensionFromMimeType(mime))
                    ensureActive()
                    if (share) {
                        val file = File(folder, "${temp.nameWithoutExtension}.$ext")
                        check(temp.renameTo(file))
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.commentcards", file)
                        Intent(Intent.ACTION_SEND).apply {
                            type = mime
                            putExtra(Intent.EXTRA_STREAM, uri)
                            clipData = ClipData.newUri(context.contentResolver, "图片", uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    } else {
                        val media = context.contentResolver
                        val values = ContentValues().apply {
                            put(MediaStore.Images.Media.DISPLAY_NAME, "CinePerch_${System.currentTimeMillis()}.$ext")
                            put(MediaStore.Images.Media.MIME_TYPE, mime)
                            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CinePerch")
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                        val uri = requireNotNull(media.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
                        try {
                            requireNotNull(media.openOutputStream(uri)).use { out ->
                                temp.inputStream().use { it.copyTo(out) }
                            }
                            ensureActive()
                            values.clear()
                            values.put(MediaStore.Images.Media.IS_PENDING, 0)
                            check(media.update(uri, values, null, null) > 0)
                        } catch (error: Throwable) {
                            media.delete(uri, null, null)
                            throw error
                        }
                        null
                    }
                } finally {
                    temp.delete()
                }
            }
            if (intent != null) {
                context.startActivity(Intent.createChooser(intent, "分享图片").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                message = ""
            } else message = "第 ${number} 张已保存至 Pictures/CinePerch"
        } catch (e: CancellationException) {
            message = "已取消"
            throw e
        } catch (e: Exception) {
            message = if (share) "分享失败，请检查网络或分享应用" else "保存失败，请检查网络和存储空间"
        } finally {
            job = null
        }
    }
}

internal suspend fun fetchPhoto(url: String,temp: File) = coroutineScope {
    val request = Request.Builder().url(url).header("Referer", "https://www.bilibili.com/")
        .header("User-Agent", Bili.UA).build()
    Bili.client.newCall(request).execute().use { response ->
        check(response.isSuccessful)
        val input = requireNotNull(response.body).byteStream()
        temp.outputStream().use { output ->
            val buffer = ByteArray(65536)
            while (true) {
                ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                output.write(buffer, 0, count)
            }
        }
    }
}