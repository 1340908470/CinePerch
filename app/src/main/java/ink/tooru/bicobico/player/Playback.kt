package ink.tooru.bicobico.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Format
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.DecoderReuseEvaluation
import ink.tooru.bicobico.data.MediaDetail
import ink.tooru.bicobico.data.playbackFailure
import ink.tooru.bicobico.data.QualityReason
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import android.net.Uri
import java.io.IOException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.SortAsUIElementComponent
import com.pico.spatial.core.ecs.VideoComponent
import com.pico.spatial.core.ecs.VideoPlayerComponent
import com.pico.spatial.core.ecs.resource.VideoMaterial
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.SurfaceRenderTexture
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.video.CypressMediaPlayer
import com.pico.spatial.core.ecs.video.CypressMediaPlayerErrorCode
import com.pico.spatial.core.ecs.video.CypressMediaPlayerCallback
import com.pico.spatial.core.ecs.video.VideoDimensionMode
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.layout.depth
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import ink.tooru.bicobico.data.Bili
import ink.tooru.bicobico.data.AppEvent
import ink.tooru.bicobico.data.Diagnostics
import ink.tooru.bicobico.data.Metric
import ink.tooru.bicobico.data.PlaybackMetrics
import ink.tooru.bicobico.data.Stream
import kotlinx.coroutines.delay

internal fun playbackHttp(dash: Boolean, live: Boolean = false) = DefaultHttpDataSource.Factory()
    .setUserAgent(if (dash) Bili.WEB_UA else Bili.UA)
    .setConnectTimeoutMs(3500)
    .setDefaultRequestProperties(if (live) mapOf("Referer" to "https://live.bilibili.com/") else
        mapOf("Referer" to "https://www.bilibili.com/", "Origin" to "https://www.bilibili.com"))

internal fun mediaFailure(error: IOException): Long {
    if (error is HttpDataSource.InvalidResponseCodeException) return error.responseCode.toLong()
    return when (error.cause ?: error) {
        is java.net.UnknownHostException -> -2
        is javax.net.ssl.SSLException -> -3
        is java.io.InterruptedIOException -> -4
        else -> -5
    }
}

/** Retry only CDN alternatives supplied for this exact track. Preserve byte offsets on seeks. */
private class TrackSource(private val factory: HttpDataSource.Factory, private val session: Long,
                          private val track: CdnTrack) : androidx.media3.datasource.BaseDataSource(true) {
    private class Connection(val http: HttpDataSource, override val index: Int, override val length: Long,
                             override val total: Long, val buffer: ByteArray, val buffered: Int) : RangeInput {
        var offset = 0
        override fun read(out: ByteArray, offset: Int, length: Int): Int {
            if (this.offset >= buffered) return http.read(out,offset,length)
            val n = minOf(length,buffered-this.offset)
            buffer.copyInto(out,offset,this.offset,this.offset+n)
            this.offset += n
            return n
        }
        override fun close() = http.close()
    }
    private var reader: CdnReader? = null
    private val current get() = reader?.active as? Connection
    override fun getUri() = current?.http?.uri
    override fun getResponseHeaders() = current?.http?.responseHeaders ?: emptyMap()
    private var lastOpen: MediaDetail? = null

    private fun detail(index: Int, http: HttpDataSource, status: Int = http.responseCode) =
        MediaDetail(session,"request",audio = if (track.audio) 1 else 0,route = index,
            host = http.uri?.host ?: track.hosts[index],httpStatus = status)

    private fun record(index: Int, http: HttpDataSource, error: IOException, reading: Boolean) {
        if (Thread.currentThread().isInterrupted) return
        val status = (error as? HttpDataSource.InvalidResponseCodeException)?.responseCode ?: http.responseCode
        Diagnostics.media(detail(index,http,status).failed(error,if (reading) "read" else "open"))
        Diagnostics.record(AppEvent.SOURCE_ERROR)
        Diagnostics.measure(Metric.TRACK,session,if (track.audio) 1L else 0L,index.toLong(),
            if (reading) 1L else 0L,mediaFailure(error))
        track.penalize(index)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val input = requireNotNull(reader)
        val size = try {
            input.read(buffer,offset,length)
        } catch (e: IOException) {
            val c = input.active as Connection
            record(c.index,c.http,e,true)
            track.routes.failed(c.index,track.urls.size)
            throw e
        }
        if (size > 0) bytesTransferred(size)
        return size
    }

    private fun connect(spec: DataSpec, index: Int): Connection {
        val http = factory.createDataSource()
        try {
            val request = spec.withUri(Uri.parse(track.urls[index]))
            val size = http.open(if (request.position == 0L && request.length < 0)
                request.withAdditionalHeaders(mapOf("Range" to "bytes=0-")) else request)
            val header = http.responseHeaders.entries.firstOrNull { it.key.equals("Content-Range",true) }?.value?.firstOrNull()
            val total = rangeTotal(http.responseCode,header,spec.position,size)
            if (http.responseCode == 206 && header != null && total < 0)
                throw IOException("Invalid DASH range")
            val prefix = ByteArray(16384)
            // Don't award the initial race to a line that just trickles the first few bytes.
            val start = cdnNow()
            var n = 0
            while (size != 0L && n < 8192 && cdnNow()-start < 250) {
                val bytes = http.read(prefix,n,prefix.size-n)
                if (bytes <= 0) {
                    if (n == 0 && size > 0) throw java.io.EOFException()
                    break
                }
                n += bytes
            }
            return Connection(http,index,size,total,prefix,n)
        } catch (e: Exception) {
            if (e is IOException) record(index,http,e,false)
            runCatching { http.close() }
            throw e
        }
    }

    private fun report(c: Connection) {
        val request = detail(c.index,c.http)
        if (request != lastOpen) Diagnostics.media(request)
        lastOpen = request
    }

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val start = cdnNow()
        val c = track.routes.open(track.urls.size,order = track.order()) { connect(dataSpec,it) }
        reader = CdnReader(track,c,dataSpec.position,
            open = { index,from -> connect(dataSpec.subrange(from-dataSpec.position),index) },
            switched = { report(it as Connection) })
        track.opened(c.index,RouteReason.OPEN,cdnNow()-start)
        report(c)
        Log.i("CinePerch","Track audio=${track.audio} route=${c.index} firstBytesMs=${cdnNow()-start}")
        transferStarted(dataSpec)
        return c.length
    }

    override fun close() {
        val input = reader ?: return
        reader = null
        try { input.close() } finally { transferEnded() }
    }
}

