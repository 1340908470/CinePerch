package ink.tooru.bicobico.platform

import android.content.Context
import androidx.media3.datasource.DataSpec
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.mediaFailure
import ink.tooru.bicobico.player.playbackHttp
import java.io.IOException
import kotlinx.coroutines.*
import org.json.JSONObject

// Keep the original video pair at columns 53–54 for compatibility with earlier exports.
private fun unavailable(state: Long) = listOf(-1L,-1L,state) + List(10) { -1L }

internal suspend fun Context.checkDash(account: Account?, clip: Clip?): List<Long> {
    val user = account?.user ?: return unavailable(0)
    if (clip == null) return unavailable(2)
    val quality = getSharedPreferences(viewingPreferences(user.id),0).getInt("resolution",80)
    val data = try {
        account.videoFormats(clip,quality)
    } catch (e: CancellationException) { throw e }
      catch (_: SignedOut) { return unavailable(3) }
      catch (_: Exception) { return unavailable(4) }
    val start = System.nanoTime()
    return dashResults(data,quality) { url ->
        currentCoroutineContext().ensureActive()
        when {
            account.user?.id != user.id -> -8L
            elapsed(start) >= 18000 -> -9L
            else -> readTrack(url)
        }
    }
}

internal suspend fun dashResults(data: JSONObject, quality: Int, sample: suspend (String) -> Long): List<Long> {
    if (data.optBoolean("is_drm") || data.optInt("is_drm") == 1 ||
        data.optBoolean("is_preview") || data.optInt("is_preview") == 1) return unavailable(5)
    val stream = dashStream(data,quality) ?: return unavailable(5)
    val tracks = data.optJSONObject("dash")?.optJSONArray("video").objects()
        .filter { it.optInt("id") == stream.quality && it.mediaUrl().isNotEmpty() }
    val selected = tracks.firstOrNull { it.mediaUrl() == stream.url } ?: return unavailable(5)
    val cache = mutableMapOf<String,Long>()
    suspend fun probe(url: String?): Long {
        if (url == null) return -1
        if (videoUrl(url) == null) return -7
        return cache.getOrPut(url) { sample(url) }
    }
    suspend fun pair(main: String?, backups: List<String>) =
        listOf(probe(main),probe(backups.firstOrNull { videoUrl(it) != null } ?: backups.firstOrNull()))
    val video = pair(stream.url,stream.videoBackup)
    val audio = pair(stream.audio,stream.audioBackup)
    val codecs = listOf(7,12,13).flatMap { code ->
        val track = tracks.firstOrNull { it.optInt("codecid") == code }
        pair(track?.mediaUrl(),track?.backups().orEmpty())
    }
    return video + listOf(1L,stream.quality.toLong(),selected.optLong("codecid",-1)) + audio + codecs
}

private fun readTrack(url: String): Long {
    val source = playbackHttp(dash=true).setReadTimeoutMs(3500).createDataSource()
    return try {
        val spec = DataSpec.Builder().setUri(url).setLength(65536L).build()
        source.open(spec)
        val status = source.responseCode.toLong()
        val buffer = ByteArray(8192)
        var remaining = 65536
        while (remaining > 0) {
            val n = source.read(buffer,0,minOf(remaining,buffer.size))
            if (n <= 0) return -6
            remaining -= n
        }
        status
    } catch (e: IOException) { mediaFailure(e) }
      finally { runCatching { source.close() } }
}
