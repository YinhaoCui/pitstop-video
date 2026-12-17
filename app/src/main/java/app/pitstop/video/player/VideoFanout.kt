package app.pitstop.video.player

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Shows the one ExoPlayer's video on every screen that wants it (the phone and the car at once).
 * One screen: the player draws straight into it. Two or more: the player draws into a texture and a
 * GL thread copies each frame to every screen. Main thread only.
 */
@OptIn(UnstableApi::class)
class VideoFanout(private val player: ExoPlayer) {
    private val screens = LinkedHashMap<Any, Surface>()
    private var direct: Surface? = null
    private var copier: GlCopier? = null

    fun add(key: Any, surface: Surface) {
        if (screens[key] === surface) return
        screens[key] = surface
        route()
    }

    fun remove(key: Any) {
        if (screens.remove(key) != null) route()
    }

    private fun route() {
        val list = screens.values.toList()
        when {
            list.isEmpty() -> {
                if (direct != null || copier != null) player.clearVideoSurface()
                direct = null
                copier?.release(); copier = null
            }
            list.size == 1 -> {
                val only = list[0]
                if (direct === only) return
                // The copier lets go of the screen's surface before the player connects to it.
                copier?.setTargets(emptyList())
                player.setVideoSurface(only)
                direct = only
                copier?.release(); copier = null
            }
            else -> {
                val fresh = copier == null
                val c = copier ?: runCatching { GlCopier() }.getOrElse {
                    Log.w(TAG, "Can't copy video to several screens", it)
                    // Fallback: the newest screen gets the picture.
                    if (direct !== list.last()) { player.setVideoSurface(list.last()); direct = list.last() }
                    return
                }.also { copier = it }
                // Blocking: the decoder has let go of the screen it drew into when this returns.
                if (fresh || direct != null) player.setVideoSurface(c.input)
                direct = null
                c.setTargets(list)
            }
        }
    }

    private companion object { const val TAG = "VideoFanout" }
}

/**
 * The player for one video view. Its surface joins [VideoFanout] instead of taking the player's only
 * video output, so the phone and the car can both show the picture.
 */
@OptIn(UnstableApi::class)
internal class ScreenPlayer(base: Player, private val fanout: VideoFanout) : ForwardingPlayer(base) {
    private var holder: SurfaceHolder? = null
    private val callback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(h: SurfaceHolder) = fanout.add(this@ScreenPlayer, h.surface)
        override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) = fanout.add(this@ScreenPlayer, h.surface)
        // Synchronous: nothing draws into the surface once this returns.
        override fun surfaceDestroyed(h: SurfaceHolder) = fanout.remove(this@ScreenPlayer)
    }

    override fun setVideoSurfaceView(surfaceView: SurfaceView?) = setVideoSurfaceHolder(surfaceView?.holder)
    override fun clearVideoSurfaceView(surfaceView: SurfaceView?) = clearVideoSurfaceHolder(surfaceView?.holder)

    override fun setVideoSurfaceHolder(surfaceHolder: SurfaceHolder?) {
        holder?.removeCallback(callback)
        fanout.remove(this)
        holder = surfaceHolder ?: return
        surfaceHolder.addCallback(callback)
        surfaceHolder.surface?.takeIf { it.isValid }?.let { fanout.add(this, it) }
    }

    override fun clearVideoSurfaceHolder(surfaceHolder: SurfaceHolder?) {
        if (surfaceHolder == null || surfaceHolder === holder) setVideoSurfaceHolder(null)
    }

    override fun setVideoSurface(surface: Surface?) {
        setVideoSurfaceHolder(null)
        surface?.let { fanout.add(this, it) }
    }

    override fun clearVideoSurface() = setVideoSurfaceHolder(null)
    override fun clearVideoSurface(surface: Surface?) = setVideoSurfaceHolder(null)
}

/** Receives decoded frames in a texture and draws each one into every target surface. */
private class GlCopier {
    private val thread = HandlerThread("VideoFanout").apply { start() }
    private val handler = Handler(thread.looper)
    private lateinit var display: EGLDisplay
    private lateinit var config: EGLConfig
    private lateinit var context: EGLContext
    private lateinit var pbuffer: EGLSurface
    private lateinit var texture: SurfaceTexture
    lateinit var input: Surface
        private set
    private var program = 0
    private var texId = 0
    private var uTexLoc = -1
    private var aPosLoc = -1
    private val surfaceSize = IntArray(2)
    private val matrix = FloatArray(16)
    private var hasFrame = false
    private val targets = LinkedHashMap<Surface, EGLSurface>()

    init {
        var failure: Throwable? = null
        sync {
            runCatching(::setUp).onFailure {
                failure = it
                cleanUpPartialEgl()
            }
        }
        failure?.let { thread.quitSafely(); throw it }
    }