internal const val SEEK_NOTICE_MS = 10_000L
private const val QUICK_SEEK_MS = 1_000L

internal class SeekChange(val origin: Long, val destination: Long, val committedAt: Long, val shortGesture: Boolean)

internal class SeekFeedback(private val now: () -> Long = { System.nanoTime() / 1_000_000L }) {
    var previewMs by mutableStateOf<Long?>(null)
    var change by mutableStateOf<SeekChange?>(null)
        private set

    fun displayedMs(position: Long) = previewMs ?: position
    fun committed(origin: Long?, destination: Long, gestureMs: Long = 0L) {
        if (origin == null) {
            change = null
            return
        }
        if (origin == destination) return
        val end = now()
        val previous = change
        val short = gestureMs in 0L..QUICK_SEEK_MS
        // Measure the idle gap between release and the next press. A long
        // scrub stands alone, even when the next press follows immediately.
        val start = if (short && previous?.shortGesture == true &&
            end - gestureMs - previous.committedAt in 0L until QUICK_SEEK_MS
        ) previous.origin else origin
        change = if (start == destination) null else SeekChange(start,destination,end,short)
    }
    fun remainingMs(expected: SeekChange) = (SEEK_NOTICE_MS - (now() - expected.committedAt)).coerceAtLeast(0L)
    fun dismiss(expected: SeekChange) {
        if (change === expected) change = null
    }
    fun undoTarget(expected: SeekChange) =
        expected.origin.takeIf { change === expected && previewMs == null && remainingMs(expected) > 0L }
}

