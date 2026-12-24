package ink.tooru.bicobico.content

import android.util.Log
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import ink.tooru.bicobico.data.Account
import ink.tooru.bicobico.data.Bili
import ink.tooru.bicobico.data.Clip
import ink.tooru.bicobico.data.Stream
import ink.tooru.bicobico.platform.SystemCinema
import ink.tooru.bicobico.player.FocusPlayer
import ink.tooru.bicobico.player.Playback
import ink.tooru.bicobico.player.PlayerSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

internal fun canTransfer(live: Boolean, stereo: Boolean, specialFormat: Boolean) =
    !live && !stereo && !specialFormat

@Composable
internal fun rememberFocusAction(
    panels: PlayerPanels, session: Playback?, stream: Stream?, clip: Clip,
    account: Account, framing: VideoFraming, layout: PlayerSize, aspect: Float, title: String, notice: (String) -> Unit
): () -> Boolean {
    val context = LocalContext.current
    var opening by remember(session) { mutableStateOf(false) }
    val local by rememberUpdatedState {
        if (!panels.focused) framing.toggleFocus(panels,layout,aspect)
    }
    LaunchedEffect(session,opening) {
        if (!opening || session == null || stream == null) return@LaunchedEffect
        val revision = account.revision
        var resume = false
        try {
            val success = try {
                // The external app needs one muxed, seekable stream. Never pass a DASH video-only track.
                val mp4 = if (stream.audio == null && stream.length > 0) stream else withTimeoutOrNull(6500L) {
                    Bili.playback(clip,stream.quality,account,progressive = true).tracks.firstOrNull()
                }
                if (mp4 == null || account.revision != revision || panels.locked || session.error != null) false
                else SystemCinema.open(context,mp4,title) {
                    resume = session.continuePlaying
                    session.requestPlaying(false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("CinePerch","System playback unavailable: ${e.javaClass.simpleName}")
                false
            }
            if (success) {
                notice("已交给 PICO 播放，返回后可从原进度继续")
            } else if (account.revision == revision) {
                if (resume) session.requestPlaying(true)
                local()
                notice("系统播放器无法读取此片源，已切换至应用内聚焦")
            }
        } finally {
            opening = false
        }
    }
    return {
        when {
            opening || panels.locked -> false
            panels.focused || CinemaSettings.player == FocusPlayer.INTERNAL -> {
                framing.toggleFocus(panels,layout,aspect)
                true
            }
            session == null || !session.ready || stream == null ||
                !canTransfer(clip.live,session.stereo,session.format.render) || !SystemCinema.available(context) -> {
                local()
                notice("此播放模式或设备暂不支持系统接管，已在应用内聚焦")
                true
            }
            else -> {
                opening = true
                notice("正在打开 PICO 系统播放器…")
                true
            }
        }
    }
}
