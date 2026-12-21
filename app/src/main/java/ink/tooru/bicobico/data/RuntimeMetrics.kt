package ink.tooru.bicobico.data

import android.os.SystemClock
import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Response

// Time until response headers only. Never retain the request, destination or response body.
internal object RequestMetrics : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val start = System.nanoTime()
        val request = chain.request()
        val scope = when {
            request.header("Range") != null -> 2L
            request.url.host in setOf("api.bilibili.com","api.live.bilibili.com","app.bilibili.com") -> 1L
            else -> 0L
        }
        try {
            val response = chain.proceed(request)
            Diagnostics.measure(Metric.HTTP,scope,response.code.toLong(),(System.nanoTime()-start)/1000000)
            return response
        } catch (error: IOException) {
            if (!chain.call().isCanceled()) {
                Diagnostics.record(AppEvent.failure(error))
                Diagnostics.measure(Metric.HTTP,scope,0L,(System.nanoTime()-start)/1000000)
            }
            throw error
        }
    }
}

internal class PlaybackMetrics(private val engine: Long, private val live: Boolean) {
    val start = System.currentTimeMillis()
    private val clock = SystemClock.elapsedRealtime()
    private var last = clock
    private var width = 0
    private var height = 0
    private var quality = 0
    private var readyMs = -1L
    private var buffering = -1L
    private var bufferMs = 0L
    private var count = 0L
    val rebufferCount get() = count
    val rebufferMs get() = bufferMs + if (buffering >= 0) SystemClock.elapsedRealtime()-buffering else 0L
    private var phase = 0L
    private var code = 0L
    private var speed = 1f
    var firstFrameMs = -1L
        private set
    private var playStart = -1L
    private var played = 0L
    private var rendered = -1L
    private var dropped = -1L

    fun firstFrame() {
        if (firstFrameMs >= 0 || phase >= 2) return
        firstFrameMs = SystemClock.elapsedRealtime()-clock
        snapshot()
    }
    fun frames(shown: Int, lost: Int) {
        rendered = shown.toLong()
        dropped = lost.toLong()
    }
    fun playing(active: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (active && playStart < 0) playStart = now
        if (!active && playStart >= 0) {
            played += now-playStart
            playStart = -1
        }
    }

    fun begin(stream: Stream) {
        quality = stream.quality
        size(stream.width,stream.height)
        snapshot()
    }
    fun size(w: Int,h: Int) { if (w>0 && h>0) { width=w; height=h } }
    fun ready() {
        if (readyMs >= 0) return
        readyMs = SystemClock.elapsedRealtime()-clock
        phase = 1
        snapshot()
    }
    fun buffering(active: Boolean) {
        if (engine == 0L || readyMs < 0) return
        if (active && buffering < 0) {
            buffering = SystemClock.elapsedRealtime()
            count++
        } else if (!active && buffering >= 0) {
            bufferMs += SystemClock.elapsedRealtime()-buffering
            buffering = -1
        }
    }
    fun tick(rate: Float) {
        speed = rate
        if (SystemClock.elapsedRealtime()-last >= 30000) snapshot()
    }
    fun finish(failed: Boolean, errorCode: Int = 0) {
        if (phase >= 2) return
        buffering(false)
        playing(false)
        phase = if (failed) 3 else 2
        code = errorCode.toLong()
        snapshot()
    }
    private fun snapshot() {
        last = SystemClock.elapsedRealtime()
        val wait = if (buffering >= 0) last-buffering else 0L
        Diagnostics.measure(Metric.PLAY,start,engine,if (live) 1 else 0,quality.toLong(),
            width.toLong(),height.toLong(),readyMs,if (engine == 0L) -1 else count,
            if (engine == 0L) -1 else bufferMs+wait,phase,code,(speed*100).toLong(),
            firstFrameMs,rendered,dropped,if (engine == 0L) -1L else played + if (playStart >= 0) last-playStart else 0L)
    }
}
