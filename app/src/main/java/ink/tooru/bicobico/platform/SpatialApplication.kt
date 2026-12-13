package ink.tooru.bicobico.platform

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.ImageDecoderDecoder
import com.pico.spatial.ui.foundation.dsl.launch
import ink.tooru.bicobico.mainApp

class SpatialApplication : Application(), ImageLoaderFactory {
    override fun newImageLoader() = ImageLoader.Builder(this)
        .components { add(ImageDecoderDecoder.Factory()) }.build()

    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
