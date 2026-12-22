package ink.tooru.bicobico.content

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import coil.ImageLoader
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.math.roundToInt

private val gifDecoder = Semaphore(1)

// Read the existing cache only. Use a few stills for the system's hover effect
// without running an AnimatedImageDrawable for every visible thumbnail.
@Suppress("DEPRECATION")
@OptIn(coil.annotation.ExperimentalCoilApi::class)
internal suspend fun gifSamples(loader: ImageLoader, key: String): List<ImageBitmap> {
    delay(450)
    return gifDecoder.withPermit {
        withContext(Dispatchers.IO) {
            try {
                loader.diskCache?.openSnapshot(key)?.use { entry ->
                    val file = entry.data.toFile()
                    if (file.length() > 8L * 1024 * 1024) return@use emptyList()
                    val header = file.inputStream().use { it.readNBytes(10) }
                    if (!smallGif(header)) return@use emptyList()
                    val movie = android.graphics.Movie.decodeFile(file.path) ?: return@use emptyList()
                    val duration = movie.duration()
                    if (duration <= 0 || movie.width() <= 0 || movie.height() <= 0) return@use emptyList()
                    val scale = minOf(1f,192f / maxOf(movie.width(),movie.height()))
                    val w = (movie.width() * scale).roundToInt().coerceAtLeast(1)
                    val h = (movie.height() * scale).roundToInt().coerceAtLeast(1)
                    List(8) { i ->
                        ensureActive()
                        movie.setTime(i * (duration / 8))
                        val bitmap = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(bitmap)
                        canvas.scale(scale,scale)
                        movie.draw(canvas,0f,0f)
                        bitmap.asImageBitmap()
                    }
                }.orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { emptyList() }
        }
    }
}

internal fun smallGif(header: ByteArray): Boolean {
    if (header.size < 10 || String(header,0,6,Charsets.US_ASCII) !in listOf("GIF87a","GIF89a")) return false
    fun dimension(i: Int) = (header[i].toInt() and 255) + 256 * (header[i+1].toInt() and 255)
    return dimension(6).toLong() * dimension(8) in 1L..4_194_304L
}