/** One session owns one video entity. Layout changes only resize the mesh. */
internal class Playback(private val context: Context, val live: Boolean, val fallback: Boolean,
                        stereo: Boolean = false, private var autoplay: Boolean = true,
                        val audioMode: AudioMode = AudioMode.OFF, val format: VideoFormat = VideoFormat(),
                        viewState: MutableState<ViewAngle> = mutableStateOf(ViewAngle()),
                        private val routes: StreamRoutes = StreamRoutes(), private val cdnPreference: Int = CDN_AUTO) {
    private var cdn: CdnSession? = null
    var waitingSince by mutableStateOf<Long?>(null)
        private set
    private fun buffering(active: Boolean) {
        metrics.buffering(active)
        if (cdn != null) waitingSince = if (active) waitingSince ?: cdnNow() else null
    }
    var stereo by mutableStateOf(stereo)
        private set
    var projectionFailed = false
        private set
    private var screenAspect = 16f / 9f
    var angle by viewState
        private set
    fun look(next: ViewAngle) {
        angle = next
        renderer?.view(next,screenAspect,stageFormat.takeIf { immersive })
    }
    var immersive by mutableStateOf(false)
        private set

    var stageFormat by mutableStateOf(format)
        private set

    fun changeStageFormat(next: VideoFormat) {
        if (!immersive || !next.vr || closed) return
        stageFormat = next
        renderer?.view(angle,screenAspect,next)
    }

    fun stageTexture(): SurfaceRenderTexture {
        check(!closed && format.vr)
        return requireNotNull(output?.texture)
    }
    fun setStageVisible(visible: Boolean) {
        if (closed || visible == immersive) return
        immersive = visible
        entity?.enabled = !visible
        renderer?.view(angle,screenAspect,stageFormat.takeIf { visible })
        if (visible) visibility(true)
    }

    val displayAspect get() = format.aspect(aspect)
    private var panelAudio: PanelAudio? = null
    val playRequested get() = autoplay
    private inner class Output(val stereo: Boolean, val material: VideoMaterial) {
        var texture: SurfaceRenderTexture? = null
        var surface: Surface? = null
        var renderer: StereoRenderer? = null

        fun close() {
            fun release() {
                surface?.release()
                texture?.close()
            }
            renderer?.close { handler.post { release() } } ?: release()
            material.close()
        }
    }
    private var output: Output? = null
    private var pending: Output? = null
    @Volatile private var renderer: StereoRenderer? = null
    var depthReady by mutableStateOf(false)
    private val handler = Handler(Looper.getMainLooper())
    private var closed = false
    private var native: CypressMediaPlayer? = null
    private var pendingNativeSeekUntil = 0L
    private var source: RangeSource? = null
    private var exo: ExoPlayer? = null
    private var videoDecoder: String? = null
    private var audioDecoder: String? = null
    private var entity: Entity? = null
    private var mesh: MeshResource? = null
    private val binding = PanelBinding()
    private val dimmer = PanelBrightness()
    private var brightness = 1f
    var dimmerFallback by mutableStateOf(false)
        private set

    fun setPanelBrightness(value: Float) {
        brightness = value
        if (closed || format.vr) return
        val parent = entity ?: return
        val surface = mesh ?: return
        dimmerFallback = !dimmer.update(parent,surface,panelOpacity(value,stereo))
    }

    var curveUnavailable by mutableStateOf(false)
        private set
    private var foreground = true
    var surfaceGeneration by mutableIntStateOf(0)
        private set
    private var resumeOnStart = false
    private val inputPause = InputPause()
    var locked = false
    var pauseOnInput by mutableStateOf(true)
    val continuePlaying get() = playing || inputPause.active || resumeOnStart
    var ready by mutableStateOf(false)
    var playing by mutableStateOf(false)
    /** A native Cypress pause can be caused by a transient surface or decoder stall. */
    var recovering by mutableStateOf(false)
        private set
    var ended by mutableStateOf(false)
    var errorCause: Throwable? = null
        private set
    var errorCode = 0
        private set
    var error by mutableStateOf<String?>(null)
    var duration by mutableLongStateOf(0)
    var position by mutableLongStateOf(0)
    val seekFeedback = SeekFeedback()
    var previewMs by seekFeedback::previewMs
    var onUserSeek: ((Long) -> Unit)? = null
    var nextSkipMs: Long? = null
    var aspect by mutableFloatStateOf(16f / 9f)
    var speed by mutableFloatStateOf(1f)
    var muted by mutableStateOf(false)
    var volume by mutableFloatStateOf(1f)
    private var stereoPrefs = StereoOptions()
    private val metrics = PlaybackMetrics(if (stereo) 2 else if (fallback) 1 else 0,live)
    internal fun stereoOptions(tuning: StereoTuning, reverse: Boolean, edgeBlur: Float, edgeFeather: Float, brightness: Float, performance: Boolean) {
        stereoPrefs = stereoPrefs.copy(tuning=tuning,reverse=reverse,edgeBlur=edgeBlur,edgeFeather=edgeFeather,
            brightness=brightness,performance=performance)
        renderer?.configure(stereoPrefs)
        pending?.renderer?.configure(stereoPrefs)
    }
    val engine get() = if (format.render) format.projection.label + " · " + format.packing.label else if (stereo) { if (depthReady) "实时 3D · ZipDepth Base" else "正在计算深度…" } else if (fallback) "兼容播放" else "PICO 原生"

    private fun videoMaterial(stereo: Boolean) = if (stereo) VideoMaterial(BlendingMode.TRANSPARENT, VideoDimensionMode.SIDE_BY_SIDE,
            MaterialCullingMode.BACK, Color4.TRANSPARENT)
        else if (format.split) VideoMaterial(BlendingMode.OPAQUE, VideoDimensionMode.SIDE_BY_SIDE, MaterialCullingMode.BACK)
        else VideoMaterial(BlendingMode.OPAQUE, VideoDimensionMode.MONO, MaterialCullingMode.BACK)

    // Keep Media3, the audio panel, timeline and its buffered samples alive across flat/3D switches.
    fun switchOutput(stream: Stream, enabled: Boolean): Boolean {
        if (closed || !ready || error != null || exo == null || format.render || ended) return false
        pending?.close()
        pending = null
        if (enabled == stereo) return true
        return try {
            prepareOutput(stream,position,enabled)
            true
        } catch (e: Exception) {
            Log.w("CinePerch","Rebuilding video output: ${e.javaClass.simpleName}")
            false
        }
    }

    private fun prepareOutput(stream: Stream, start: Long, enabled: Boolean) {
        val next = Output(enabled,videoMaterial(enabled))
        pending = next
        val started = android.os.SystemClock.elapsedRealtime()
        fun bind(input: Surface) {
            if (closed || pending !== next) return
            val previous = output
            val player = exo
            val obj = requireNotNull(entity)
            if (previous != null) obj.components.set(VideoComponent(requireNotNull(mesh),next.material))
            renderer = next.renderer
            output = next
            pending = null
            stereo = enabled
            if (previous != null) setPanelBrightness(brightness)
            depthReady = false
            try {
                if (player == null) openCompatibility(stream,start,input)
                else {
                    renderer?.playbackRate = player.playbackParameters.speed
                    renderer?.paused = !player.playWhenReady
                    player.setVideoSurface(input)
                    if (!player.playWhenReady && !live) player.seekTo(player.currentPosition)
                    Log.i("CinePerch","Reused Media3 stereo=$enabled outputMs=${android.os.SystemClock.elapsedRealtime()-started} bufferedMs=${player.totalBufferedDuration}")
                }
            } finally {
                previous?.close()
            }
        }
        fun failed() {
            if (closed || (pending !== next && output !== next)) return
            projectionFailed = format.render
            fail(if (format.render) "视频投影初始化失败" else "视频输出初始化失败")
        }
        val texture = if (format.vr) {
            val eyes = if (format.split) 2 else 1
            val ratio = 2 // Both VR projections use the entire sphere for posture adjustment.
            val stacked = format.packing == Packing.TB
            val sourceHeight = stream.height / if (stacked) 2 else 1
            val h = sourceHeight.coerceIn(810,minOf(1920,4096/(eyes*ratio)))
            SurfaceRenderTexture(eyes * ratio * h,h)
        } else if (enabled || format.render) {
            val ratio = displayAspect.coerceIn(.3f,3f)
            val height = minOf(1280, (1440 / ratio).toInt())
            SurfaceRenderTexture((if (enabled || format.split) 2 else 1) * (height * ratio).toInt(),height)
        } else if (stream.width > 0 && stream.height > 0)
            SurfaceRenderTexture(stream.width,stream.height) else SurfaceRenderTexture()
        next.texture = texture
        texture.toGlobal()
        next.material.bindSurfaceRenderTexture(texture)
        val surface = requireNotNull(texture.acquireSurface())
        next.surface = surface
        if (output == null) requireNotNull(entity).components.set(VideoComponent(requireNotNull(mesh),next.material))
        if (enabled || format.render) {
            next.renderer = StereoRenderer(context,surface,format = format,sessionStart = metrics.start,
                ready = { input -> handler.post {
                    try { bind(input) } catch (e: Exception) {
                        Log.w("CinePerch","Video output bind failed: ${e.javaClass.simpleName}")
                        failed()
                    }
                } },
                firstDepth = { handler.post { if (!closed && output === next) depthReady = true } },
                error = { handler.post { failed() } })
            requireNotNull(next.renderer).apply {
                configure(stereoPrefs)
                if (format.render) view(angle,screenAspect,stageFormat.takeIf { immersive })
                start()
            }
        } else bind(surface)
    }

    fun attach(stream: Stream, start: Long, requested: PanelGeometry): Entity {
        metrics.begin(stream)
        Diagnostics.media(MediaDetail(metrics.start,"selected",stream.codecId,stream.codecString,
            stream.bitrate,stream.fps,host = Uri.parse(stream.url).host))
        val url = stream.url
        val obj = Entity()
        entity = obj
        // SpatialView initialization and the first resize effect can arrive in either order.
        val (panel,actual) = createPanel(requested)
        binding.applied(actual,-1)
        curveUnavailable = actual.arc != requested.arc
        mesh = panel
        obj.components.set(SortAsUIElementComponent(distanceBias = -0.002f))
        setPanelBrightness(brightness)
        Log.i("CinePerch", "Preparing $engine, live=$live quality=${stream.quality} codec=${stream.codecId} options=${stream.options} dash=${stream.audio != null}")
        Diagnostics.record(when {
            !fallback -> AppEvent.PLAYER_NATIVE
            stereo -> AppEvent.PLAYER_3D
            else -> AppEvent.PLAYER_COMPAT
        })
        if (fallback) {
            prepareOutput(stream,start,stereo)
        } else {
            val mat = videoMaterial(false)
            output = Output(false,mat)
            val p = CypressMediaPlayer()
            native = p
            obj.components.set(VideoPlayerComponent(p, panel, mat))
            p.registerCypressMediaPlayerCallback(object : CypressMediaPlayerCallback {
                fun dispatch(block: () -> Unit) { handler.post { if (!closed) block() } }
                override fun onPrepared() = dispatch {
                    metrics.ready()
                    ready = true
                    duration = p.getDuration().coerceAtLeast(0)
                    if (!live && start in 1 until duration) {
                        seekNative(p,start)
                    }
                    p.setVolume(if (muted) 0f else volume)
                    if (speed != 1f && !p.setPlaybackSpeed(speed)) speed = 1f
                    if (autoplay && !inputPause.active) { if (foreground) p.play() else resumeOnStart = true }
                }
                override fun onStarted() = dispatch {
                    Log.i("CinePerch","Cypress started")
                    Diagnostics.record(AppEvent.PLAYER_READY)
                    playing = true; recovering = false; ended = false; error = null
                }
                override fun onPaused() = dispatch {
                    playing = false
                    Log.w("CinePerch","Cypress paused autoplay=$autoplay foreground=$foreground inputPause=${inputPause.active}")
                    if (autoplay && foreground && !inputPause.active && !closed) {
                        recovering = true
                        handler.postDelayed({
                            if (!closed && autoplay && foreground && !inputPause.active && !playing) {
                                Log.i("CinePerch","Cypress pause recovery")
                                native?.resume()
                            }
                        },220L)
                        handler.postDelayed({
                            if (!closed && autoplay && foreground && !inputPause.active && !playing) {
                                Log.i("CinePerch","Cypress pause recovery fallback")
                                native?.play()
                            }
                        },700L)
                        handler.postDelayed({ if (!closed && !playing) recovering = false },1200L)
                    } else recovering = false
                }
                override fun onStopped() = dispatch {
                    playing = false
                    recovering = false
                    Log.w("CinePerch","Cypress stopped autoplay=$autoplay foreground=$foreground")
                }
                override fun onCompleted() = dispatch {
                    // Cypress may signal completion on a truncated CDN read. Preserve the last
                    // sampled position before getCurrentPosition() jumps to the end.
                    if (!live && duration - position > 2500) {
                        fail("视频流提前中断")
                        return@dispatch
                    }
                    ended = true
                    playing = false
                }
                override fun onVideoSizeChanged(width: Int, height: Int) = dispatch { videoSize(width, height) }
                override fun onSeekToCompleted() = dispatch {
                    pendingNativeSeekUntil = 0L
                    tick()
                }
                override fun onError(error: CypressMediaPlayerErrorCode) = dispatch {
                    fail("PICO 播放失败 · ${error.code}",error.code.toInt())
                }
            })
            val accepted = if (!live && stream.length > 0) {
                val ranges = RangeSource(url, stream.length)
                source = ranges
                p.setDataSource(ranges.open(context), 0L, stream.length)
            } else p.setDataSource(url)
            if (!accepted || !p.prepareAsync()) fail("PICO 无法打开此片源")
        }
        return obj
    }

    private fun openCompatibility(stream: Stream, start: Long, input: Surface) {
        val http = playbackHttp(stream.audio != null,live)
        if (stream.audio != null) http.setReadTimeoutMs(3500)
        val builder = ExoPlayer.Builder(context)
        if (!live) builder.setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(50000,50000,900,2500).build())
        if (audioMode != AudioMode.OFF) {
            val audio = PanelAudio(context,requireNotNull(entity),audioMode) { fail("空间音频不可用") }
            panelAudio = audio
            builder.setRenderersFactory(audio)
        }
        val p = builder.setMediaSourceFactory(DefaultMediaSourceFactory(http)).build()
        exo = p
        p.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format,
                                                   decoderReuseEvaluation: DecoderReuseEvaluation?) {
                val codec = when (format.sampleMimeType) {
                    "video/avc" -> 7
                    "video/hevc" -> 12
                    "video/av01" -> 13
                    else -> 0
                }
                Diagnostics.media(MediaDetail(metrics.start,"format",codec,format.codecs,format.bitrate,
                    format.frameRate,format.colorInfo?.lumaBitdepth ?: -1))
            }
            override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
                                                   initializedTimestampMs: Long, initializationDurationMs: Long) {
                videoDecoder = decoderName
                Diagnostics.media(MediaDetail(metrics.start,"decoder",decoder = decoderName))
            }
            override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
                                                   initializedTimestampMs: Long, initializationDurationMs: Long) {
                audioDecoder = decoderName
            }
        })
        renderer?.playbackRate = speed
        p.setVideoFrameMetadataListener { pts, _, format, _ ->
            renderer?.let { stereoRenderer ->
                stereoRenderer.frameTiming(pts,format.frameRate,format.width,format.height)
                stereoRenderer.sourceTransfer = format.colorInfo?.colorTransfer
            }
        }
        p.setVideoSurface(input)
        p.volume = if (muted) 0f else volume
        p.setPlaybackSpeed(speed)
        p.addListener(object : Player.Listener {
            override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) {
                renderer?.playbackRate = playbackParameters.speed
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                metrics.size(videoSize.width,videoSize.height)
                if (videoSize.width > 0 && videoSize.height > 0) {
                    aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                    Log.i("CinePerch","Decoded video ${videoSize.width}x${videoSize.height}")
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                buffering(state == Player.STATE_BUFFERING && p.playWhenReady)
                if (state == Player.STATE_READY) {
                    metrics.ready()
                    if (!ready) {
                        Diagnostics.record(AppEvent.PLAYER_READY)
                        Log.i("CinePerch","Media3 ready ${p.videoSize.width}x${p.videoSize.height}, audio=${p.audioFormat != null}")
                    }
                    ready = true; tick()
                }
                ended = state == Player.STATE_ENDED
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                buffering(playWhenReady && p.playbackState == Player.STATE_BUFFERING)
                renderer?.paused = !playWhenReady
            }
            override fun onRenderedFirstFrame() { metrics.firstFrame() }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                metrics.playing(isPlaying)
                playing = isPlaying
            }
            override fun onPlayerError(error: PlaybackException) {
                errorCause = error.cause
                fail("兼容播放失败 · ${error.errorCode}",error.errorCode,error)
            }
        })
        val audio = stream.audio
        if (audio != null) {
            val lines = CdnSession(context,stream,routes,cdnPreference,metrics.start)
            cdn = lines
            fun track(line: CdnTrack) = ProgressiveMediaSource.Factory {
                TrackSource(http,metrics.start,line)
            }.setLoadErrorHandlingPolicy(androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(2))
                .createMediaSource(MediaItem.fromUri(line.urls.first()))
            p.setMediaSource(MergingMediaSource(true,track(lines.video),track(lines.audio)))
        } else p.setMediaItem(MediaItem.fromUri(stream.url))
        if (!live && start > 0) p.seekTo(start)
        p.prepare()
        p.playWhenReady = foreground && autoplay && !inputPause.active
        renderer?.paused = !p.playWhenReady
    }

    private fun videoSize(w: Int, h: Int) {
        metrics.size(w,h)
        if (w > 0 && h > 0) aspect = w.toFloat() / h
    }

    private fun createPanel(requested: PanelGeometry): Pair<MeshResource,PanelGeometry> {
        val (w,h,videoAspect,fit,arc) = requested
        screenAspect = w/h
        val source = if (format.vr) screenAspect else videoAspect
        var actual = requested
        fun flatFallback(e: Throwable): MeshResource {
            if (arc == 0) throw e
            actual = requested.copy(arc = 0)
            Log.w("CinePerch","Curved mesh unavailable, using flat video: ${e.javaClass.simpleName}")
            return videoMesh(w,h,source,fit)
        }
        val next = try {
            videoMesh(w,h,source,fit,arc)
        } catch (e: LinkageError) {
            flatFallback(e)
        } catch (e: Exception) {
            flatFallback(e)
        }
        if (format.render) (renderer ?: pending?.renderer)?.view(angle,screenAspect,stageFormat.takeIf { immersive })
        if (stereo) {
            val rect = videoRect(displayAspect,screenAspect,fit)
            stereoPrefs = stereoPrefs.copy(scale = projectionScale(w,rect),visible = rect)
            (renderer ?: pending?.renderer)?.configure(stereoPrefs)
        }
        Log.i("CinePerch","Video fit=$fit source=$videoAspect screen=$screenAspect arc=${actual.arc}")
        return next to actual
    }

    fun applyPanel(requested: PanelGeometry, surface: Int): Boolean {
        if (closed || requested.width <= 0f || requested.height <= 0f) return true
        if (!binding.needsUpdate(requested,surface)) return true
        val obj = entity ?: return false
        val (next,actual) = try { createPanel(requested) } catch (e: Exception) {
            Log.w("CinePerch","Video mesh unavailable: ${e.javaClass.simpleName}")
            return false
        }
        val previous = mesh
        try {
            val nativePanel = obj.components[VideoPlayerComponent::class.java]
            if (nativePanel != null) nativePanel.setMesh(next)
            else requireNotNull(obj.components[VideoComponent::class.java]).setMesh(next)
        } catch (e: Exception) {
            next.close()
            Log.w("CinePerch","Video mesh not applied: ${e.javaClass.simpleName}")
            return false
        }
        mesh = next
        binding.applied(actual,surface)
        curveUnavailable = actual.arc != requested.arc
        setPanelBrightness(brightness)
        previous?.close()
        Log.i("CinePerch","Video mesh applied arc=${actual.arc} surface=$surface")
        return !curveUnavailable
    }

    private fun seekNative(player: CypressMediaPlayer, ms: Long) {
        // A Cypress tick before the asynchronous seek settles can still report 0 or the old
        // position. Do not treat that sample as a new intro or a manual rewind.
        position = ms
        pendingNativeSeekUntil = android.os.SystemClock.elapsedRealtime() + 1500L
        player.seekTo(ms)
    }

    // Called on the player thread only while the information tab is visible.
    fun playbackStats(): PlaybackStats {
        val p = exo?.takeUnless { closed }
        val counters = p?.videoDecoderCounters?.also { it.ensureUpdated() }
        return PlaybackStats(
            engine = if (fallback && !stereo) "Media3 · ExoPlayer" else engine,
            state = when {
                error != null -> "播放失败"
                ended -> "已结束"
                p?.playbackState == Player.STATE_BUFFERING -> "缓冲中"
                playing -> "播放中"
                ready -> "已暂停"
                else -> "加载中"
            },
            position = position, duration = duration, speed = speed, volume = if (muted) 0f else volume,
            audioMode = audioMode.label, firstFrameMs = metrics.firstFrameMs,
            videoLine = cdn?.video?.stats(), audioLine = cdn?.audio?.stats(),
            bufferCount = cdn?.let { metrics.rebufferCount }, bufferMs = cdn?.let { metrics.rebufferMs },
            bufferedMs = p?.totalBufferedDuration, rendered = counters?.renderedOutputBufferCount,
            dropped = counters?.droppedBufferCount, width = p?.videoSize?.width ?: 0, height = p?.videoSize?.height ?: 0,
            video = p?.videoFormat, audio = p?.audioFormat, videoDecoder = videoDecoder, audioDecoder = audioDecoder
        )
    }

    private fun sampleFrames() {
        exo?.videoDecoderCounters?.let {
            it.ensureUpdated()
            metrics.frames(it.renderedOutputBufferCount,it.droppedBufferCount)
        }
    }

    fun tick() {
        if (!closed && error == null) {
            sampleFrames()
            metrics.tick(speed)
            val p = exo
            if (p != null) cdn?.update(p,waitingSince)
            if (ready && waitingSince?.let { cdnNow()-it >= 18_000 } == true)
                fail("线路持续缓冲",PlaybackException.ERROR_CODE_TIMEOUT)
        }
        if (closed || !ready || error != null) return
        if (pendingNativeSeekUntil > android.os.SystemClock.elapsedRealtime()) return
        position = (native?.getCurrentPosition() ?: exo?.currentPosition ?: 0).coerceAtLeast(0)
        duration = (native?.getDuration() ?: exo?.duration ?: 0).coerceAtLeast(0)
    }

    fun stopFailedTrack() {
        if (closed || error == null) return
        exo?.stop()
    }

    fun recordAddressRefresh() {
        Diagnostics.measure(Metric.CDN,metrics.start,0,RouteReason.REFRESH.code,-1,-1,-1,-1)
    }

    fun fail(message: String,code: Int = 0, cause: Throwable? = null) {
        if (closed || error != null) return
        val http = generateSequence(cause) { it.cause }.take(12)
            .filterIsInstance<HttpDataSource.HttpDataSourceException>().firstOrNull()
        val stage = when {
            http?.type == HttpDataSource.HttpDataSourceException.TYPE_OPEN -> "open"
            http?.type == HttpDataSource.HttpDataSourceException.TYPE_READ -> "read"
            code == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> "decoderInit"
            else -> when (playbackFailure(code,cause)) {
                QualityReason.PARSE -> "parse"
                QualityReason.DECODE -> "decode"
                QualityReason.TIMEOUT -> "timeout"
                QualityReason.IO, QualityReason.NETWORK -> "io"
                else -> if (ready) "playback" else "startup"
            }
        }
        val failure = MediaDetail(metrics.start,"failure",stage = stage,host = http?.dataSpec?.uri?.host,
            httpStatus = (http as? HttpDataSource.InvalidResponseCodeException)?.responseCode ?: -1)
        Diagnostics.media(if (cause == null) failure else failure.failed(cause,stage))
        sampleFrames()
        metrics.finish(true,code)
        Diagnostics.record(AppEvent.PLAYER_ERROR)
        Log.w("CinePerch",message)
        errorCode = code
        error = message
        playing = false
    }
    var seekRevision by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    fun seek(ms: Long, user: Boolean = true, origin: Long? = if (user) position else null, gestureMs: Long = 0L) {
        if (locked || live || duration <= 0) return
        val t = ms.coerceIn(0, duration)
        if (user) onUserSeek?.invoke(t)
        if (t < duration) ended = false
        renderer?.invalidateDepth()
        native?.let { seekNative(it,t) }
        exo?.seekTo(t)
        position = t
        seekFeedback.committed(origin,t,gestureMs)
        seekRevision++
    }
    fun inputFocused(field: Any) {
        if (closed || ended || error != null) return
        val wouldPlay = autoplay && (playing || !ready || resumeOnStart || exo?.playWhenReady == true)
        if (!inputPause.acquire(field,wouldPlay)) return
        resumeOnStart = false
        if (ready) pause() else exo?.playWhenReady = false
        Log.i("CinePerch","Player paused for text input")
    }
    fun inputBlurred(field: Any) {
        if (!inputPause.active || closed) return
        // Let a new input, a manual toggle or window disposal take precedence in this frame.
        handler.post {
            if (!inputPause.release(field) || closed || !autoplay || ended || error != null) return@post
            if (!foreground) resumeOnStart = true
            else if (ready) play() else exo?.playWhenReady = true
            Log.i("CinePerch","Text input released, foreground=$foreground")
        }
    }
    private fun pause() { native?.pause(); exo?.pause() }
    private fun play() {
        autoplay = true
        recovering = native != null
        if (ended) { seek(0,origin = null); native?.play() } else native?.resume()
        exo?.play()
    }
    fun toggle() {
        requestPlaying(!playing)
    }
    fun requestPlaying(playNow: Boolean) {
        if (locked || closed) return
        inputPause.cancel()
        resumeOnStart = false
        if (!playNow) {
            autoplay = false
            recovering = false
            pause()
        } else if (!foreground) {
            autoplay = true
            resumeOnStart = true
        } else if (!playing || !autoplay || ended) play()
    }
    fun changeSpeed(next: Float) { if (!locked) restoreHoldSpeed(next) }
    fun restoreHoldSpeed(next: Float) {
        if (native?.setPlaybackSpeed(next) == false) return
        exo?.setPlaybackSpeed(next); speed = next
    }
    fun adjustVolume(next: Float) {
        if (locked) return
        volume = next.coerceIn(0f,1f)
        muted = volume == 0f
        val gain = if (muted) 0f else volume
        native?.setVolume(gain)
        exo?.volume = gain
    }
    fun visibility(active: Boolean) {
        if (closed || active == foreground || (!active && immersive)) return
        foreground = active
        if (active) surfaceGeneration++
        if (!active) {
            resumeOnStart = !inputPause.active && autoplay && (playing || !ready || exo?.playWhenReady == true)
            if (playing) pause()
            exo?.playWhenReady = false
        } else if (resumeOnStart && !inputPause.active) {
            resumeOnStart = false
            if (ready) { native?.play(); exo?.play() } else exo?.playWhenReady = true
        }
    }
    fun close() {
        if (closed) return
        sampleFrames()
        metrics.finish(false)
        closed = true
        // Output release callbacks must still run after the session closes.
        native?.unregisterCypressMediaPlayerCallback()
        source?.close()
        panelAudio?.close()
        exo?.clearVideoSurface(); exo?.release()
        dimmer.close()
        entity?.destroy()
        native?.close()
        pending?.close()
        output?.close()
        mesh?.close()
    }
}

