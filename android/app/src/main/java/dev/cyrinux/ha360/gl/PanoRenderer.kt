package dev.cyrinux.ha360.gl

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Renders decoder output (an external OES texture) as an interactive 360° view.
 * [onSurface] receives the decoder Surface once GL is ready (on the GL thread).
 */
class PanoRenderer(
    private val view: GLSurfaceView,
    private val onSurface: (Surface) -> Unit,
) : GLSurfaceView.Renderer {

    @Volatile var state = ViewState()
    /** World-to-camera leveling rotation, column-major mat3 (see [Level]). */
    @Volatile var level: FloatArray = Level.IDENTITY
    @Volatile private var frameReady = false
    @Volatile private var hasFrame = false
    @Volatile private var snapshotRequest: Snapshot? = null

    private class Snapshot(val width: Int, val height: Int, val done: (Bitmap?) -> Unit)

    private var program = 0
    private var tex = 0
    private var surfaceW = 1
    private var surfaceH = 1
    private var texture: SurfaceTexture? = null
    private var surface: Surface? = null
    private val stMatrix = FloatArray(16)
    private val quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).also { it.position(0) }

    /** Capture the current frame as a flat equirectangular bitmap of the given size. */
    fun snapshot(width: Int, height: Int, done: (Bitmap?) -> Unit) {
        snapshotRequest = Snapshot(width, height, done)
        view.requestRender()
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        program = Shaders.program()
        tex = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val st = SurfaceTexture(tex).apply {
            setOnFrameAvailableListener {
                frameReady = true
                view.requestRender()
            }
        }
        texture = st
        surface = Surface(st).also(onSurface)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceW = width
        surfaceH = height
    }

    override fun onDrawFrame(gl: GL10?) {
        val st = texture ?: return
        if (frameReady) {
            frameReady = false
            st.updateTexImage()
            st.getTransformMatrix(stMatrix)
            hasFrame = true
        }
        GLES20.glClearColor(0.04f, 0.05f, 0.07f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (!hasFrame) {
            snapshotRequest?.let { snapshotRequest = null; it.done(null) }
            return
        }
        draw(surfaceW, surfaceH, state)
        snapshotRequest?.let {
            snapshotRequest = null
            it.done(runCatching { capture(it.width, it.height) }.getOrNull())
        }
    }

    private fun draw(w: Int, h: Int, s: ViewState) {
        GLES20.glViewport(0, 0, w, h)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        GLES20.glUniform1i(loc("tex"), 0)
        GLES20.glUniformMatrix4fv(loc("st"), 1, false, stMatrix, 0)
        GLES20.glUniformMatrix3fv(loc("level"), 1, false, level, 0)
        GLES20.glUniform1f(loc("yaw"), s.yaw)
        GLES20.glUniform1f(loc("pitch"), s.pitch)
        GLES20.glUniform1f(loc("fov"), s.fov)
        GLES20.glUniform1f(loc("aspect"), w.toFloat() / h.coerceAtLeast(1))
        GLES20.glUniform1f(loc("flatMode"), if (s.flat) 1f else 0f)
        GLES20.glUniform1f(loc("dist"), s.projection.distance)
        GLES20.glUniform1f(loc("nearHit"), if (s.projection.nearHit) 1f else 0f)
        val p = GLES20.glGetAttribLocation(program, "p")
        GLES20.glEnableVertexAttribArray(p)
        GLES20.glVertexAttribPointer(p, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun loc(name: String) = GLES20.glGetUniformLocation(program, name)

    /** Render the flat frame into an offscreen buffer and read it back (bottom-up rows). */
    private fun capture(w: Int, h: Int): Bitmap {
        val fbo = IntArray(1).also { GLES20.glGenFramebuffers(1, it, 0) }
        val rbo = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }
        try {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, rbo[0])
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D, rbo[0], 0)
            check(GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE) {
                "snapshot framebuffer incomplete"
            }
            draw(w, h, state.copy(projection = Projection.FLAT))
            val px = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px)
            px.rewind()
            return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(px) }
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glDeleteFramebuffers(1, fbo, 0)
            GLES20.glDeleteTextures(1, rbo, 0)
        }
    }

    /** Release GL-side objects; call from the GL thread (queueEvent). */
    fun release() {
        surface?.release()
        texture?.release()
        surface = null
        texture = null
    }
}
