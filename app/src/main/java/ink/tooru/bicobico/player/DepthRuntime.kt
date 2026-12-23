package ink.tooru.bicobico.player

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtHardwareDevice
import ai.onnxruntime.OrtSession
import android.content.Context
import android.system.Os
import android.util.Log
import java.io.DataInputStream
import java.io.File
import java.security.MessageDigest

// The static HTP graphs share their large initializers with the dynamic CPU model.
internal fun unpackDepthGraph(base: ByteArray, input: DataInputStream): ByteArray {
    val graph = ByteArray(input.readInt().also { require(it in 1..(base.size*2)) })
    val expected = ByteArray(32).also { input.readFully(it) }
    var at = 0
    while (at < graph.size) {
        val literal = input.readInt()
        val offset = input.readInt()
        val length = input.readInt()
        require(literal >= 0 && length >= 0 && (literal > 0 || length > 0))
        input.readFully(graph,at,literal)
        at += literal
        base.copyInto(graph,at,offset,offset+length)
        at += length
    }
    check(MessageDigest.getInstance("SHA-256").digest(graph).contentEquals(expected))
    return graph
}

internal object DepthRuntime {
    private var registered = false
    @Volatile var unavailable = false
        private set
    fun available(context: Context) = !unavailable &&
        File(context.applicationInfo.nativeLibraryDir,"libQnnHtp.so").isFile

    @Synchronized private fun register(env: OrtEnvironment, dir: String) {
        if (registered) return
        val old = Os.getenv("ADSP_LIBRARY_PATH") ?: "/vendor/lib/rfsa/adsp;/vendor/dsp"
        Os.setenv("ADSP_LIBRARY_PATH","$dir;$old",true)
        env.registerExecutionProviderLibrary("QNN","$dir/libonnxruntime_providers_qnn.so")
        registered = true
    }

    fun session(context: Context, env: OrtEnvironment, profile: DepthProfile): OrtSession =
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(2)
            options.setInterOpNumThreads(1)
            val base = context.assets.open("zipdepth.onnx").use { it.readBytes() }
            val size = "${profile.width}x${profile.height}"
            val model = if (profile.npu) {
                val dir = context.applicationInfo.nativeLibraryDir
                register(env,dir)
                val npu = env.epDevices.first {
                    it.epName.contains("QNN") && it.device.type == OrtHardwareDevice.OrtHardwareDeviceType.NPU
                }
                options.addExecutionProvider(listOf(npu),mapOf(
                    "backend_path" to "$dir/libQnnHtp.so",
                    "enable_htp_fp16_precision" to "1",
                    "htp_performance_mode" to profile.power.option))
                options.addConfigEntry("session.disable_cpu_ep_fallback","1")
                DataInputStream(context.assets.open("zipdepth/$size.bin").buffered()).use { unpackDepthGraph(base,it) }
            } else base
            env.createSession(model,options).also {
                Log.i("CinePerch","ZipDepth ${if (profile.npu) "QNN NPU" else "CPU"} $size")
            }
        }

    fun fallback(profile: DepthProfile, error: Throwable) {
        if (!profile.npu || (error !is Exception && error !is LinkageError) ||
            error is java.util.concurrent.CancellationException) throw error
        unavailable = true
        ink.tooru.bicobico.data.Diagnostics.record(ink.tooru.bicobico.data.AppEvent.DEPTH_CPU)
        Log.w("CinePerch","ZipDepth NPU failed, using CPU 256x256",error)
    }
}
