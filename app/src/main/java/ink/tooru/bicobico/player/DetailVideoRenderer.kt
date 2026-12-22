package ink.tooru.bicobico.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream

/** Only the video codec runs ahead. The player's media clock, audio and subtitles are untouched. */
internal fun detailRenderers(factory: RenderersFactory, current: () -> StereoRenderer?) =
    RenderersFactory { handler, video, audio, text, metadata ->
        factory.createRenderers(handler,video,audio,text,metadata).also { renderers ->
            for (i in renderers.indices) if (renderers[i].trackType == C.TRACK_TYPE_VIDEO)
                renderers[i] = DetailVideoRenderer(renderers[i],current)
        }
    }

private class DetailVideoRenderer(delegate: Renderer, private val current: () -> StereoRenderer?) :
    ForwardingRenderer(delegate) {
    private val timeline = DetailTimeline()
    private var offset = 0L

    override fun enable(configuration: RendererConfiguration, formats: Array<Format>, stream: SampleStream,
        positionUs: Long, joining: Boolean, mayRenderStartOfStream: Boolean, startPositionUs: Long,
        offsetUs: Long, mediaPeriodId: MediaSource.MediaPeriodId) {
        offset = offsetUs
        timeline.reset()
        super.enable(configuration,formats,stream,positionUs,joining,mayRenderStartOfStream,
            startPositionUs,offsetUs,mediaPeriodId)
    }

    override fun replaceStream(formats: Array<Format>, stream: SampleStream, startPositionUs: Long,
        offsetUs: Long, mediaPeriodId: MediaSource.MediaPeriodId) {
        offset = offsetUs
        timeline.reset()
        super.replaceStream(formats,stream,startPositionUs,offsetUs,mediaPeriodId)
    }

    override fun resetPosition(positionUs: Long) {
        timeline.reset()
        current()?.resetDetail()
        super.resetPosition(positionUs)
    }

    override fun isReady() = super.isReady() || (super.isEnded() && current()?.drainingDetail == true)

    override fun isEnded() = super.isEnded() && current()?.drainingDetail != true

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        val output = current()
        if (output == null || !output.detailEnabled) {
            timeline.reset()
            super.render(positionUs,elapsedRealtimeUs)
            return
        }
        output.presentAt(positionUs-offset)
        val lead = timeline.advance(positionUs,output.videoFps,state == Renderer.STATE_STARTED)
        super.render(positionUs+lead,elapsedRealtimeUs)
    }
}
