package ink.tooru.bicobico.player

import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class DepthDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun inference() {
        val profiles = mutableListOf(DepthProfile.cpu)
        if (DepthRuntime.available(context)) profiles.addAll(listOf(
            DepthProfile(256,256), DepthProfile(384,384), DepthProfile(576,320),
            DepthProfile(576,320,power=DepthPower.BALANCED), DepthProfile(576,320,power=DepthPower.BURST),
            DepthProfile(672,384), DepthProfile.photo(1f), DepthProfile.photo(1.78f), DepthProfile.photo(.56f)))
        for (p in profiles) {
            val rgba = direct(p.pixels*4)
            repeat(p.pixels) { i ->
                val v = (i%p.width*255/p.width).toByte()
                rgba.put(v).put((i/p.width*255/p.height).toByte()).put(v).put(-1)
            }
            val out = direct(p.pixels)
            DepthEstimator(context,p).use { model ->
                model.estimate(rgba,out,0)
                val t = System.nanoTime()
                repeat(5) { model.estimate(rgba,out,0) }
                Log.i("DepthTest","$p meanMs=${(System.nanoTime()-t)/5e6}")
            }
            assertEquals(p.pixels,out.remaining())
            assertTrue((1 until p.pixels).any { out.get(it) != out.get(0) })
        }
    }

    @Test fun surfacePipeline() {
        val forceCpu = InstrumentationRegistry.getArguments().getString("fallback") == "true"
        if (forceCpu) DepthRuntime.fallback(DepthProfile(512,512),IllegalStateException("test"))
        else assumeTrue(DepthRuntime.available(context))
        val output = ImageReader.newInstance(1024,512,PixelFormat.RGBA_8888,3)
        output.setOnImageAvailableListener({ it.acquireLatestImage()?.close() },Handler(Looper.getMainLooper()))
        val ready = CountDownLatch(1)
        val converted = CountDownLatch(1)
        val closed = CountDownLatch(1)
        var input: Surface? = null
        val failed = CountDownLatch(1)
        val renderer = StereoRenderer(context,output.surface,
            { input = it; ready.countDown() },{ converted.countDown() },{ failed.countDown() })
        try {
            renderer.start()
            assertTrue(ready.await(5,TimeUnit.SECONDS))
            val surface = requireNotNull(input)
            fun frame() {
                renderer.frameTiming(0,30f,1920,1080)
                val canvas = surface.lockCanvas(null)
                canvas.drawColor(0xff907040.toInt())
                surface.unlockCanvasAndPost(canvas)
            }
            frame()
            assertTrue(converted.await(20,TimeUnit.SECONDS))
            assertEquals(!forceCpu,DepthRuntime.available(context))
            repeat(if (forceCpu) 5 else 320) {
                if (it == 50) renderer.playbackRate = 2f
                if (it == 100) renderer.configure(StereoOptions(performance = false))
                if (it == 220) renderer.configure(StereoOptions(performance = true))
                frame()
                Thread.sleep(if (it < 50) 33 else 17)
            }
            assertEquals(!forceCpu,DepthRuntime.available(context))
            assertEquals(1L,failed.count)
        } finally {
            renderer.close { closed.countDown() }
            closed.await(3,TimeUnit.SECONDS)
            output.close()
        }
    }
}
