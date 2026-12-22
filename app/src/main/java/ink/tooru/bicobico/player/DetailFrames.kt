package ink.tooru.bicobico.player

import android.opengl.GLES30.*
import java.nio.ByteBuffer

/** GL-thread ring. All textures use the same top-left origin as the ZipDepth preview.
 * Frame identities survive slot reuse, so a late inference cannot attach to a new picture.
 */
internal class DetailFrames(private val w: Int, private val h: Int, vertex: String,
    position: Int, private val renderer: Int, private val fbo: Int) : AutoCloseable {
    class Frame(val index: Int, val pts: Long, val sequence: Long, val color: Int, val guide: Int) {
        var plane = .5f
    }

    private val frames = arrayOfNulls<Frame>(12)
    private val times = LongArray(frames.size) { Long.MIN_VALUE }
    private val ids = IntArray(frames.size*3+3)
    private val guideWidth = if (w >= h) 224 else 128
    private val guideHeight = if (w >= h) 128 else 224
    private val pending = ArrayDeque<Frame>()
    private var serial = 0L
    private var sampled = -2L
    private var current: Frame? = null
    var latest: Frame? = null
        private set
    val nextUs get() = pending.firstOrNull()?.pts ?: Long.MAX_VALUE
    var plane = .5f
        private set
    private val guide = compile(vertex,GUIDE,position)
    private val flow = compile(vertex,FLOW,position)
    private val merge = compile(vertex,MERGE,position)
    private val cuts = compile(vertex,CUTS,position)
    private val left get() = ids[ids.size-3]
    private val right get() = ids[ids.size-2]
    private val gates get() = ids.last()

    init {
        glGenTextures(ids.size,ids,0)
        allocate(left,guideWidth/2,guideHeight/2)
        allocate(right,guideWidth/2,guideHeight/2)
        allocate(gates,1,1)
        glUseProgram(renderer)
    }

    private fun allocate(id: Int, width: Int, height: Int) {
        glActiveTexture(GL_TEXTURE3)
        glBindTexture(GL_TEXTURE_2D,id)
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE)
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,width,height,0,GL_RGBA,GL_UNSIGNED_BYTE,null)
    }

    private fun target(id: Int, width: Int, height: Int) {
        glBindFramebuffer(GL_FRAMEBUFFER,fbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,id,0)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE)
        glViewport(0,0,width,height)
    }

    fun reset() {
        pending.clear()
        frames.fill(null)
        latest = null
        current = null
        clearDepth()
    }

    fun clearDepth() {
        times.fill(Long.MIN_VALUE)
        sampled = -2
    }

    fun capture(pts: Long, previewLoc: Int): Frame? {
        if (latest?.pts == pts) return null
        // Never overwrite the displayed picture or an unpresented picture under backpressure.
        val slot = (serial % frames.size).toInt()
        val old = frames[slot]
        if (old != null && (old === current || old in pending)) return null
        val f = Frame(slot,pts,serial++,ids[slot*3],ids[slot*3+1])
        if (old == null) {
            allocate(f.color,w,h)
            allocate(f.guide,guideWidth,guideHeight)
        }
        times[slot] = Long.MIN_VALUE
        frames[slot] = f
        latest = f
        pending.addLast(f)
        target(f.color,w,h)
        glUniform1i(previewLoc,1)
        glDrawArrays(GL_TRIANGLE_STRIP,0,4)
        glUniform1i(previewLoc,0)
        target(f.guide,guideWidth,guideHeight)
        glUseProgram(guide)
        bind(guide,"source",3,f.color)
        glUniform2f(glGetUniformLocation(guide,"pixel"),1f/guideWidth,1f/guideHeight)
        glDrawArrays(GL_TRIANGLE_STRIP,0,4)
        restore()
        return f
    }

    fun sample(): Frame? {
        val frame = latest ?: return null
        if (frame.sequence-sampled < 2) return null
        sampled = frame.sequence
        return frame
    }

    fun upload(frame: Frame, size: DepthProfile, pair: ByteBuffer, plane: Float) {
        if (frames[frame.index] !== frame) return
        frame.plane = plane
        val id = ids[frame.index*3+2]
        glActiveTexture(GL_TEXTURE3)
        glBindTexture(GL_TEXTURE_2D,id)
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE)
        glTexImage2D(GL_TEXTURE_2D,0,GL_RG8,size.width,size.height,0,GL_RG,GL_UNSIGNED_BYTE,pair)
        times[frame.index] = frame.pts
    }

    fun select(position: Long, repaint: Boolean, paused: Boolean): Frame? {
        // A paused seek often lands between PTS values. Show its first decoded frame.
        var changed = paused && current == null && pending.isNotEmpty()
        if (changed) current = pending.removeFirst()
        while (pending.isNotEmpty() && nextUs <= position) {
            current = pending.removeFirst()
            changed = true
        }
        return current.takeIf { changed || repaint }
    }

    /** Estimate two target-to-anchor flows. Inverse gathering leaves no forward-splat holes. */
    fun resolve(frame: Frame, size: DepthProfile, output: Int, maxAge: Long): Boolean {
        val br = depthBracket(frame.pts,times,maxAge) ?: return false
        val a = requireNotNull(frames[br.before])
        val b = requireNotNull(frames[br.after])
        plane = a.plane+(b.plane-a.plane)*br.mix
        glDisable(GL_DITHER)
        if (a !== frame) {
            target(gates,1,1)
            glUseProgram(cuts)
            bind(cuts,"picture",3,frame.guide)
            bind(cuts,"past",4,a.guide)
            bind(cuts,"future",5,b.guide)
            glDrawArrays(GL_TRIANGLE_STRIP,0,4)
            match(frame,a,left)
            if (a !== b) match(frame,b,right)
        }
        target(output,size.width,size.height)
        glUseProgram(merge)
        glUniform2f(glGetUniformLocation(merge,"pixel"),1f/guideWidth,1f/guideHeight)
        glUniform1f(glGetUniformLocation(merge,"fraction"),br.mix)
        glUniform1f(glGetUniformLocation(merge,"neutral"),plane)
        glUniform1i(glGetUniformLocation(merge,"exact"),if (a === frame) 1 else 0)
        bind(merge,"past",3,ids[a.index*3+2])
        bind(merge,"future",4,ids[b.index*3+2])
        bind(merge,"leftFlow",5,left)
        bind(merge,"rightFlow",6,if (a === b) left else right)
        bind(merge,"gates",7,gates)
        glDrawArrays(GL_TRIANGLE_STRIP,0,4)
        glEnable(GL_DITHER)
        restore()
        return true
    }

    private fun match(frame: Frame, anchor: Frame, output: Int) {
        target(output,guideWidth/2,guideHeight/2)
        glUseProgram(flow)
        bind(flow,"picture",3,frame.guide)
        bind(flow,"reference",4,anchor.guide)
        glUniform2f(glGetUniformLocation(flow,"pixel"),1f/guideWidth,1f/guideHeight)
        glDrawArrays(GL_TRIANGLE_STRIP,0,4)
    }

    private fun restore() {
        glBindFramebuffer(GL_FRAMEBUFFER,0)
        glUseProgram(renderer)
    }

    private fun bind(program: Int, name: String, unit: Int, id: Int) {
        glActiveTexture(GL_TEXTURE0+unit)
        glBindTexture(GL_TEXTURE_2D,id)
        glUniform1i(glGetUniformLocation(program,name),unit)
    }

    private fun compile(vertex: String, fragment: String, position: Int): Int {
        val program = glCreateProgram()
        val ok = IntArray(1)
        for ((type,code) in listOf(GL_VERTEX_SHADER to vertex, GL_FRAGMENT_SHADER to fragment)) {
            val shader = glCreateShader(type)
            glShaderSource(shader,code)
            glCompileShader(shader)
            glGetShaderiv(shader,GL_COMPILE_STATUS,ok,0)
            check(ok[0] != 0) { glGetShaderInfoLog(shader) }
            glAttachShader(program,shader)
            glDeleteShader(shader)
        }
        glBindAttribLocation(program,position,"position")
        glLinkProgram(program)
        glGetProgramiv(program,GL_LINK_STATUS,ok,0)
        check(ok[0] != 0) { glGetProgramInfoLog(program) }
        return program
    }

    override fun close() {
        glDeleteTextures(ids.size,ids,0)
        for (id in intArrayOf(guide,flow,merge,cuts)) glDeleteProgram(id)
    }
}
