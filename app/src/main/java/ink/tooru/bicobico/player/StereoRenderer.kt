package ink.tooru.bicobico.player

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES
import android.opengl.GLES30.*
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import ink.tooru.bicobico.data.AppEvent
import ink.tooru.bicobico.data.Diagnostics
import ink.tooru.bicobico.data.Metric
import java.util.concurrent.Executors

// Keep the stored R7 strength values. The result is the maximum left/right separation
// in fractions of one eye's width, before border attenuation.
internal fun stereoDisparity(strength: Float, reverse: Boolean): Float {
    val magnitude = when {
        strength <= 0f -> 0f
        strength < .35f -> .004f
        strength < .6f -> .007f
        else -> .010f
    }
    return if (reverse) -magnitude else magnitude
}

// Limit the physical distance between corresponding features as the window grows.
// Cropping enlarges source pixels, so apply the same correction to the visible UV span.
internal fun projectionScale(widthMeters: Float, rect: VideoRect): Float {
    val projectedWidth = widthMeters * rect.width / rect.u
    return if (projectedWidth.isFinite() && projectedWidth > 0f) minOf(1f,.75f/projectedWidth) else 0f
}

internal data class StereoTuning(val disparity: Float = .004f, val depth: Float = 1f, val pop: Float = 0f) {
    // Match the depth curve in the fragment shader. One eye moves at most half the separation.
    fun offset(near: Float): Float {
        val z = near - .5f
        val a = kotlin.math.abs(z)
        val eased = z * (a / (a + .045f)) * 1.09f * (if (z < 0f) .65f else 1f)
        val gain = depth / (1f + maxOf(0f,depth - 1f) * 2f * a)
        return (eased * gain + pop * .25f).coerceIn(-.5f,.5f) * disparity
    }
}

internal data class StereoOptions(val tuning: StereoTuning = StereoTuning(), val reverse: Boolean = false,
                                  val edgeBlur: Float = .5f, val edgeFeather: Float = .5f,
                                  val brightness: Float = 1f, val scale: Float = 1f,
                                  val performance: Boolean = true, val visible: VideoRect = VideoRect(),
                                  val detail: Boolean = false)

/** Decoder -> external OES texture -> two depth-warped views in one PICO video texture.
 * Only a downsampled frame crosses to the CPU. No queued inference when the model is busy.
 */
