package ink.tooru.bicobico.platform

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.ImageDecoderDecoder
import coil.memory.MemoryCache
import com.pico.spatial.ui.foundation.dsl.launch
import ink.tooru.bicobico.mainApp
import ink.tooru.bicobico.data.Diagnostics

class SpatialApplication : Application(), ImageLoaderFactory {
    override fun newImageLoader() = ImageLoader.Builder(this)
        .memoryCache {
            val budget = minOf(Runtime.getRuntime().maxMemory() / 5, 48L * 1024 * 1024)
            MemoryCache.Builder(this).maxSizeBytes(budget.toInt()).build()
        }
        .components { add(ImageDecoderDecoder.Factory()) }.build()

    override fun onCreate() {
        super.onCreate()
        ink.tooru.bicobico.content.CinemaSettings.load(this)
        Diagnostics.start(noBackupFilesDir) { sampleDeviceState() }
        launch(::mainApp)
    }
}
