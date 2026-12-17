package ink.tooru.bicobico.player

import android.content.Context
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

internal const val SIDE = 256
internal fun direct(bytes: Int): ByteBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())

/** ZipDepth Base produces relative inverse depth. Nearer pixels have higher values. */
internal class DepthEstimator(context: Context) : AutoCloseable {
    private val input = direct(SIDE * SIDE * 3 * 4).asFloatBuffer()
    private val values = FloatArray(SIDE * SIDE)
    private val normalized = FloatArray(values.size)
    private val luma = ByteArray(values.size)
    private val stabilizer = DepthStabilizer()
    private val comparison = if (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0)
        DepthComparison() else null
    private val bins = IntArray(256)
    private val env = OrtEnvironment.getEnvironment()
    private val session = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(2)
        options.setInterOpNumThreads(1)
        context.assets.open("zipdepth.onnx").use { env.createSession(it.readBytes(), options) }
    }
    private val tensor = try {
        OnnxTensor.createTensor(env, input, longArrayOf(1, 3, SIDE.toLong(), SIDE.toLong()))
    } catch (error: Throwable) {
        session.close()
        throw error
    }
    private val feeds = mapOf("pixel_values" to tensor)

    fun estimate(rgba: ByteBuffer, map: ByteBuffer, epoch: Int) {
        packZipDepth(rgba, input, luma)
        session.run(feeds).use { result ->
            val depth = (result[0] as OnnxTensor).floatBuffer
            check(depth.remaining() == values.size)
            depth.get(values)
        }
        normalizeDepth(values,normalized,false,null,bins)
        stabilizer.update(normalized,luma,epoch,map)
        comparison?.record(normalized,luma,epoch,map)
    }
    override fun close() {
        try { tensor.close() } finally { session.close() }
    }
}

// The exported graph normalizes RGB internally. It reads planar NCHW, without alpha.
internal fun packZipDepth(rgba: ByteBuffer, input: FloatBuffer, luma: ByteArray) {
    rgba.rewind()
    val pixels = luma.size
    repeat(pixels) { i ->
        val r = rgba.get().toInt() and 255
        val g = rgba.get().toInt() and 255
        val b = rgba.get().toInt() and 255
        rgba.get()
        luma[i] = ((77*r + 150*g + 29*b) shr 8).toByte()
        input.put(i, r / 255f)
        input.put(i + pixels, g / 255f)
        input.put(i + 2*pixels, b / 255f)
    }
}

internal fun normalizeDepth(values: FloatArray, history: FloatArray, smooth: Boolean, map: ByteBuffer?, bins: IntArray = IntArray(256)) {
    var low = Float.POSITIVE_INFINITY
    var high = Float.NEGATIVE_INFINITY
    for (v in values) if (v.isFinite()) { low = minOf(low,v); high = maxOf(high,v) }
    // A single bright subtitle or dark border must not compress the depth of the entire scene.
    val full = high - low
    if (values.size >= 256 && full.isFinite() && full > 1e-5f) {
        bins.fill(0)
        var count = 0
        for (v in values) if (v.isFinite()) {
            bins[((v-low) / full * 255f).toInt().coerceIn(0,255)]++
            count++
        }
        val trim = count / 40
        var first = 0
        var last = 255
        var n = 0
        while (first < last && n + bins[first] <= trim) n += bins[first++]
        n = 0
        while (last > first && n + bins[last] <= trim) n += bins[last--]
        // Leave a margin so low-contrast areas do not turn into noisy planes.
        if (last-first >= 10) {
            high = low + full * (last+1).coerceAtMost(255) / 255f
            low += full * (first-1).coerceAtLeast(0) / 255f
        }
    }
    val range = high - low
    map?.clear()
    for (i in values.indices) {
        val current = if (range.isFinite() && range > 1e-5f && values[i].isFinite()) ((values[i] - low) / range).coerceIn(0f,1f) else .5f
        val delta = current - history[i]
        val value = when {
            !smooth || range <= 1e-5f -> current
            kotlin.math.abs(delta) < .012f -> history[i]
            else -> history[i] + (delta * .52f).coerceIn(-.22f,.22f)
        }
        history[i] = value
        map?.put((value.coerceIn(0f,1f) * 255f + .5f).toInt().toByte())
    }
    map?.flip()
}
