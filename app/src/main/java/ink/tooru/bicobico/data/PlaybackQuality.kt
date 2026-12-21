package ink.tooru.bicobico.data

import android.media.MediaCodecList
import android.media.MediaFormat
import org.json.JSONObject

internal enum class QualityReason(val id: Int, val label: String) {
    API(1,"画质接口异常"), NETWORK(2,"网络异常"), VIP(3,"该画质需要大会员"),
    MISSING(4,"片源未提供该画质"), DEVICE(5,"设备不支持该规格"), DECODE(6,"解码失败"),
    TIMEOUT(7,"播放初始化超时"), PLAYER(8,"播放失败"), RESTRICTED(9,"试看或受保护片源"),
    LOGIN(10,"该画质需要登录"), PARSE(11,"片源解析失败"), IO(12,"未分类 I/O 异常")
}

internal fun qualityEvent(requested: Int, from: Stream?, to: Stream?, reason: QualityReason,
                          user: Profile?, status: Int = 0) {
    Diagnostics.measure(Metric.QUALITY,requested.toLong(),from?.quality?.toLong() ?: 0,
        from?.codecId?.toLong() ?: 0,to?.quality?.toLong() ?: 0,to?.codecId?.toLong() ?: 0,
        reason.id.toLong(),status.toLong(),when (user?.vipActive) { true -> 1L; false -> 0L; null -> -1L })
}

internal fun JSONObject.usableFormats() = !optBoolean("is_drm") && optInt("is_drm") == 0 &&
    !optBoolean("is_preview") && optInt("is_preview") == 0

private fun JSONObject.videos() = optJSONObject("dash")?.optJSONArray("video").objects()
    .filter { it.optInt("id") > 0 && it.mediaUrl().isNotEmpty() }

private fun JSONObject.flag(name: String) = optBoolean(name) || optInt(name) == 1

// Only infer restrictions for absent tracks. A returned stream takes precedence over cached profile data.
internal fun JSONObject.restriction(q: Int, user: Profile?): QualityReason? {
    val format = optJSONArray("support_formats").objects().find { it.optInt("quality") == q } ?: return null
    return when {
        user == null && (format.flag("need_login") || format.flag("need_vip")) -> QualityReason.LOGIN
        user?.vipActive == false && format.flag("need_vip") -> QualityReason.VIP
        else -> null
    }
}

// HDR and Dolby are opt-in formats, not intermediate resolution steps below 8K.
private fun fallbackOrder(requested: Int) =
    listOf(requested,120,116,112,80,74,64,32,16,6).distinct().filter { it <= requested }

internal fun JSONObject.missingQuality(requested: Int, user: Profile?): Int? {
    val available = videos().map { it.optInt("id") }
    val advertised = optJSONArray("support_formats").objects().map { it.optInt("quality") }
    return fallbackOrder(requested).firstOrNull { it in advertised && it !in available && restriction(it,user) == null }
}

private fun JSONObject.videoFps(): Float {
    val rate = str("frameRate").ifBlank { str("frame_rate") }.split('/')
    val fps = (rate.first().toDoubleOrNull() ?: return -1f) / (rate.getOrNull(1)?.toDoubleOrNull() ?: 1.0)
    return fps.toFloat().takeIf { it.isFinite() && it > 0 } ?: -1f
}

private val decoders by lazy {
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filterNot { it.isEncoder }
}

internal fun decoderAcceleration(name: String): String? = try {
    decoders.find { it.name == name }?.let {
        when {
            it.isHardwareAccelerated -> "硬件解码"
            it.isSoftwareOnly -> "软件解码"
            else -> null
        }
    }
} catch (_: RuntimeException) { null }

internal fun deviceSupports(track: JSONObject): Boolean {
    val mime = when (track.optInt("codecid")) {
        7 -> "video/avc"
        12 -> "video/hevc"
        13 -> "video/av01"
        else -> return true
    }
    val width = track.optInt("width")
    val height = track.optInt("height")
    if (width <= 0 || height <= 0) return true
    val fps = track.videoFps()
    val format = MediaFormat.createVideoFormat(mime,width,height)
    if (fps > 0) format.setFloat(MediaFormat.KEY_FRAME_RATE,fps)
    return try {
        decoders.any { decoder ->
            decoder.supportedTypes.any { it.equals(mime,true) } &&
                decoder.getCapabilitiesForType(mime).isFormatSupported(format)
        }
    } catch (_: RuntimeException) { true } // Let the player decide when a vendor cannot report capabilities.
}

internal fun dashChoices(data: JSONObject, requested: Int, extra: JSONObject? = null,
                         supported: (JSONObject) -> Boolean = { true }): List<Stream> {
    val sources = listOfNotNull(data,extra).filter { it.usableFormats() }
    val audio = sources.flatMap { it.optJSONObject("dash")?.optJSONArray("audio").objects() }
        .filter { it.mediaUrl().isNotEmpty() }.maxByOrNull { it.optInt("bandwidth") } ?: return emptyList()
    val videos = sources.flatMap { it.videos() }.filter(supported)
        .distinctBy { it.optInt("id") to it.optInt("codecid") }
    val options = videos.map { it.optInt("id") }.distinct().sortedDescending()
    val floor = options.lastOrNull() ?: return emptyList()
    val order = fallbackOrder(requested).filter { it in options }
        .ifEmpty { listOf(options.firstOrNull { it <= requested } ?: floor) }
    val labels = sources.flatMap { it.optJSONArray("support_formats").objects() }.associate {
        it.optInt("quality") to it.str("new_description").ifBlank { it.str("display_desc") }
    }.filterValues { it.isNotBlank() }
    return order.flatMap { q ->
        videos.filter { it.optInt("id") == q }.sortedBy {
            when (it.optInt("codecid")) { 7 -> 0; 12 -> 1; else -> 2 }
        }.map { track ->
            Stream(track.mediaUrl(),q,options,0,audio.mediaUrl(),track.optInt("width"),track.optInt("height"),
                labels,track.backups(),audio.backups(),codecId = track.optInt("codecid"),
                codecString = track.str("codecs"),bitrate = track.optInt("bandwidth",-1),fps = track.videoFps(),
                audioBitrate = audio.optInt("bandwidth",-1))
        }
    }
}

internal fun playbackFailure(code: Int, cause: Throwable? = null): QualityReason {
    if (generateSequence(cause) { it.cause }.take(12).any {
            it is IndexOutOfBoundsException || it is androidx.media3.common.ParserException
        }) return QualityReason.PARSE
    return when (code) {
        androidx.media3.common.PlaybackException.ERROR_CODE_TIMEOUT -> QualityReason.TIMEOUT
        2000 -> QualityReason.IO
        in 2001..2008 -> QualityReason.NETWORK
        in 3000..3999 -> QualityReason.PARSE
        in 4000..4999 -> QualityReason.DECODE
        else -> QualityReason.PLAYER
    }
}

internal fun isNetworkFailure(code: Int, cause: Throwable?) = when (playbackFailure(code,cause)) {
    QualityReason.NETWORK, QualityReason.TIMEOUT, QualityReason.IO -> true
    else -> false
}

// A URL refresh must not select the next lower rendition or switch codecs.
internal fun refreshedTrack(previous: Stream, choices: List<Stream>): Stream? = choices.firstOrNull {
    it.quality == previous.quality && it.codecId == previous.codecId && it.audio != null
}

internal fun downgradeNotice(previous: Int, current: Int): String? =
    if (current in 1 until previous) "画质已回退至 ${qualityLabel(current)}" else null
