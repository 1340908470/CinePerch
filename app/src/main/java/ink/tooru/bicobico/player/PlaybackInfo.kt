package ink.tooru.bicobico.player

import androidx.media3.common.Format
import ink.tooru.bicobico.data.*
import java.util.Locale
import kotlin.math.roundToInt

internal data class PlaybackStats(
    val engine: String, val state: String, val position: Long, val duration: Long, val speed: Float,
    val volume: Float, val audioMode: String, val firstFrameMs: Long = -1,
    val bufferedMs: Long? = null, val rendered: Int? = null, val dropped: Int? = null,
    val width: Int = 0, val height: Int = 0, val video: Format? = null, val audio: Format? = null,
    val videoDecoder: String? = null, val audioDecoder: String? = null,
    val videoLine: RouteStats? = null, val audioLine: RouteStats? = null,
    val bufferCount: Long? = null, val bufferMs: Long? = null
)

internal data class InfoSection(val title: String, val rows: List<Pair<String,String>>)

// The UI and clipboard use the same allowlist. Never serialize Stream, Format or media URLs.
internal fun List<InfoSection>.clipboardText() = joinToString("\n\n") { section ->
    "【${section.title}】\n" + section.rows.joinToString("\n") { (label,value) -> "$label　$value" }
}

private fun decimal(value: Number) = String.format(Locale.ROOT,"%.2f",value.toDouble()).trimEnd('0').trimEnd('.')
private fun bitrate(bits: Int) = if (bits >= 1_000_000) "${decimal(bits/1e6)} Mbps" else "${decimal(bits/1e3)} kbps"

internal fun playbackInfo(clip: Clip, title: String, requested: Int, stream: Stream?, stats: PlaybackStats?,
                          acceleration: String?): List<InfoSection> = buildList {
    fun section(name: String, fields: MutableList<Pair<String,String>>.() -> Unit) {
        val rows = buildList(fields)
        if (rows.isNotEmpty()) add(InfoSection(name,rows))
    }
    fun quality(q: Int) = if (clip.live) stream?.labels?.get(q) ?: liveQualityLabel(q) else qualityLabel(q)
    val video = stats?.video
    val audio = stats?.audio
    section("当前播放") {
        add("播放状态" to (stats?.state ?: "等待片源"))
        stream?.let { add("实际画质" to quality(it.quality)) }
        add("偏好画质" to quality(requested))
        stats?.let {
            add("播放引擎" to it.engine)
            if (!clip.live) {
                val total = if (it.duration > 0) " / " + timeLabel(it.duration/1000) else ""
                add("播放进度" to timeLabel(it.position/1000) + total)
                add("播放倍速" to "${decimal(it.speed)}×")
            }
            add("音量" to "${(it.volume*100).roundToInt()}%")
        }
    }
    section("视频轨道") {
        val width = stats?.width?.takeIf { it > 0 } ?: video?.width?.takeIf { it > 0 } ?: stream?.width ?: 0
        val height = stats?.height?.takeIf { it > 0 } ?: video?.height?.takeIf { it > 0 } ?: stream?.height ?: 0
        if (width > 0 && height > 0) add("分辨率" to "$width × $height")
        val mime = video?.sampleMimeType
        val codec = when (mime) {
            "video/avc" -> "AVC / H.264"
            "video/hevc" -> "HEVC / H.265"
            "video/av01" -> "AV1"
            null -> when (stream?.codecId) { 7 -> "AVC / H.264"; 12 -> "HEVC / H.265"; 13 -> "AV1"; else -> null }
            else -> mime.removePrefix("video/")
        }
        codec?.let { add("视频编码" to it) }
        (video?.codecs ?: stream?.codecString)?.takeIf { it.isNotBlank() }?.let { add("编码规格" to it) }
        (video?.frameRate?.takeIf { it > 0 } ?: stream?.fps)?.takeIf { it.isFinite() && it > 0 }
            ?.let { add("帧率" to "${decimal(it)} fps") }
        (video?.bitrate?.takeIf { it > 0 } ?: stream?.bitrate)?.takeIf { it > 0 }?.let { add("视频码率" to bitrate(it)) }
        video?.colorInfo?.lumaBitdepth?.takeIf { it > 0 }?.let { add("色深" to "$it bit") }
        acceleration?.let { add("解码方式" to it) }
        stats?.videoDecoder?.let { add("视频解码器" to it) }
    }
    section("音频轨道") {
        stats?.let { add("音频模式" to it.audioMode) }
        audio?.sampleMimeType?.let { add("音频编码" to if (it == "audio/mp4a-latm") "AAC" else it.removePrefix("audio/").uppercase(Locale.ROOT)) }
        audio?.codecs?.let { add("音频规格" to it) }
        audio?.sampleRate?.takeIf { it > 0 }?.let { add("采样率" to "${decimal(it/1000.0)} kHz") }
        audio?.channelCount?.takeIf { it > 0 }?.let { add("声道数" to it.toString()) }
        audio?.bitrate?.takeIf { it > 0 }?.let { add("音频码率" to bitrate(it)) }
        stats?.audioDecoder?.let { add("音频解码器" to it) }
    }
    section("网络与缓冲") {
        fun route(label: String, line: RouteStats?) {
            if (line == null) return
            add("${label}线路" to line.line)
            add("${label}下载速度" to if (line.bps < 0) "暂无采样" else "${decimal(line.bps / 8e6)} MB/s")
            add("${label}换线" to if (line.switches == 0) "0 次" else "${line.switches} 次 · ${line.reason.label}")
        }
        route("视频",stats?.videoLine)
        route("音频",stats?.audioLine)
        stats?.bufferCount?.let { add("缓冲次数" to "$it 次") }
        stats?.bufferMs?.let { add("累计缓冲" to "${decimal(it/1000.0)} 秒") }
    }
    section("播放性能") {
        stats?.firstFrameMs?.takeIf { it >= 0 }?.let { add("首帧耗时" to "$it ms") }
        stats?.bufferedMs?.takeIf { it >= 0 }?.let { add("已缓冲" to "${decimal(it/1000.0)} 秒") }
        stats?.rendered?.let { add("已渲染" to "$it 帧") }
        stats?.dropped?.let { add("掉帧" to "$it 帧") }
    }
    section("媒体信息") {
        if (title.isNotBlank()) add("标题" to title)
        if (clip.live) add("直播间" to clip.room.toString())
        else {
            if (clip.bvid.isNotBlank()) add("BV 号" to clip.bvid)
            if (clip.cid > 0) add("CID" to clip.cid.toString())
            if (clip.episode > 0) add("剧集 ID" to clip.episode.toString())
        }
        if (stream != null) add("片源" to when {
            stream.audio != null -> "DASH 分轨"
            clip.live -> "直播流"
            else -> "普通片源"
        })
    }
}