@Composable
internal fun VideoPanel(session: Playback, stream: Stream, start: Long, fit: PictureFit, windowFocused: Boolean,
                        arc: Int) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(session, owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) session.visibility(false)
            if (event == Lifecycle.Event.ON_START) session.visibility(true)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(session,windowFocused,session.playing,session.ready,session.error,session.waitingSince) {
        if ((!session.ready && session.waitingSince == null) || session.error != null) return@LaunchedEffect
        if (session.playing) Log.i("CinePerch","Playback UI windowFocused=$windowFocused")
        do {
            session.tick()
            if (!session.playing && session.waitingSince == null) break
            val interval = if (windowFocused) 240L else 480L
            val untilSkip = session.nextSkipMs?.minus(session.position)?.takeIf { it > 0 }
            delay(if (untilSkip == null) interval else (untilSkip / session.speed).toLong().coerceIn(16L,interval))
        } while (true)
    }
    LaunchedEffect(session, session.ready) {
        if (!session.ready) {
            delay(18000)
            if (!session.ready && session.error == null) session.fail("连接超时",PlaybackException.ERROR_CODE_TIMEOUT)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val converter = LocalPhysicalLengthConverter.current
        // Only inset the centered video mesh. Keep window dimensions and touch targets unchanged.
        val scale = if (session.stereo) .94f else 1f
        val w = converter.dpToLength(maxWidth, LengthUnit.Meters) * scale
        val h = converter.dpToLength(maxHeight, LengthUnit.Meters) * scale
        val visibleWidth = maxWidth.value * videoRect(session.displayAspect,w/h,fit).width
        val depth = (8f + if (session.curveUnavailable) 0f else screenDepth(visibleWidth,arc)).dp
        val requested = PanelGeometry(w,h,session.displayAspect,fit,arc)
        val latest by rememberUpdatedState(requested)
        SpatialView(modifier = Modifier.fillMaxSize().depth(depth), initial = { content, _ ->
            try {
                content.addEntity(session.attach(stream,start,latest))
            } catch (e: Exception) { session.fail("视频初始化失败 · ${e.javaClass.simpleName}",cause = e) }
        })
        val surface = if (session.ready) session.surfaceGeneration else -1
        LaunchedEffect(session,requested,surface) {
            // A restored component may become writable a little after ON_START.
            // One cancellable retry is enough; never rebuild meshes on a timer.
            if (!session.applyPanel(requested,surface) && surface >= 0) {
                delay(300)
                session.applyPanel(requested,surface)
            }
        }
    }
}
