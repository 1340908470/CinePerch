package ink.tooru.bicobico.player

import android.opengl.GLES30.*
import java.nio.ByteBuffer

/** At most one small readback is in flight. Never wait for a fence on the video thread. */
internal class DepthReadback(private val size: DepthProfile) {
    private var buffer = 0
    private var fence = 0L

    fun start() {
        check(fence == 0L)
        if (buffer == 0) {
            val handles = IntArray(1)
            glGenBuffers(1,handles,0)
            buffer = handles[0]
            glBindBuffer(GL_PIXEL_PACK_BUFFER,buffer)
            glBufferData(GL_PIXEL_PACK_BUFFER,size.pixels*4,null,GL_STREAM_READ)
        } else glBindBuffer(GL_PIXEL_PACK_BUFFER,buffer)
        glReadPixels(0,0,size.width,size.height,GL_RGBA,GL_UNSIGNED_BYTE,0)
        glBindBuffer(GL_PIXEL_PACK_BUFFER,0)
        fence = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE,0)
        check(fence != 0L && glGetError() == GL_NO_ERROR)
        glFlush()
    }

    fun poll(out: ByteBuffer): Boolean {
        when (glClientWaitSync(fence,0,0L)) {
            GL_TIMEOUT_EXPIRED -> return false
            GL_WAIT_FAILED -> error("Depth preview fence failed")
        }
        glDeleteSync(fence)
        fence = 0L
        glBindBuffer(GL_PIXEL_PACK_BUFFER,buffer)
        try {
            val mapped = glMapBufferRange(GL_PIXEL_PACK_BUFFER,0,size.pixels*4,GL_MAP_READ_BIT) as ByteBuffer
            out.clear()
            try { out.put(mapped) } finally { check(glUnmapBuffer(GL_PIXEL_PACK_BUFFER)) }
            out.flip()
        } finally { glBindBuffer(GL_PIXEL_PACK_BUFFER,0) }
        return true
    }

    fun release() {
        if (fence != 0L) glDeleteSync(fence)
        if (buffer != 0) glDeleteBuffers(1,intArrayOf(buffer),0)
    }
}
