package ink.tooru.bicobico.player

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import ink.tooru.bicobico.data.Diagnostics
import ink.tooru.bicobico.data.Metric
import ink.tooru.bicobico.data.Stream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

private val audioHistory = CdnHistory()
private val videoHistory = CdnHistory()

internal class CdnSession(context: Context, stream: Stream, routes: StreamRoutes, preference: Int, session: Long) {
    private val network = runCatching {
        context.getSystemService(ConnectivityManager::class.java)?.activeNetwork?.networkHandle
    }.getOrNull() ?: 0L

    private fun track(urls: List<String>, route: TrackRoutes, audio: Boolean, bitrate: Int, mode: Int, session: Long) =
        CdnTrack(urls,route,audio,bitrate,mode,network,if (audio) audioHistory else videoHistory) { why,from,to,bps,buffer ->
            Diagnostics.measure(Metric.CDN,session,if (audio) 1L else 0L,why.code,from.toLong(),to.toLong(),bps,buffer)
            if (why != RouteReason.SAMPLE)
                Log.i("CinePerch","CDN audio=$audio reason=$why from=$from to=$to bps=$bps bufferedMs=$buffer")
        }

    val video = track(listOf(stream.url) + stream.videoBackup,routes.video,false,stream.bitrate,preference,session)
    // An audio backup at the same index need not correspond to the selected video host.
    val audio = track(listOf(requireNotNull(stream.audio)) + stream.audioBackup,routes.audio,true,stream.audioBitrate,
        if (preference == CDN_ORIGINAL) CDN_ORIGINAL else CDN_AUTO,session)

    fun update(player: ExoPlayer, waiting: Long?) {
        val health = BufferHealth(player.playWhenReady,player.totalBufferedDuration,waiting,player.playbackParameters.speed)
        video.health = health
        audio.health = health
        player.videoFormat?.bitrate?.takeIf { it > 0 }?.let { video.bitrate = it }
        player.audioFormat?.bitrate?.takeIf { it > 0 }?.let { audio.bitrate = it }
    }
}

// Explicit, bounded test of the actual signed video track, including connection latency.
internal suspend fun testCdn(url: String): Long = runInterruptible(Dispatchers.IO) {
    val input = playbackHttp(true).setReadTimeoutMs(2500).setConnectTimeoutMs(2500).createDataSource()
    val start = cdnNow()
    val limit = 1024 * 1024
    val bytes = ByteArray(16384)
    var read = 0
    try {
        input.open(DataSpec.Builder().setUri(url).setLength(limit.toLong()).build())
        while (read < limit && cdnNow()-start < 4000 && !Thread.currentThread().isInterrupted) {
            val n = input.read(bytes,0,minOf(bytes.size,limit-read))
            if (n <= 0) break
            read += n
        }
        read * 8000L / (cdnNow()-start).coerceAtLeast(1)
    } catch (_: IOException) {
        0L
    } finally {
        runCatching { input.close() }
    }
}
