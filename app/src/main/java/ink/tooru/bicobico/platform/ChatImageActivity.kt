package ink.tooru.bicobico.platform

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import ink.tooru.bicobico.data.ServiceError
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

/** Spatial windows don't own an Android ActivityResultRegistry. Keep the picker URI
 * grant inside this transient Activity, and return only a bounded image to the caller. */
internal class ChatImageActivity : Activity() {
    companion object {
        private var active: CompletableDeferred<ByteArray?>? = null

        suspend fun pick(context: Context): ByteArray? {
            if (active != null) throw ServiceError("已有选图窗口打开")
            val result = CompletableDeferred<ByteArray?>()
            active = result
            try {
                context.startActivity(Intent(context,ChatImageActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return withTimeoutOrNull(180000) { result.await() }
            } finally {
                if (active === result) active = null
                result.cancel()
            }
        }
    }

    private val request = active
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (request == null) return finish()
        if (savedInstanceState != null) return
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/*").putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("image/jpeg","image/png","image/webp","image/gif")),1)
        } catch (_: android.content.ActivityNotFoundException) {
            request.completeExceptionally(ServiceError("设备没有可用的图片选择器"))
            finish()
        }
    }

    @Deprecated("Activity result bridge for spatial windows")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (requestCode != 1 || resultCode != RESULT_OK || uri?.scheme != "content" || request?.isActive != true) {
            request?.complete(null)
            return finish()
        }
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    val out = ByteArrayOutputStream()
                    contentResolver.openInputStream(uri)?.use { input ->
                        val buffer = ByteArray(16384)
                        while (true) {
                            ensureActive()
                            val size = input.read(buffer)
                            if (size < 0) break
                            if (out.size() + size > 10 * 1024 * 1024) throw ServiceError("请选择 10 MB 以内的图片")
                            out.write(buffer,0,size)
                        }
                    }
                    val bytes = out.toByteArray()
                    val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes,0,bytes.size,info)
                    if (info.outWidth <= 0 || info.outHeight <= 0 ||
                        info.outMimeType !in setOf("image/jpeg","image/png","image/webp","image/gif"))
                        throw ServiceError("请选择 JPG、PNG、WebP 或 GIF 图片")
                    bytes
                }
                request.complete(bytes)
            } catch (e: Exception) { request.completeExceptionally(e) }
            finally { finish() }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        if (isFinishing) request?.complete(null)
        super.onDestroy()
    }
}
