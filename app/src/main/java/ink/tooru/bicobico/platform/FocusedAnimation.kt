package ink.tooru.bicobico.platform

import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import coil.ImageLoader
import coil.decode.Decoder
import coil.decode.ImageDecoderDecoder
import coil.fetch.SourceResult
import coil.request.Options

// Coil's painter starts every Animatable as soon as it enters composition.
// Expose a normal Drawable to the painter and let the focused item own playback.
internal class FocusedAnimation(image: Drawable) : DrawableWrapper(image) {
    val animation = image as Animatable

    class Factory : Decoder.Factory {
        private val images = ImageDecoderDecoder.Factory()

        override fun create(result: SourceResult, options: Options, imageLoader: ImageLoader): Decoder? {
            val decoder = images.create(result,options,imageLoader) ?: return null
            return Decoder {
                val decoded = decoder.decode() ?: return@Decoder null
                val image = decoded.drawable
                if (image is Animatable) decoded.copy(drawable = FocusedAnimation(image)) else decoded
            }
        }
    }
}
