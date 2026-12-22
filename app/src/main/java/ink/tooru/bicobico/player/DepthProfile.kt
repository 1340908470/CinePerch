package ink.tooru.bicobico.player

internal enum class DepthMode(val label: String) {
    BALANCED("均衡"), PERFORMANCE("性能"), DETAIL("精细");

    companion object {
        fun restore(performance: Boolean, detail: Boolean) = when {
            detail -> DETAIL
            performance -> PERFORMANCE
            else -> BALANCED
        }
    }
}

internal enum class DepthPower(val option: String) {
    BALANCED("balanced"), SUSTAINED("sustained_high_performance"), BURST("burst")
}

internal data class DepthProfile(val width: Int, val height: Int, val npu: Boolean = true,
    val power: DepthPower = DepthPower.SUSTAINED) {
    val pixels = width * height
    fun oriented(aspect: Float) = if (aspect < 1f) copy(width=height,height=width) else this

    companion object {
        val cpu = DepthProfile(256,256,false)
        // For a single photo, graph compilation dominates the first estimate.
        fun photo(aspect: Float) = when {
            !wide(aspect) -> DepthProfile(768,768,power=DepthPower.BURST)
            aspect < 1f -> DepthProfile(512,896,power=DepthPower.BURST)
            else -> DepthProfile(896,512,power=DepthPower.BALANCED)
        }
        fun wide(aspect: Float) = aspect >= 1.5f || aspect <= 1f/1.5f
    }
}

/** Start from measured B3110 timings. Feedback includes GL readback and temporal filtering. */
internal class DepthBudget {
    private val square = listOf(DepthProfile(256,256),DepthProfile(320,320),
        DepthProfile(384,384,power=DepthPower.BURST),DepthProfile(448,448,power=DepthPower.BURST),
        DepthProfile(512,512),DepthProfile(768,768))
    private val landscape = listOf(square[0],square[1],DepthProfile(448,256),DepthProfile(576,320),
        DepthProfile(672,384),DepthProfile(896,512))
    private var levels = landscape
    private var aspect = 1.78f
    private var budget = 0f
    private var index = 0
    private var samples = 0
    private val latency = LongArray(30)
    private var heat = 0
    private var coolSince = -1L
    val suspended get() = heat >= 4
    val minIntervalMs get() = when {
        heat >= 3 -> 125L
        heat == 2 -> 50L
        else -> 0L
    }
    private val ceiling get() = when {
        heat >= 3 -> 0
        heat == 2 -> 2
        detail -> 4 // 672×384 or 512² at most
        else -> levels.lastIndex
    }

    // Android thermal levels. Shed load immediately, require 30 s of cooling before recovery.
    fun thermal(status: Int, now: Long) {
        if (status >= heat) coolSince = -1L
        else {
            if (coolSince < 0) coolSince = now
            if (now-coolSince < 30_000L) return
            coolSince = -1L
        }
        if (status == heat) return
        heat = status
        index = minOf(index,ceiling)
        reset()
    }
    private var stable = 0
    private var cooldown = 0
    private var cpuOnly = false
    private var performance = true
    private var detail = false

    fun setPerformance(enabled: Boolean) {
        if (performance == enabled) return
        performance = enabled
        reset()
        cooldown = 0
    }

    val current: DepthProfile get() {
        if (cpuOnly) return DepthProfile.cpu
        val shape = levels[index].oriented(aspect)
        return when {
            !performance || heat >= 2 -> shape.copy(power=DepthPower.BALANCED)
            (shape.width == 256 && shape.height == 448) || shape.width == 576 ->
                shape.copy(power=DepthPower.BURST)
            else -> shape
        }
    }

    fun configure(fps: Float, ratio: Float, detail: Boolean = false) {
        if (detail != this.detail) {
            this.detail = detail
            budget = 0f
        }
        val next = if (DepthProfile.wide(ratio)) landscape else square
        val ms = (if (detail) 2000f else 1000f) / (if (fps > 0 && fps.isFinite()) fps else 30f).coerceIn(1f,240f)
        if (next === levels && (ratio < 1) == (aspect < 1) && kotlin.math.abs(ms-budget) < budget*.06f) return
        levels = next
        aspect = ratio
        budget = ms
        index = levels.indexOfLast { cost(it) <= budget }.coerceIn(0,ceiling)
        reset()
        cooldown = 0
    }

    // Measured full-pipeline P95 in ms, before rotating the profile for portrait inputs.
    private fun cost(p: DepthProfile) = when (p.width) {
        256 -> 18.66f
        320 -> 19f
        384 -> 30.32f
        448 -> if (p.height == 256) { if (aspect < 1f) 24.41f else 26.96f } else 39.72f
        576 -> if (aspect < 1f) 34.53f else 33.22f
        512 -> 48f
        672 -> 56f
        896 -> 81f
        else -> 107f
    }

    fun fallback() { cpuOnly = true }

    fun record(ms: Long) {
        if (cpuOnly || budget == 0f) return
        latency[samples++] = ms
        if (samples < latency.size) return
        // Nearest-rank P95 ignores one isolated GC or scheduling spike.
        latency.sort()
        val p95 = latency[28].toFloat()
        samples = 0
        if (cooldown > 0) cooldown--
        if (p95 > budget && index > 0) {
            index--
            cooldown = 20
            stable = 0
        } else if (index < ceiling && cooldown == 0 &&
            p95 * cost(levels[index+1]) / cost(levels[index]) < budget*.94f) {
            if (++stable >= 4) { index++; stable = 0 }
        } else stable = 0
    }

    private fun reset() { samples = 0; stable = 0 }
}
