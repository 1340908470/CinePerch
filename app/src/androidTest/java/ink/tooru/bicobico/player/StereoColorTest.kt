package ink.tooru.bicobico.player

import android.hardware.DataSpace
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.GLES30.*
import androidx.media3.common.C
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class StereoColorTest {
    @Test fun decoderOutputTakesPriority() {
        assertEquals(0,stereoTransfer(DataSpace.DATASPACE_SRGB,C.COLOR_TRANSFER_ST2084))
        assertEquals(0,stereoTransfer(DataSpace.DATASPACE_BT709,C.COLOR_TRANSFER_HLG))
        assertEquals(0,stereoTransfer(0x104,C.COLOR_TRANSFER_ST2084))
        assertEquals(0,stereoTransfer(DataSpace.TRANSFER_UNSPECIFIED,null))
        assertEquals(1,stereoTransfer(DataSpace.TRANSFER_UNSPECIFIED,C.COLOR_TRANSFER_ST2084))
        assertEquals(2,stereoTransfer(DataSpace.TRANSFER_UNSPECIFIED,C.COLOR_TRANSFER_HLG))
        assertEquals(1,stereoTransfer(DataSpace.DATASPACE_BT2020_PQ,null))
        assertEquals(2,stereoTransfer(DataSpace.DATASPACE_BT2020_HLG,null))
    }

    @Test fun renderReferenceColors() {
        val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
        check(eglInitialize(display,null,0,null,0))
        val configs = arrayOfNulls<EGLConfig>(1)
        val attrs = intArrayOf(EGL_RENDERABLE_TYPE,android.opengl.EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_NONE)
        check(eglChooseConfig(display,attrs,0,configs,0,1,IntArray(1),0))
        val ctx = eglCreateContext(display,configs[0],EGL_NO_CONTEXT,intArrayOf(EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE),0)
        val surface = eglCreatePbufferSurface(display,configs[0],intArrayOf(EGL_WIDTH,1,EGL_HEIGHT,1,EGL_NONE),0)
        try {
            check(eglMakeCurrent(display,surface,surface,ctx))
            val program = glCreateProgram()
            val status = IntArray(1)
            fun compile(type: Int, source: String) {
                val shader = glCreateShader(type)
                glShaderSource(shader,source)
                glCompileShader(shader)
                glGetShaderiv(shader,GL_COMPILE_STATUS,status,0)
                check(status[0] != 0) { glGetShaderInfoLog(shader) }
                glAttachShader(program,shader)
                glDeleteShader(shader)
            }
            compile(GL_VERTEX_SHADER,"void main(){gl_Position=vec4(0.,0.,0.,1.);gl_PointSize=1.;}")
            compile(GL_FRAGMENT_SHADER,"precision highp float; uniform vec3 inputRgb;\n" +
                STEREO_COLOR_GLSL + "void main(){gl_FragColor=vec4(toStereoSdr(inputRgb),1.);}")
            glLinkProgram(program)
            glGetProgramiv(program,GL_LINK_STATUS,status,0)
            check(status[0] != 0) { glGetProgramInfoLog(program) }
            glUseProgram(program)
            glDisable(GL_DITHER)
            val pixel = ByteBuffer.allocateDirect(4)
            fun read(mode: Int, r: Float, g: Float = r, b: Float = r): List<Int> {
                glUniform1i(glGetUniformLocation(program,"hdrTransfer"),mode)
                glUniform3f(glGetUniformLocation(program,"inputRgb"),r,g,b)
                glDrawArrays(GL_POINTS,0,1)
                glReadPixels(0,0,1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixel)
                check(glGetError() == GL_NO_ERROR)
                return List(3) { pixel.get(it).toInt() and 255 }
            }
            assertEquals(listOf(51,102,204),read(0,.2f,.4f,.8f))
            for (mode in 1..2) {
                assertEquals(listOf(0,0,0),read(mode,0f))
                // PQ 203 nits and HLG reference white should agree.
                val white = if (mode == 1) .58069f else .75f
                assertTrue(read(mode,white).all { it in 221..228 })
                assertTrue(read(mode,1f).all { it > 245 })
                assertTrue(read(mode,white,0f,0f).let { it[0] > 225 && it[1] == 0 && it[2] == 0 })
            }
            assertTrue(read(1,.50808f).all { it in 182..190 }) // PQ 100 nits
            glDeleteProgram(program)
        } finally {
            eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT)
            eglDestroySurface(display,surface)
            eglDestroyContext(display,ctx)
            eglTerminate(display)
        }
    }
}