    private fun cleanUpPartialEgl() {
        runCatching {
            if (::display.isInitialized && display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (::pbuffer.isInitialized && pbuffer != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, pbuffer)
                if (::context.isInitialized && context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglReleaseThread()
                EGL14.eglTerminate(display)
            }
        }
    }

    fun setTargets(list: List<Surface>) = sync {
        val gone = targets.keys.filter { s -> list.none { it === s } }
        if (gone.isNotEmpty()) {
            EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)
            gone.forEach { EGL14.eglDestroySurface(display, targets.remove(it)) }
        }
        val added = list.filter { it !in targets && it.isValid }
        added.forEach { s ->
            val egl = EGL14.eglCreateWindowSurface(display, config, s, intArrayOf(EGL14.EGL_NONE), 0)
            if (egl == null || egl == EGL14.EGL_NO_SURFACE) {
                Log.w("VideoFanout", "No EGL surface: 0x${Integer.toHexString(EGL14.eglGetError())}")
            } else {
                // Two screens must not wait for each other's refresh.
                if (EGL14.eglMakeCurrent(display, egl, egl, context)) EGL14.eglSwapInterval(display, 0)
                targets[s] = egl
            }
        }
        // A paused video shows its frame on a screen that just joined.
        if (hasFrame) added.mapNotNull { targets[it] }.forEach(::drawInto)
    }

    fun release() {
        sync {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            targets.values.forEach { EGL14.eglDestroySurface(display, it) }
            targets.clear()
            texture.release()
            input.release()
            EGL14.eglDestroySurface(display, pbuffer)
            EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
            EGL14.eglTerminate(display)
        }
        thread.quitSafely()
    }

    private fun setUp() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(EGL14.eglInitialize(display, IntArray(2), 0, IntArray(2), 1)) { "eglInitialize" }
        val attrs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) && count[0] > 0) { "eglChooseConfig" }
        config = configs[0]!!
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext" }
        pbuffer = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)) { "eglMakeCurrent" }

        val vs = shader(GLES20.GL_VERTEX_SHADER, VERTEX)
        val fs = shader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT)
        program = GLES20.glCreateProgram().also { p ->
            GLES20.glAttachShader(p, vs)
            GLES20.glAttachShader(p, fs)
            GLES20.glLinkProgram(p)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
        }
        uTexLoc = GLES20.glGetUniformLocation(program, "uTex")
        aPosLoc = GLES20.glGetAttribLocation(program, "aPos")
        texId = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        texture = SurfaceTexture(texId)
        texture.setOnFrameAvailableListener({ onFrame() }, handler)
        input = Surface(texture)
    }

    private fun onFrame() {
        // Consume the frame even with no screen, or the decoder stalls waiting for a free buffer.
        EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)
        runCatching { texture.updateTexImage() }.onFailure { return }
        texture.getTransformMatrix(matrix)
        hasFrame = true
        targets.values.forEach(::drawInto)
    }

    private fun drawInto(target: EGLSurface) {
        if (!EGL14.eglMakeCurrent(display, target, target, context)) return
        EGL14.eglQuerySurface(display, target, EGL14.EGL_WIDTH, surfaceSize, 0)
        EGL14.eglQuerySurface(display, target, EGL14.EGL_HEIGHT, surfaceSize, 1)
        GLES20.glViewport(0, 0, surfaceSize[0], surfaceSize[1])
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        GLES20.glUniformMatrix4fv(uTexLoc, 1, false, matrix, 0)
        GLES20.glEnableVertexAttribArray(aPosLoc)
        GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 0, QUAD)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPosLoc)
        EGL14.eglSwapBuffers(display, target)
    }

    private fun shader(type: Int, src: String) = GLES20.glCreateShader(type).also {
        GLES20.glShaderSource(it, src)
        GLES20.glCompileShader(it)
    }

    /** Runs [block] on the GL thread and waits for it. */
    private fun sync(block: () -> Unit) {
        if (Looper.myLooper() == thread.looper) return block()
        val done = CountDownLatch(1)
        handler.post { try { block() } finally { done.countDown() } }
        done.await(2, TimeUnit.SECONDS)
    }

    private companion object {
        val QUAD = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }
        const val VERTEX = """
            attribute vec2 aPos;
            uniform mat4 uTex;
            varying vec2 vTex;
            void main() {
                gl_Position = vec4(aPos, 0.0, 1.0);
                vTex = (uTex * vec4((aPos + 1.0) * 0.5, 0.0, 1.0)).xy;
            }
        """
        const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uTex0;
            varying vec2 vTex;
            void main() { gl_FragColor = texture2D(uTex0, vTex); }
        """
    }
}
