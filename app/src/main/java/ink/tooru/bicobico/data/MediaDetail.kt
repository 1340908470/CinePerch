package ink.tooru.bicobico.data

// Validate on collection and again when reading the journal. Never persist raw exception text.
private val codecPattern = Regex("""(?i)(?:hev1|hvc1|avc1|avc3|av01|dvhe|dvh1|vp09)(?:\.[a-z0-9]{1,12}){0,12}""")
private val decoderPattern = Regex("""(?i)(?:c2|omx|androidx|ffmpeg)[a-z0-9_.-]{1,95}""")
private val hostPattern = Regex("""(?:[a-z0-9][a-z0-9-]{0,62}\.)+(?:bilivideo\.(?:com|cn)|bilibili\.com|akamaized\.net)""")
private val causePattern = Regex("""[A-Za-z][A-Za-z0-9_$]{0,79}""")
private val messages = listOf("Source error","Renderer error","Unexpected runtime error","Timeout",
    "Connection reset","Connection refused","Broken pipe","Read timed out","Failed to connect",
    "Error parsing HEVC config","Error parsing AVC config","Unrecognized input format",
    "Decoder init failed","Codec exception","Cleartext HTTP traffic not permitted")
private val bounds = Regex("""(?:length=\d+; index=-?\d+|Index -?\d+ out of bounds for length \d+|Response code: \d{3})""")

internal data class MediaDetail(
    val session: Long, val event: String, val codec: Int = 0, val codecString: String? = null,
    val bitrate: Int = -1, val fps: Float = -1f, val bitDepth: Int = -1, val decoder: String? = null,
    val audio: Int = -1, val route: Int = -1, val host: String? = null, val httpStatus: Int = -1,
    val stage: String = "", val chain: String = "", val message: String = ""
) {
    fun csv() = listOf(session,event,codec,codecString?.takeIf { it.length <= 96 && codecPattern.matches(it) }.orEmpty(),
        bitrate,fps.takeIf { it.isFinite() && it > 0 } ?: -1f,bitDepth,decoder?.takeIf(decoderPattern::matches).orEmpty(),
        audio,route,host?.lowercase()?.takeIf { it.length <= 128 && hostPattern.matches(it) }.orEmpty(),
        httpStatus,stage,chain,message).joinToString(",")

    fun failed(error: Throwable, failureStage: String): MediaDetail {
        val causes = generateSequence(error) { it.cause }.take(12).toList()
        val names = causes.map { it.javaClass.simpleName.takeIf(causePattern::matches) ?: "Unknown" }
        val safe = causes.asReversed().firstNotNullOfOrNull { cause ->
            val text = cause.message?.takeIf { it.length <= 1024 } ?: return@firstNotNullOfOrNull null
            text.takeIf { it.length <= 96 && bounds.matches(it) } ?: messages.firstOrNull { text.startsWith(it,true) }
        }
        return copy(stage = failureStage,chain = names.joinToString(">").take(480).trimEnd('>'),
            message = safe.orEmpty().replace(' ','_'))
    }

    companion object {
        const val HEADER = "sessionStartMs,event,codec,codecString,bitrate,fps,bitDepth,decoderName,audio,routeIndex,cdnHost,httpStatus,failureStage,causeChain,errorMessage"
        fun parse(raw: String): MediaDetail? {
            val p = raw.split(',')
            if (raw.length > 980 || p.size != 15 || p[1] !in listOf("selected","format","decoder","request","failure") ||
                p[12] !in listOf("","open","read","parse","decoderInit","decode","timeout","io","startup","playback") ||
                p[13].isNotEmpty() && p[13].split('>').any { !causePattern.matches(it) }) return null
            val message = p[14].replace('_',' ')
            if (message.isNotEmpty() && message !in messages && !bounds.matches(message)) return null
            return try {
                MediaDetail(p[0].toLong(),p[1],p[2].toInt(),p[3],p[4].toInt(),p[5].toFloat(),p[6].toInt(),
                    p[7],p[8].toInt(),p[9].toInt(),p[10],p[11].toInt(),p[12],p[13],p[14]).takeIf { it.csv() == raw }
            } catch (_: NumberFormatException) { null }
        }
    }
}
