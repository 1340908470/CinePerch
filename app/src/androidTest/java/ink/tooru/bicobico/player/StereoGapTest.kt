package ink.tooru.bicobico.player

import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.GLES30.*
import org.junit.Test

class StereoGapTest {
    @Test fun narrowDarkOutlineIsNotCopiedOverTheGap() {
        val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
        check(eglInitialize(display,null,0,null,0))
        val configs = arrayOfNulls<EGLConfig>(1)
        val attrs = intArrayOf(EGL_RENDERABLE_TYPE,android.opengl.EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE)
        check(eglChooseConfig(display,attrs,0,configs,0,1,IntArray(1),0))
        val ctx = eglCreateContext(display,configs[0],EGL_NO_CONTEXT,intArrayOf(EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE),0)
        val surface = eglCreatePbufferSurface(display,configs[0],intArrayOf(EGL_WIDTH,2048,EGL_HEIGHT,16,EGL_NONE),0)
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

            fun shader(name: String) = StereoRenderer::class.java.getDeclaredField(name).apply {
                isAccessible = true
            }.get(null) as String
            compile(GL_VERTEX_SHADER,shader("VERTEX"))
            // Substitute only the decoder texture with deterministic pixels.
            compile(GL_FRAGMENT_SHADER,shader("FRAGMENT").replace("samplerExternalOES","sampler2D")
                .replace("#extension GL_OES_EGL_image_external : require",""))
            glLinkProgram(program)
            glGetProgramiv(program,GL_LINK_STATUS,status,0)
            check(status[0] != 0) { glGetProgramInfoLog(program) }
            glUseProgram(program)
            glDisable(GL_DITHER)
            val position = glGetAttribLocation(program,"position")
            val quad = direct(32).asFloatBuffer().apply {
                put(floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f)); rewind()
            }
            glEnableVertexAttribArray(position)
            glVertexAttribPointer(position,2,GL_FLOAT,false,0,quad)
            fun loc(key: String) = glGetUniformLocation(program,key)
            glUniform1i(loc("video"),0)
            glUniform1i(loc("depthMap"),1)
            glUniform1i(loc("incoming"),2)
            glUniformMatrix4fv(loc("matrix"),1,false,FloatArray(16){if(it%5==0) 1f else 0f},0)
            glUniform2f(loc("eyeSize"),1024f,16f)
            glUniform2f(loc("visibleUV"),1f,1f)
            glUniform2f(loc("shape"),1f,0f)
            glUniform1f(loc("brightness"),1f)
            val ids = IntArray(2)
            glGenTextures(2,ids,0)
            fun texture(unit: Int, width: Int, smooth: ((Int)->Int)? = null, sample: (Int)->Int) {
                glActiveTexture(GL_TEXTURE0+unit)
                glBindTexture(GL_TEXTURE_2D,ids[unit])
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR)
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR)
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE)
                val values=direct(width*4)
                repeat(width) { x ->
                    val c=sample(x).toByte()
                    values.put(smooth?.invoke(x)?.toByte() ?: c).put(if(unit==0) c else 0).put(c).put(if(unit==0) -1 else 0)
                }
                values.flip()
                glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,width,1,0,GL_RGBA,GL_UNSIGNED_BYTE,values)
            }
            texture(1,256) { if (it<128) 255 else 0 }
            val row=direct(2048*4)
            for (dark in listOf(false,true)) {
                texture(0,1024) { when {
                    it<512 -> 115
                    dark || it in 513..514 -> 0
                    else -> 222
                } }
                for (plane in listOf(.5f,.56f)) for (shift in listOf(0f,.004f,.02f,-.02f)) {
                    glUniform3f(loc("projection"),plane,1f,256f)
                    glUniform1f(loc("strength"),shift)
                    glDrawArrays(GL_TRIANGLE_STRIP,0,4)
                    glReadPixels(0,8,2048,1,GL_RGBA,GL_UNSIGNED_BYTE,row)
                    check(glGetError()==GL_NO_ERROR)
                    val start=if (shift>=0) 1024 else 0
                    fun red(x: Int) = row.get(4*(start+x)).toInt() and 255
                    val black=(470..550).count { red(it)<30 }
                    android.util.Log.i("GapTest","dark=$dark plane=$plane shift=$shift black=$black")
                    check((0..2047).all { row.get(4*it+3).toInt()==-1 })
                    if (!dark) check(black<=3) { "Stretched outline $black px at $shift" }
                    else check(red(540)==0)
                    if (shift==0f && !dark) check(black==2)
                }
            }
            // Compare both eyes at identical settings while the contour moves past
            // an older depth boundary. RG contains the stabilized slope, BA the sharp map.
            val reference=direct(2048*4)
            var comparisons=0
            var corrected=0
            var newBlack=0
            var worst=0
            for (width in listOf(256,448,896)) {
                fun z(i: Int, slope: Float) =
                    (255f*(.5f+(width*.5f-i-.5f)*slope).coerceIn(.04f,.96f)).toInt()
                texture(1,width,{ z(it,.05f*256/width) }) { z(it,.6f) }
                for (offset in -16..16 step 4) {
                    val edge=512+offset
                    texture(0,1024) { x -> when {
                        x in (edge-7)..edge || x in (edge+8)..(edge+18) -> 5
                        x<edge -> 124
                        else -> 222+(x%11)
                    } }
                    for (plane in listOf(.5f,.66f)) for (shift in listOf(.004f,.01f,.02f,-.02f)) {
                        glUniform1f(loc("strength"),shift)
                        fun draw(fill: Float, target: java.nio.ByteBuffer) {
                            glUniform3f(loc("projection"),plane,fill,width.toFloat())
                            glDrawArrays(GL_TRIANGLE_STRIP,0,4)
                            glReadPixels(0,8,2048,1,GL_RGBA,GL_UNSIGNED_BYTE,target)
                            check(glGetError()==GL_NO_ERROR)
                        }
                        draw(0f,reference)
                        draw(1f,row)
                        comparisons++
                        for (i in 0..2047) {
                            val before=reference.get(4*i).toInt() and 255
                            val after=row.get(4*i).toInt() and 255
                            if (before>81 && after<31) newBlack++
                            if (before!=after) corrected++
                            worst=maxOf(worst,kotlin.math.abs(before-after))
                            check(row.get(4*i+3)==reference.get(4*i+3))
                        }
                    }
                }
            }
            android.util.Log.i("GapTest","R3 pairs=$comparisons changed=$corrected newBlack=$newBlack worst=$worst")
            check(newBlack==0 && worst<=26 && corrected>0)
            glDeleteProgram(program)
        } finally {
            eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT)
            eglDestroySurface(display,surface)
            eglDestroyContext(display,ctx)
            eglTerminate(display)
        }
    }
}
