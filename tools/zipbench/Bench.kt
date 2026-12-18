package ink.tooru.bicobico.player

import android.app.ActivityManager
import android.app.Instrumentation
import android.graphics.BitmapFactory
import android.opengl.EGL14.*
import android.opengl.GLES30.*
import android.opengl.GLUtils
import android.os.Bundle
import android.os.PowerManager
import org.json.JSONObject
import java.io.File
import java.nio.ByteOrder
import java.util.concurrent.locks.LockSupport

/** One process per case. No provider fallback, no network, one in-flight sample. */
class Bench : Instrumentation() {
    companion object {
        var mode = ""
        var inferNs = 0L
    }
    private lateinit var args: Bundle
    override fun onCreate(arguments: Bundle) { args=arguments; start() }
    private val result=JSONObject()
    private val pm by lazy { targetContext.getSystemService(PowerManager::class.java)!! }
    private val am by lazy { targetContext.getSystemService(ActivityManager::class.java)!! }
    private var maxThermal=0
    private fun guard() {
        val level=pm.currentThermalStatus
        maxThermal=maxOf(level,maxThermal)
        check(level < PowerManager.THERMAL_STATUS_EMERGENCY) { "thermal emergency $level" }
        check(level < PowerManager.THERMAL_STATUS_CRITICAL) { "thermal pause $level" }
        val memory=ActivityManager.MemoryInfo().also(am::getMemoryInfo)
        check(!memory.lowMemory && memory.availMem > memory.threshold+268435456L) { "memory reserve" }
    }
    override fun onStart() {
        try {
            mode=requireNotNull(args.getString("mode"))
            val p=DepthProfile(args.getString("w")!!.toInt(),args.getString("h")!!.toInt())
            guard()
            val rt=Runtime.getRuntime()
            result.put("heapLimit",rt.maxMemory())
            check(rt.maxMemory()-(rt.totalMemory()-rt.freeMemory()) > p.pixels*38L+65000000L) { "Java heap reserve" }
            val start=System.nanoTime()
            DepthEstimator(targetContext,p).use {
                result.put("load",(System.nanoTime()-start)/1e6)
                guard()
                measure(p,it)
            }
            result.put("ok",true)
        } catch (e: Throwable) {
            result.put("error",(e.javaClass.simpleName+" "+e.message).take(480))
        }
        result.put("thermalMax",maxThermal)
        result.put("paced",maxThermal>=PowerManager.THERMAL_STATUS_SEVERE)
        File("/proc/self/status").useLines { lines ->
            for (line in lines) if (line.startsWith("VmHWM:")) result.put("rssKiB",line.filter { it.isDigit() }.toLong())
        }
        finish(-1,Bundle().apply { putString("stream","\nZIPRESULT $result\n") })
    }
    private fun measure(p: DepthProfile,model: DepthEstimator) {
        val display=eglGetDisplay(EGL_DEFAULT_DISPLAY)
        check(eglInitialize(display,null,0,null,0))
        val cfg=arrayOfNulls<android.opengl.EGLConfig>(1)
        val attr=intArrayOf(EGL_RENDERABLE_TYPE,android.opengl.EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE)
        check(eglChooseConfig(display,attr,0,cfg,0,1,IntArray(1),0))
        val ctx=eglCreateContext(display,cfg[0],EGL_NO_CONTEXT,intArrayOf(EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE),0)
        val surface=eglCreatePbufferSurface(display,cfg[0],intArrayOf(EGL_WIDTH,1,EGL_HEIGHT,1,EGL_NONE),0)
        check(eglMakeCurrent(display,surface,surface,ctx))
        val names=listOf("eth3d_kicker.png","eth3d_pipes.png","meerkat.jpg","summer_room.jpg","waymo_147.png","waymo_9.png","astronaut.png")
        val textures=IntArray(names.size+2)
        glGenTextures(textures.size,textures,0)
        val frames=IntArray(names.size+1)
        glGenFramebuffers(frames.size,frames,0)
        val widths=IntArray(names.size)
        val heights=IntArray(names.size)
        val w=p.width
        val h=p.height
        for (i in textures.indices) {
            glBindTexture(GL_TEXTURE_2D,textures[i])
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR)
            if (i<names.size) {
                val image=targetContext.assets.open(names[i]).use { BitmapFactory.decodeStream(it)!! }
                widths[i]=image.width
                heights[i]=image.height
                GLUtils.texImage2D(GL_TEXTURE_2D,0,image,0)
                image.recycle()
            } else if (i==names.size) glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,w,h,0,GL_RGBA,GL_UNSIGNED_BYTE,null)
            else glTexImage2D(GL_TEXTURE_2D,0,GL_R8,w,h,0,GL_RED,GL_UNSIGNED_BYTE,null)
            if (i<frames.size) {
                glBindFramebuffer(GL_FRAMEBUFFER,frames[i])
                glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,textures[i],0)
                check(glCheckFramebufferStatus(GL_FRAMEBUFFER)==GL_FRAMEBUFFER_COMPLETE)
            }
        }
        val readback=DepthReadback(p)
        val rgba=direct(p.pixels*4)
        val map=direct(p.pixels)
        val longRun=args.getString("hold")=="1"
        val save=args.getString("save")=="1"
        val out=File(targetContext.getExternalFilesDir(null),"maps.bin")
        val raw=if (save) direct(p.pixels*4).order(ByteOrder.LITTLE_ENDIAN) else null
        val times=ArrayList<Double>()
        val infer=ArrayList<Double>()
        val warm=if (p.pixels<=750000) 24 else 4
        var n=if (p.pixels<=460000) 300 else 14
        var start=0L
        out.outputStream().use { stream ->
            var i = -warm
            while (i<n || (longRun && System.nanoTime()-start<60000000000L)) {
                if (i==0) start=System.nanoTime()
                guard()
                if (pm.currentThermalStatus == PowerManager.THERMAL_STATUS_SEVERE) {
                    LockSupport.parkNanos(5_000_000L)
                }
                val k=Math.floorMod(i,names.size)
                val t=System.nanoTime()
                glBindFramebuffer(GL_READ_FRAMEBUFFER,frames[k])
                glBlitFramebuffer(0,0,widths[k],heights[k],0,0,w,h,GL_COLOR_BUFFER_BIT,GL_LINEAR)
                glBindFramebuffer(GL_READ_FRAMEBUFFER,frames.last())
                readback.start()
                while(!readback.poll(rgba)) {
                    check(System.nanoTime()-t<2000000000L)
                    LockSupport.parkNanos(150000)
                }
                model.estimate(rgba,map,0)
                glTexSubImage2D(GL_TEXTURE_2D,0,0,0,w,h,GL_RED,GL_UNSIGNED_BYTE,map)
                glFinish()
                check(glGetError()==GL_NO_ERROR)
                val ms=(System.nanoTime()-t)/1e6
                if (i>=0) {
                    times.add(ms)
                    infer.add(inferNs/1e6)
                    if (i<7) {
                        check(model.values.maxOrNull()!! > model.values.minOrNull()!!) { "flat output" }
                        if (raw!=null) {
                            raw.clear()
                            raw.asFloatBuffer().put(model.values)
                            while (raw.hasRemaining()) stream.channel.write(raw)
                        }
                    }
                    if (i==13 && times.average()<=52) n=300
                }
                i++
            }
        }
        result.put("warm",warm).put("n",times.size)
        result.put("firstQuarter",times.take(times.size/4).average()).put("lastQuarter",times.takeLast(times.size/4).average())
        File(targetContext.getExternalFilesDir(null),"samples.csv").bufferedWriter().use { writer ->
            writer.write("iteration,inferMs,fullMs\n")
            for (i in times.indices) writer.write("${i+1},${infer[i]},${times[i]}\n")
        }
        for ((label,series) in listOf("full" to times,"infer" to infer)) {
            series.sort()
            result.put(label+"Min",series.first()).put(label+"Max",series.last())
                .put(label+"FpsMin",1000/series.last()).put(label+"FpsMax",1000/series.first())
            result.put(label,series.average()).put(label+"50",series[(series.size-1)/2])
                .put(label+"95",series[(series.size*95+99)/100-1]).put(label+"Fps",1000/series.average())
        }
        guard()
        readback.release()
        eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT)
        eglDestroySurface(display,surface)
        eglDestroyContext(display,ctx)
        eglTerminate(display)
    }
}