internal class StereoRenderer(private val context: Context, private val output: Surface,
    private val ready: (Surface) -> Unit, private val firstDepth: () -> Unit,
    private val error: () -> Unit, private val sessionStart: Long = System.currentTimeMillis(),
    private val format: VideoFormat = VideoFormat()) {
    private val stats = if (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) StereoStats() else null
    private val clock = StereoClock()
    private val thread = HandlerThread("StereoGL").apply { start() }
    private val gl = Handler(thread.looper)
    private val worker = Executors.newSingleThreadExecutor()
    private var estimator: DepthEstimator? = null
    private val budget = DepthBudget()
    private val power = context.getSystemService(android.os.PowerManager::class.java)
    private var thermalCheck = 0L
    private var thermalLevel = -1
    private val timings = LongArray(300)
    private var timingCount = 0
    private var timingProfile = DepthProfile.cpu

    private fun flushTimings() {
        val n = timingCount
        if (n == 0) return
        val samples = timings.copyOf(n).apply { sort() }
        val profile = timingProfile
        Diagnostics.measure(Metric.DEPTH,sessionStart,when {
            !profile.npu -> 0L
            profile.power == DepthPower.BALANCED -> 1L
            profile.power == DepthPower.BURST -> 2L
            else -> 3L
        },profile.width.toLong(),profile.height.toLong(),sourceFps.toLong(),n.toLong(),
            samples.first(),samples.sum()/n,samples[(n*95-1)/100],samples.last(),thermalLevel.toLong())
        timingCount = 0
    }
    private var lastDepthSample = -1000L
    private var size = DepthProfile.cpu
    private var preview = direct(if (format.render) 0 else size.pixels*4)
    private var depth = direct(if (format.render) 0 else size.pixels)
    private val plane = StereoPlane()
    private var pair = direct(if (format.render) 0 else size.pixels*2)
    private var projectionLoc = -1
    private var readback = DepthReadback(size)
    private var loading = false
    private val hasNpu = !format.render && DepthRuntime.available(context)
    private val loader = Executors.newSingleThreadExecutor()
    private var pending: DepthEstimator? = null
    @Volatile var playbackRate = 1f
    @Volatile private var sourceFps = 30f
    @Volatile private var aspect = 16f/9f
    private var lastPts = -1L
    private var intervals = 0
    private var duration = 0L

    @Volatile var detailEnabled = false
        private set
    val videoFps get() = sourceFps
    private val stamps = DetailStamps()
    private var detailFrames: DetailFrames? = null
    private var sampledFrame: DetailFrames.Frame? = null
    val drainingDetail get() = detailEnabled && dueUs != Long.MAX_VALUE && !closed &&
        positionUs != Long.MIN_VALUE && dueUs-positionUs <= 300_000
    @Volatile private var positionUs = Long.MIN_VALUE
    @Volatile private var dueUs = Long.MAX_VALUE
    private val scheduled = java.util.concurrent.atomic.AtomicBoolean()

    fun resetDetail() {
        if (detailEnabled) {
            positionUs = Long.MIN_VALUE
            dueUs = Long.MAX_VALUE
            invalidateDepth()
        }
    }

    fun presentAt(pts: Long) {
        positionUs = pts
        if (pts >= dueUs && scheduled.compareAndSet(false,true)) gl.post {
            scheduled.set(false)
            if (!closed && detailEnabled && renderEpoch == epoch) try {
                presentDetail()
            } catch (e: Throwable) { failed(e) }
        }
    }

    fun frameTiming(pts: Long, fps: Float, w: Int, h: Int, releaseNs: Long = 0) {
        if (detailEnabled) stamps.add(releaseNs,pts,epoch)
        if (w > 0 && h > 0) aspect = w.toFloat()/h
        val delta = pts-lastPts
        if (fps > 0f) sourceFps = fps
        else if (lastPts >= 0 && delta in 4000..200000) {
            duration += delta
            if (++intervals == 24) {
                sourceFps = 24_000_000f/duration
                duration = 0
                intervals = 0
            }
        }
        lastPts = pts
    }

    private val framebuffer = IntArray(1)
    private var history = 1
    private var filterLoc = -1
    private var mixLoc = -1
    private var newestResult = 0L
    private var renderEpoch = -1
    private var options = StereoOptions()
    fun configure(next: StereoOptions) {
        gl.post {
            if (!closed && options != next) {
                budget.setPerformance(next.performance)
                if (options.detail != next.detail && !format.render) {
                    invalidateDepth()
                    detailEnabled = next.detail
                    positionUs = Long.MIN_VALUE
                    dueUs = Long.MAX_VALUE
                    detailFrames?.close()
                    detailFrames = null
                }
                if (stats != null && !format.render)
                    Log.i("BiCoBiCo","Stereo projection disparity=${next.tuning.disparity} scale=${next.scale}")
                options = next
                if (converted && (format.render || epoch == renderEpoch)) try {
                    if (detailEnabled) presentDetail(true) else draw()
                } catch (e: Throwable) { failed(e) }
            }
        }
    }
    @Volatile private var epoch = 0
    private var uploadedEpoch = -1
    private var lastFrameAt = 0L
    private var shapeLoc = -1
    private var strengthLoc = -1
    private var softLoc = -1
    private var eyeSizeLoc = -1
    private var visibleLoc = -1
    private var brightnessLoc = -1
    private var transferLoc = -1
    private var appliedTransfer = -1
    @Volatile var sourceTransfer: Int? = null
    private var testLoc = -1
    private var checked = false
    @Volatile var paused = false
    fun invalidateDepth() { epoch++ }
    private var display = EGL_NO_DISPLAY
    private var eglContext = EGL_NO_CONTEXT
    private var window = EGL_NO_SURFACE
    private var decoder: Surface? = null
    private var source: SurfaceTexture? = null
    private val textures = IntArray(5)
    private val transform = FloatArray(16)
    private val quad = direct(32).asFloatBuffer().apply { put(floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f)); rewind() }
    private var program = 0
    private var width = 0
    private var height = 0
    private var previewMode = -1
    private var replayLoc = -1
    private var matrix = -1
    private var busy = false
    private var converted = false
    @Volatile private var closed = false

    fun start() { gl.post {
        try {
            initGl()
            val texture = SurfaceTexture(textures[0])
            source = texture
            texture.setOnFrameAvailableListener({ update(it) },gl)
            val input = Surface(texture)
            decoder = input
            if (!closed) ready(input)
        } catch (e: Throwable) { failed(e) }
    } }

    private fun failed(e: Throwable) {
        Log.w("BiCoBiCo","Stereo failed: ${e.javaClass.simpleName} ${e.message?.take(100)}")
        if (!closed) error()
    }

    private fun initGl() {
        display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
        check(eglInitialize(display,null,0,null,0))
        val configs = arrayOfNulls<EGLConfig>(1)
        val attributes = intArrayOf(EGL_RENDERABLE_TYPE,android.opengl.EGLExt.EGL_OPENGL_ES3_BIT_KHR,EGL_SURFACE_TYPE,EGL_WINDOW_BIT,
            EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE)
        check(eglChooseConfig(display,attributes,0,configs,0,1,IntArray(1),0) && configs[0] != null)
        eglContext = eglCreateContext(display,configs[0],EGL_NO_CONTEXT,intArrayOf(EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE),0)
        window = eglCreateWindowSurface(display,configs[0],output,intArrayOf(EGL_NONE),0)
        check(eglMakeCurrent(display,window,window,eglContext)) { "EGL ${eglGetError()}" }
        val surfaceSize = IntArray(1)
        check(eglQuerySurface(display,window,EGL_WIDTH,surfaceSize,0)); width = surfaceSize[0]
        check(eglQuerySurface(display,window,EGL_HEIGHT,surfaceSize,0)); height = surfaceSize[0]
        check(width >= SIDE && height >= SIDE)
        program = glCreateProgram()
        val status = IntArray(1)
        for ((type, code) in listOf(GL_VERTEX_SHADER to VERTEX, GL_FRAGMENT_SHADER to (if (format.render) FORMAT_FRAGMENT else FRAGMENT))) {
            val shader = glCreateShader(type)
            glShaderSource(shader,code)
            glCompileShader(shader)
            glGetShaderiv(shader,GL_COMPILE_STATUS,status,0)
            check(status[0] != 0) { glGetShaderInfoLog(shader) }
            glAttachShader(program,shader)
            glDeleteShader(shader)
        }
        glLinkProgram(program)
        glGetProgramiv(program,GL_LINK_STATUS,status,0)
        check(status[0] != 0) { glGetProgramInfoLog(program) }
        glUseProgram(program)
        val position = glGetAttribLocation(program,"position")
        glEnableVertexAttribArray(position)
        glVertexAttribPointer(position,2,GL_FLOAT,false,0,quad)
        glUniform1i(glGetUniformLocation(program,"video"),0)
        glUniform1i(glGetUniformLocation(program,"depthMap"),1)
        previewMode = glGetUniformLocation(program,"preview")
        matrix = glGetUniformLocation(program,"matrix")
        shapeLoc = glGetUniformLocation(program,"shape")
        strengthLoc = glGetUniformLocation(program,"strength")
        glUniform1i(glGetUniformLocation(program,"incoming"),2)
        replayLoc = glGetUniformLocation(program,"replay")
        filterLoc = glGetUniformLocation(program,"filterPass")
        mixLoc = glGetUniformLocation(program,"response")
        softLoc = glGetUniformLocation(program,"softEdge")
        eyeSizeLoc = glGetUniformLocation(program,"eyeSize")
        visibleLoc = glGetUniformLocation(program,"visibleUV")
        brightnessLoc = glGetUniformLocation(program,"brightness")
        transferLoc = glGetUniformLocation(program,"hdrTransfer")
        testLoc = glGetUniformLocation(program,"testMode")
        projectionLoc = glGetUniformLocation(program,"projection")
        if (format.render) {
            cameraLoc = glGetUniformLocation(program,"camera")
            layoutLoc = glGetUniformLocation(program,"layoutInfo")
            adjustLoc = glGetUniformLocation(program,"adjustments")
            glGenTextures(1,textures,0)
            glBindTexture(GL_TEXTURE_EXTERNAL_OES,textures[0])
            glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_MIN_FILTER,GL_LINEAR)
            glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_MAG_FILTER,GL_LINEAR)
            return
        }
        // 0 decoder, 1/2 displayed depth ping-pong, 3 latest estimate, 4 isolated preview.
        glGenFramebuffers(1,framebuffer,0)
        glGenTextures(textures.size,textures,0)
        for (i in textures.indices) {
            val target = if (i == 0) GL_TEXTURE_EXTERNAL_OES else GL_TEXTURE_2D
            glActiveTexture(if (i == 0) GL_TEXTURE0 else GL_TEXTURE1)
            glBindTexture(target,textures[i])
            glTexParameteri(target,GL_TEXTURE_MIN_FILTER,GL_LINEAR)
            glTexParameteri(target,GL_TEXTURE_MAG_FILTER,GL_LINEAR)
            glTexParameteri(target,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE)
            glTexParameteri(target,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE)
            if (i == 3) glTexImage2D(target,0,GL_RG8,size.width,size.height,0,GL_RG,GL_UNSIGNED_BYTE,null)
            else if (i != 0) glTexImage2D(target,0,GL_RGBA8,size.width,size.height,0,GL_RGBA,GL_UNSIGNED_BYTE,null)
        }
        glActiveTexture(GL_TEXTURE2)
        glBindTexture(GL_TEXTURE_2D,textures[3])
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D,textures[history])
        neutralDepth()
        check(glGetError() == GL_NO_ERROR)
    }

    private fun offscreen(index: Int) {
        glBindFramebuffer(GL_FRAMEBUFFER,framebuffer[0])
        glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,textures[index],0)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE)
        glViewport(0,0,size.width,size.height)
    }

    private fun neutralDepth() {
        offscreen(history)
        glClearColor(.5f,0f,.5f,0f)
        glClear(GL_COLOR_BUFFER_BIT)
        glBindFramebuffer(GL_FRAMEBUFFER,0)
    }

    private fun advanceDepth(response: Float, maxStep: Float) {
        val next = 3-history
        offscreen(next)
        glUniform1i(filterLoc,1)
        glUniform1i(previewMode,0)
        glUniform2f(mixLoc,response,maxStep)
        glDisable(GL_DITHER)
        glDrawArrays(GL_TRIANGLE_STRIP,0,4)
        glEnable(GL_DITHER)
        glUniform1i(filterLoc,0)
        glBindFramebuffer(GL_FRAMEBUFFER,0)
        history = next
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D,textures[history])
    }

    private fun update(texture: SurfaceTexture) {
        if (closed) return
        try {
            glActiveTexture(GL_TEXTURE0)
            texture.updateTexImage()
            val dataSpace = texture.dataSpace
            val transfer = stereoTransfer(dataSpace,sourceTransfer)
            if (transfer != appliedTransfer) {
                glUniform1i(transferLoc,transfer)
                appliedTransfer = transfer
                Log.i("BiCoBiCo","Stereo color dataspace=$dataSpace source=$sourceTransfer mapping=$transfer")
            }
            texture.getTransformMatrix(transform)
            glUniformMatrix4fv(matrix,1,false,transform,0)
            if (format.render) {
                draw()
                converted = true
                return
            }
            val now = SystemClock.uptimeMillis()
            val frameEpoch = epoch
            if (renderEpoch != frameEpoch) {
                if (renderEpoch >= 0) neutralDepth()
                detailFrames?.reset()
                dueUs = Long.MAX_VALUE
                renderEpoch = frameEpoch
                clock.reset()
                plane.reset()
            }
            lastFrameAt = now
            if (!checked) {
                if (stats != null) checkEyeMapping()
                glUniform2f(eyeSizeLoc,width*.5f,height.toFloat())
                checked = true
            }
            budget.configure(sourceFps*playbackRate,aspect,detailEnabled)
            if (detailEnabled) {
                val stamp = stamps.take(texture.timestamp) ?: return
                if (stamp.epoch != frameEpoch) return
                val frames = detailFrames ?: DetailFrames(width/2,height,VERTEX,
                    glGetAttribLocation(program,"position"),program,framebuffer[0]).also { detailFrames = it }
                if (frames.capture(stamp.pts,previewMode) == null) return
                if (!busy) sample()
                presentDetail()
                return
            }
            if (!busy) sample()
            clock.advance(texture.timestamp,now)
            if (uploadedEpoch == frameEpoch) advanceDepth(clock.mix,clock.maxStep)
            draw()
            stats?.frame(now,clock.gain)
        } catch (e: Throwable) { failed(e) }
    }

    // Render at Media3's unshifted position, including during pauses, buffering and the tail.
    private fun presentDetail(repaint: Boolean = false) {
        val frames = detailFrames ?: return
        val frame = frames.select(positionUs,repaint,paused)
        dueUs = frames.nextUs
        if (frame == null) return
        val now = SystemClock.uptimeMillis()
        val valid = frames.resolve(frame,size,textures[history],
            (3_000_000f/sourceFps).toLong().coerceIn(60_000L,160_000L))
        if (paused && valid) clock.settle() else clock.advance(frame.pts*1000,now)
        replay(frame)
        draw(if (valid) clock.gain else 0f,frames.plane)
        replay(null)
        stats?.frame(now,clock.gain)
    }

    // Cached previews are already SDR. The incoming sampler is idle outside the filter pass.
    private fun replay(frame: DetailFrames.Frame?) {
        glActiveTexture(GL_TEXTURE2)
        glBindTexture(GL_TEXTURE_2D,frame?.color ?: textures[3])
        glUniform1i(replayLoc,if (frame == null) 0 else 1)
        glUniform1i(transferLoc,if (frame == null) appliedTransfer else 0)
    }

    // Keep rendering with the current session while QNN compiles the next static graph.
    private fun sample() {
        if (closed || busy || renderEpoch != epoch) return
        val now = SystemClock.uptimeMillis()
        if (now >= thermalCheck) {
            val wasSuspended = budget.suspended
            val level = power?.currentThermalStatus ?: -1
            if (level != thermalLevel) flushTimings()
            thermalLevel = level
            budget.thermal(level.coerceAtLeast(0),now)
            if (wasSuspended != budget.suspended) Diagnostics.record(
                if (budget.suspended) AppEvent.THERMAL_PAUSE else AppEvent.THERMAL_RESUME)
            thermalCheck = now + 1000
        }
        if (budget.suspended) return
        if (!hasNpu || DepthRuntime.unavailable) budget.fallback()
        val wanted = budget.current
        pending?.let { next ->
            pending = null
            if (next.profile != wanted) worker.execute { next.close() }
            else {
                estimator?.let { old -> worker.execute { old.close() } }
                estimator = next
                if (size.width != wanted.width || size.height != wanted.height) resize(wanted)
                else size = wanted
            }
        }
        if (estimator?.profile != wanted && !loading) {
            loading = true
            loader.execute {
                val next = try { DepthEstimator(context,wanted) }
                catch (e: Throwable) {
                    try { DepthRuntime.fallback(wanted,e) }
                    catch (fatal: Throwable) { failed(fatal); return@execute }
                    null
                }
                if (!gl.post {
                    loading = false
                    if (closed) next?.close()
                    else {
                        pending = next
                        try { sample() } catch (e: Throwable) { failed(e) }
                    }
                }) next?.close()
            }
        }
        if (estimator == null || (!wanted.npu && size.npu)) return
        if (budget.minIntervalMs > 0 && (size.pixels > wanted.pixels ||
            (!paused && now-lastDepthSample < budget.minIntervalMs))) return
        sampledFrame = if (detailEnabled) detailFrames?.sample() ?: return else null
        busy = true
        lastDepthSample = now
        val start = SystemClock.uptimeMillis()
        val sampleEpoch = epoch
        offscreen(4)
        if (sampledFrame != null) replay(sampledFrame)
        glUniform1i(previewMode,1)
        glDrawArrays(GL_TRIANGLE_STRIP,0,4)
        readback.start()
        if (sampledFrame != null) replay(null)
        glBindFramebuffer(GL_FRAMEBUFFER,0)
        stats?.sampled(SystemClock.uptimeMillis()-start)
        gl.post { collectPreview(start,sampleEpoch) }
    }

    private fun resize(next: DepthProfile) {
        detailFrames?.clearDepth()
        readback.release()
        size = next
        readback = DepthReadback(size)
        preview = direct(size.pixels*4)
        depth = direct(size.pixels)
        pair = direct(size.pixels*2)
        glActiveTexture(GL_TEXTURE1)
        for (i in 1..4) {
            glBindTexture(GL_TEXTURE_2D,textures[i])
            glTexImage2D(GL_TEXTURE_2D,0,if (i==3) GL_RG8 else GL_RGBA8,size.width,size.height,
                0,if (i==3) GL_RG else GL_RGBA,GL_UNSIGNED_BYTE,null)
        }
        glBindTexture(GL_TEXTURE_2D,textures[history])
        neutralDepth()
        uploadedEpoch = -1
    }

    private fun collectPreview(start: Long, sampleEpoch: Int) {
        if (closed) return
        try {
            if (!readback.poll(preview)) {
                check(SystemClock.uptimeMillis()-start < 2000) { "Depth preview timed out" }
                gl.postDelayed({ collectPreview(start,sampleEpoch) },1L)
                return
            }
            if (sampleEpoch != epoch) { discardSample(); return }
            val detail = sampledFrame != null
            worker.execute {
                try {
                    requireNotNull(estimator).estimate(preview,depth,sampleEpoch,pair,detail)
                    gl.post { upload(start,sampleEpoch) }
                } catch (e: Throwable) {
                    try { DepthRuntime.fallback(size,e) }
                    catch (fatal: Throwable) { failed(fatal); return@execute }
                    gl.post {
                        busy = false
                        budget.fallback()
                        try { sample() } catch (error: Throwable) { failed(error) }
                    }
                }
            }
        } catch (e: Throwable) { failed(e) }
    }

    private fun discardSample() {
        busy = false
        // If a seek paused on one new frame, there may be no further decoder callback.
        if (detailEnabled && paused && renderEpoch == epoch) {
            try { sample() } catch (e: Throwable) { failed(e) }
        }
    }

    private fun upload(start: Long, sampleEpoch: Int) {
        if (closed) return
        if (sampleEpoch != epoch) { discardSample(); return }
        busy = false
        val now = SystemClock.uptimeMillis()
        uploadedEpoch = sampleEpoch
        newestResult = now
        stats?.uploaded(now-start)
        try {
            plane.update(depth,size.width,size.height,now)
            val anchor = sampledFrame
            if (anchor != null) {
                detailFrames?.upload(anchor,size,pair,plane.value)
            } else {
                glActiveTexture(GL_TEXTURE2)
                glBindTexture(GL_TEXTURE_2D,textures[3])
                glTexSubImage2D(GL_TEXTURE_2D,0,0,0,size.width,size.height,GL_RG,GL_UNSIGNED_BYTE,pair)
            }
            check(glGetError() == GL_NO_ERROR)
            val elapsed = SystemClock.uptimeMillis()-start
            if (size == budget.current && !loading) budget.record(elapsed)
            if (size != timingProfile) flushTimings()
            timingProfile = size
            timings[timingCount++] = elapsed
            if (timingCount == timings.size || !converted) flushTimings()
            clock.received(now)
            // A paused decoder may have no next frame. Only settle its own last sample.
            val sampleTime = lastFrameAt
            if (anchor != null) {
                if (paused) presentDetail(true)
            } else if (paused || lastFrameAt <= start) gl.postDelayed({
                if (!closed && paused && lastFrameAt == sampleTime && newestResult == now && uploadedEpoch == epoch) {
                    try {
                        advanceDepth(1f,1f)
                        clock.settle()
                        draw()
                    } catch (e: Throwable) { failed(e) }
                }
            },220L)
            if (!converted) {
                Log.i("BiCoBiCo","Stereo depth ready ${width}x$height first=${now-start}ms disparity=${options.tuning.disparity}")
                firstDepth()
                converted = true
            }
            if ((pending != null && paused) || anchor != null) sample()
        } catch (e: Throwable) { failed(e) }
    }

    // Synthetic near/far planes pass through the exact same projection as decoded frames.
    // Read before swap, so the calibration pattern is never presented or captured.
    private fun checkEyeMapping() {
        glViewport(0,0,256,64)
        glUniform1i(previewMode,0)
        glUniform1i(testLoc,1)
        glUniform2f(shapeLoc,1f,0f)
        glUniform2f(eyeSizeLoc,128f,64f)
        glUniform2f(visibleLoc,1f,1f)
        glUniform2f(softLoc,0f,.5f)
        val pixels = direct(256*64*4)
        fun value(x: Int,y: Int,c: Int) = pixels.get((y*256+x)*4+c).toInt() and 255
        val levels = listOf(.25f,.45f,.75f).map { setting ->
            val separation = stereoDisparity(setting,false)
            glUniform1f(strengthLoc,separation)
            glDrawArrays(GL_TRIANGLE_STRIP,0,4)
            pixels.rewind()
            glReadPixels(0,0,256,64,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
            for (y in listOf(16,48)) {
                val delta = value(64,y,2)-value(192,y,2)
                val expected = if (y < 32) -separation else separation*.65f
                check(kotlin.math.abs(delta-expected*255*16) <= 1.1f)
                check(kotlin.math.abs(value(64,y,1)-value(192,y,1)) <= 1)
            }
            for (x in 1..126) {
                check(kotlin.math.abs(value(x,32,2)-value(x+128,32,2)) <= 1) { "Screen plane drift" }
            }
            for (x in 1..126) for (y in listOf(16,48)) {
                val sum = value(x,y,0)+value(x+128,y,0)
                check(kotlin.math.abs(sum-(2*x+1)*255f/128f) <= 1.1f) { "Stereo midpoint drift" }
            }
            value(192,16,2)-value(64,16,2)
        }
        check(levels[0] > 0 && levels[0] < levels[1] && levels[1] < levels[2])
        Log.i("BiCoBiCo","Stereo level disparity samples /4080: $levels")
        // The internal SBS seam must feather exactly like the outside edges.
        for (x in listOf(0,127,128,255)) check(value(x,32,3) < 12)
        for (x in listOf(64,192)) {
            check(value(x,0,3) < 12 && value(x,63,3) < 12)
            check(value(x,1,3) == 0 && value(x,4,3) in 75..130 && value(x,32,3) == 255)
        }
        Log.i("BiCoBiCo","SBS alpha edge/mid/center=${value(64,0,3)}/${value(64,2,3)}/${value(64,32,3)}")
        // Changing blur alone must leave the coverage of both eyes unchanged.
        val coverage = IntArray(64) { value(64,it,3) }
        glUniform2f(softLoc,1f,.5f)
        glDrawArrays(GL_TRIANGLE_STRIP,0,4)
        pixels.rewind()
        glReadPixels(0,0,256,64,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
        for (y in coverage.indices) check(value(64,y,3) == coverage[y] && value(192,y,3) == coverage[y])
        // Cropping the center half must move the fade to the new visible boundaries.
        glUniform2f(visibleLoc,.5f,1f)
        glUniform2f(softLoc,1f,1f)
        glDrawArrays(GL_TRIANGLE_STRIP,0,4)
        pixels.rewind()
        glReadPixels(0,0,256,64,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
        for (x in listOf(32,95,160,223)) check(value(x,32,3) == 0)
        check(value(42,32,3) in 100..155 && value(64,32,3) == 255)
        glUniform2f(visibleLoc,1f,1f)
        glUniform2f(softLoc,1f,0f)
        glDrawArrays(GL_TRIANGLE_STRIP,0,4)
        glReadPixels(127,0,2,1,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
        check(value(0,0,3) == 255 && value(1,0,3) == 255)
        glUniform2f(eyeSizeLoc,width*.5f,height.toFloat())
        glUniform1i(testLoc,0)
        Log.i("BiCoBiCo","SBS projection verified: left first, near crossed, far uncrossed, vertical aligned, midpoint stable")
    }

    private var cameraLoc = -1
    private var layoutLoc = -1
    private var adjustLoc = -1
    private var angle = ViewAngle()
    private var screenAspect = 16f/9f

    private var sphereFormat: VideoFormat? = null
    fun view(next: ViewAngle, ratio: Float, stage: VideoFormat?) {
        gl.post {
            if (closed) return@post
            sphereFormat = stage
            angle = next
            screenAspect = ratio
            if (converted) try { draw() } catch (e: Throwable) { failed(e) }
        }
    }

    private fun draw(gain: Float? = null, zero: Float = plane.value) {
        if (format.render) {
            val rad = Math.PI.toFloat()/180f
            val format = sphereFormat ?: this.format
            if (sphereFormat != null) glUniform4f(cameraLoc,angle.heading*rad,angle.elevation*rad,angle.zoom,-1f)
            else glUniform4f(cameraLoc,angle.yaw*rad,angle.pitch*rad,angle.zoom,screenAspect)
            val packing = when (format.packing) {
                Packing.MONO, Packing.YOUTUBE -> 0f
                Packing.TB, Packing.HALF_TB -> 2f
                else -> 1f
            }
            val youtube = format.packing == Packing.YOUTUBE || format.packing == Packing.YOUTUBE_LR
            glUniform3f(adjustLoc,if (angle.effect) 1f else 0f,angle.separation,if (youtube) 1f else 0f)
            glUniform3f(layoutLoc,when (format.projection) {
                Projection.FLAT -> 0f
                Projection.HALF -> 180f*rad
                Projection.FULL -> 360f*rad
            },packing,if (options.reverse) 1f else 0f)
        }
        val confidence = gain ?: if (uploadedEpoch == epoch) clock.gain else 0f
        val tuning = options.tuning
        glUniform2f(shapeLoc,tuning.depth,tuning.pop)
        // The middle component stays enabled during playback. The device test also
        // renders a reference pass without occlusion filling for the same frame.
        glUniform3f(projectionLoc,zero,1f,size.width.toFloat())
        glUniform1f(strengthLoc,tuning.disparity * (if (options.reverse) -1f else 1f) * confidence * options.scale)
        glUniform2f(softLoc,options.edgeBlur,options.edgeFeather)
        glUniform2f(visibleLoc,options.visible.u,options.visible.v)
        glUniform1f(brightnessLoc,options.brightness.coerceIn(.12f,1f))
        glViewport(0,0,width,height)
        glUniform1i(previewMode,0)
        glDrawArrays(GL_TRIANGLE_STRIP,0,4)
        check(glGetError() == GL_NO_ERROR && eglSwapBuffers(display,window))
    }

    fun close(onClosed: () -> Unit) {
        closed = true
        gl.post {
            flushTimings()
            decoder?.release()
            source?.release()
            if (display != EGL_NO_DISPLAY) {
                detailFrames?.close()
                readback.release()
                eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT)
                if (window != EGL_NO_SURFACE) eglDestroySurface(display,window)
                if (eglContext != EGL_NO_CONTEXT) eglDestroyContext(display,eglContext)
                eglReleaseThread()
                eglTerminate(display)
            }
            loader.shutdown()
            worker.execute { pending?.close(); estimator?.close() }
            worker.shutdown()
            onClosed()
            thread.quitSafely()
        }
    }

    private companion object {
        const val VERTEX = """
            attribute vec2 position;
            varying vec2 uv;
            void main() { gl_Position=vec4(position,0.,1.); uv=position*.5+.5; }
        """
        const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision highp float;
            uniform highp samplerExternalOES video;
            uniform highp sampler2D depthMap;
            uniform mat4 matrix;
            uniform bool preview;
            uniform vec2 softEdge; // blur intensity, feather width
            uniform vec2 eyeSize;
            uniform bool testMode;
            uniform float strength;
            uniform vec2 shape;
            uniform vec3 projection; // shared zero, forward projection, depth width
            uniform vec2 visibleUV;
            uniform bool filterPass;
            uniform highp sampler2D incoming;
            uniform bool replay;
            uniform vec2 response;
            float depthAt(vec2 t) {
                vec2 z=texture2D(depthMap,t).rg;
                return z.x+z.y/255.;
            }
            float offsetAt(float nearZ,float plane) {
                float z=nearZ-plane;
                float gain=shape.x/(1.+max(0.,shape.x-1.)*2.*abs(z));
                z*=abs(z)/(abs(z)+.045)*1.09*(z<0. ? .65 : 1.);
                return clamp(z*gain+shape.y*.25,-.5,.5);
            }
            float sharpDepth(float x,float y) {
                vec2 v=texture2D(depthMap,vec2(x,y)).ba;
                return v.x+v.y/255.;
            }
            // Project horizontal depth cells, solving for the nearest covering surface.
            // Coordinates are in depth texels. With width <= 896 and strength <= 2%,
            // half the shift spans at most 8.96 texels on either side.
            vec4 projectRow(vec2 t,float shift,float plane,float fallbackX) {
                float w=projection.z;
                float dx=shift*w;
                float radius=ceil(.5*abs(dx));
                float target=t.x*w;
                float x=floor(target-.5)+.5-radius;
                float a=sharpDepth(x/w,t.y);
                float u=x-offsetAt(a,plane)*dx;
                float best=-1.;
                float source=fallbackX*w;
                float donor=2.;
                vec4 hole=vec4(fallbackX,0.,0.,0.);
                for (int i=0;i<19;i++) {
                    if (float(i)>2.*radius) break;
                    float b=sharpDepth((x+1.)/w,t.y);
                    float v=x+1.-offsetAt(b,plane)*dx;
                    if (abs(b-a)<.10) {
                        if (target>=min(u,v) && target<=max(u,v)) {
                            float f=abs(v-u)<.00001 ? .5 : (target-u)/(v-u);
                            float z=mix(a,b,f);
                            if (z>best) { best=z; source=x+f; }
                        }
                    } else {
                        // Two half-cells at a silhouette. Resolve overlaps by inverse depth.
                        if (target>=u && target<=u+.5 && a>best) {
                            best=a; source=x+target-u;
                        }
                        if (target>=v-.5 && target<=v && b>best) {
                            best=b; source=x+1.+target-v;
                        }
                        // Only the uncovered interval may borrow the farther side's colour.
                        if (target>u+.5 && target<v-.5 && min(a,b)<donor) {
                            donor=min(a,b);
                            float direction=a<b ? -1. : 1.;
                            float distanceInGap=a<b ? target-u-.5 : v-.5-target;
                            hole=vec4((x+(a<b ? 0. : 1.))/w,direction,donor,distanceInGap/w);
                        }
                    }
                    x+=1.; u=v; a=b;
                }
                return best<0. ? hole : vec4(source/w,0.,0.,0.);
            }
            uniform float brightness;
            varying vec2 uv;
            $STEREO_COLOR_GLSL
            vec3 sampleVideo(vec2 q) {
                if (replay) return texture2D(incoming,vec2(q.x,1.-q.y)).rgb;
                return texture2D(video,(matrix*vec4(clamp(q,0.,1.),0.,1.)).xy).rgb;
            }
            // Only uncovered pixels enter here. Follow the background into the image,
            // rejecting other layers. One dark contour texel must not paint the entire gap.
            vec3 fillBackground(vec2 p,vec4 hole,vec3 edgeColor) {
                float spacing=max(2./eyeSize.x,1./projection.z);
                float stepX=hole.y*spacing;
                float x=hole.x+hole.y*min(.5*hole.w,2.*spacing);
                vec3 colors[3];
                vec3 previous=edgeColor;
                float weight=1.;
                for (int i=0;i<3;i++) {
                    // Stop at the first depth break, including thin foreground slivers.
                    float s=x+float(i)*stepX;
                    float d=abs(sharpDepth(s,1.-p.y)-hole.z);
                    weight*=1.-smoothstep(.035,.09,d);
                    previous=mix(previous,sampleVideo(vec2(s,p.y)),weight);
                    colors[i]=previous;
                }
                // Choose one real sample by median luma. Independent RGB medians can
                // produce black from three saturated primaries.
                vec3 luma=vec3(.2126,.7152,.0722);
                float a=dot(colors[0],luma);
                float b=dot(colors[1],luma);
                float c=dot(colors[2],luma);
                if (a>=min(b,c) && a<=max(b,c)) return colors[0];
                return b>=min(a,c) && b<=max(a,c) ? colors[1] : colors[2];
            }
            // Four symmetric taps at a time, with radii specified in eye pixels.
            vec3 ring(vec2 q, vec2 v) {
                vec2 a=v/eyeSize;
                vec2 b=vec2(-v.y,v.x)/eyeSize;
                return sampleVideo(q+a)+sampleVideo(q-a)+sampleVideo(q+b)+sampleVideo(q-b);
            }
            void main() {
                if (filterPass) {
                    // Store fractional precision in green, so slow convergence cannot stall at an 8-bit step.
                    vec4 prev=texture2D(depthMap,uv);
                    vec2 displayed=prev.rb+prev.ga/255.;
                    vec2 delta=(texture2D(incoming,uv).rg-displayed)*response.x;
                    vec2 z=displayed+clamp(delta,-response.y,response.y);
                    vec2 scaled=clamp(z,0.,1.)*255.;
                    vec2 whole=floor(scaled)/255.;
                    vec2 part=fract(scaled);
                    gl_FragColor=vec4(whole.x,part.x,whole.y,part.y);
                    return;
                }
                // glReadPixels starts at the bottom. Flip only the model pass and depth lookup.
                if (preview) {
                    gl_FragColor=vec4(toStereoSdr(sampleVideo(vec2(uv.x,1.-uv.y))),1.);
                    return;
                }
                vec2 p=vec2(fract(uv.x*2.),uv.y);
                vec2 t=vec2(p.x,1.-p.y);
                // Sample once at the same cyclopean coordinate for both eyes.
                // Independent refinement at the projected positions slides the midpoint
                // when a depth edge moves, which looks like a zoom even in a static shot.
                float nearZ=testMode ? (p.y < .45 ? 1. : (p.y > .55 ? 0. : .5)) : depthAt(t);
                // The mesh samples only the central visibleUV fraction in crop mode.
                vec2 border=.5*visibleUV-abs(p-.5);
                vec2 relative=border/visibleUV;
                float edge=min(relative.x,relative.y);
                // Inverse sampling: a foreground feature moves right on the left eye.
                float eye=uv.x<.5 ? -1. : 1.;
                float shift=eye*strength*smoothstep(.01,.09,edge);
                float plane=testMode ? .5 : projection.x;
                vec2 q=p+vec2(offsetAt(nearZ,plane)*shift,0.);
                // Screen-space coverage is independent of depth, eye order and decoder crop.
                float alpha=1.;
                vec2 visibleSize=eyeSize*visibleUV;
                float side=min(visibleSize.x,visibleSize.y);
                vec2 inset=border*eyeSize;
                if (softEdge.y > 0.) {
                    // Keep transparent texels on both sides of the SBS seam even with filtering.
                    float guard=max(2.,.006*side);
                    float band=max(1.,softEdge.y*(.05+.20*softEdge.y)*side);
                    vec2 fade=smoothstep(vec2(guard+.5),vec2(guard+.5+band),inset);
                    alpha=fade.x*fade.y;
                }
                if (testMode) { gl_FragColor=vec4(q,.5+16.*(q.x-p.x),alpha); return; }
                if (alpha==0.) { gl_FragColor=vec4(0.); return; }
                vec3 rgb=sampleVideo(q);
                // Keep the continuously filtered warp as the reference for this eye.
                // A stale silhouette can put even a "covered" projected pixel on the
                // wrong side of a moving edge, before the gap filler ever runs.
                if (projection.y>.5 && abs(shift)>.000001) {
                    vec4 hit=projectRow(t,shift,plane,q.x);
                    vec3 candidate=sampleVideo(vec2(hit.x,p.y));
                    if (hit.y!=0.) candidate=fillBackground(p,hit,candidate);
                    // Reject cross-surface donations in both directions. Fade smoothly
                    // for moderate disagreement; never replace a bright pixel by black.
                    vec3 delta=abs(candidate-rgb);
                    float contrast=max(max(delta.r,delta.g),delta.b);
                    float travel=abs(hit.x-q.x)*eyeSize.x;
                    float trust=(1.-smoothstep(.045,.17,contrast))*(1.-smoothstep(1.5,6.,travel));
                    rgb=mix(rgb,candidate,trust);
                }
                // Independent of alpha: soften detail before the transparent transition.
                float blur=softEdge.x*(1.-smoothstep(.012,.095,min(inset.x,inset.y)/side));
                if (blur > .001) {
                    float radius=blur*.012*side;
                    vec3 filtered=rgb*.16
                        +ring(q,vec2(.25,.07)*radius)*.105
                        +ring(q,vec2(.29,.49)*radius)*.070
                        +ring(q,vec2(.97,-.24)*radius)*.035;
                    rgb=mix(rgb,filtered,smoothstep(0.,.5,blur));
                }
                // Dim the video only. The space behind transparent pixels retains its own brightness.
                gl_FragColor=vec4(toStereoSdr(rgb)*brightness,alpha);
            }
        """
    }
}
