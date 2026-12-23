package ink.tooru.bicobico.player

import android.content.Context
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.pico.spatial.audio.SpatialAudioTrackExtension
import com.pico.spatial.audio.SpatialAudioTrackExtension.SpatialAudioMode
import com.pico.spatial.core.ecs.Entity

/** Media3 owns the tracks. Only the main thread may attach or release the PICO child entity. */
internal class PanelAudio(
    context: Context,
    private val panel: Entity,
    mode: AudioMode,
    private val unavailable: () -> Unit
) : DefaultRenderersFactory(context) {
    private val spatialMode = when (mode) {
        AudioMode.AMBIENT -> SpatialAudioMode.AMBIENT
        AudioMode.OBJECT -> SpatialAudioMode.OBJECT
        AudioMode.OFF -> error("Disabled audio processing uses the default renderer")
    }
    private val main = Handler(Looper.getMainLooper())
    private var binding: SpatialAudioTrackExtension? = null
    private var closed = false

    override fun buildAudioSink(context: Context, floatOutput: Boolean, playbackParams: Boolean): AudioSink =
        DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(floatOutput)
            .setEnableAudioTrackPlaybackParams(playbackParams)
            .setAudioTrackProvider { config, attributes, sessionId ->
                try {
                    val extension = SpatialAudioTrackExtension()
                    val format = AudioFormat.Builder().setEncoding(config.encoding)
                        .setSampleRate(config.sampleRate).setChannelMask(config.channelConfig).build()
                    val builder = AudioTrack.Builder().setAudioFormat(format)
                        .setAudioAttributes(attributes.audioAttributesV21.audioAttributes)
                        .setSessionId(sessionId).setBufferSizeInBytes(config.bufferSize)
                    extension.spatialAudioTrackExtensionConfig(spatialMode, false, builder)
                    builder.build().also { track -> main.post { bind(extension, track) } }
                } catch (e: Throwable) {
                    // Older PICO firmware can lack the platform SpatialAudioTrack class.
                    if (e !is Exception && e !is LinkageError) throw e
                    main.post { if (!closed) reportFailure(e) }
                    DefaultAudioSink.AudioTrackProvider.DEFAULT.getAudioTrack(config, attributes, sessionId)
                }
            }.build()

    private fun bind(extension: SpatialAudioTrackExtension, track: AudioTrack) {
        if (closed || track.state != AudioTrack.STATE_INITIALIZED) return
        binding?.release()
        binding = extension
        try {
            extension.attachToEntityWithAudioTrack(panel, track)
            Log.i("CinePerch", "Spatial audio attached to video panel: $spatialMode")
        } catch (e: Throwable) {
            if (e !is Exception && e !is LinkageError) throw e
            reportFailure(e)
        }
    }

    private fun reportFailure(e: Throwable) {
        Log.w("CinePerch", "Panel audio unavailable", e)
        unavailable()
    }

    fun close() {
        closed = true
        binding?.release()
        binding = null
    }
}
