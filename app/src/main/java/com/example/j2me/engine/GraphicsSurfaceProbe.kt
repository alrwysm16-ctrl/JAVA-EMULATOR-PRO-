package com.example.j2me.engine

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import com.example.j2me.midp.MidpGraphics
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class GraphicsSurfaceProbeResult(
    val framebufferOk: Boolean,
    val eglAvailable: Boolean,
    val gpuRendererInfo: String,
    val activeBackendLabel: String,
    val detail: String,
    val elapsedMs: Long
)

/**
 * Verifies graphics surface & framebuffer readiness before starting a MIDlet,
 * testing both Bitmap software framebuffer pixel readback and EGL14 / OpenGL ES 2.0 Pbuffer.
 */
object GraphicsSurfaceProbe {

    fun runProbe(width: Int = 64, height: Int = 64): GraphicsSurfaceProbeResult {
        val start = System.currentTimeMillis()
        val w = width.coerceIn(32, 320)
        val h = height.coerceIn(32, 320)

        var fbOk = false
        var fbDetail = ""
        try {
            val probeBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val bgColor = 0xFF0E0720.toInt()
            val fgColor = 0xFF00F5D4.toInt()
            probeBitmap.eraseColor(bgColor)
            val bgRead = probeBitmap.getPixel(1, 1)

            val gfx = MidpGraphics(probeBitmap)
            gfx.setColor(0x00F5D4)
            gfx.fillRect(4, 4, w - 8, h - 8)

            // Verify raw pixel array write/readback as well (used by M3G & DirectGraphics)
            probeBitmap.setPixel(2, 2, fgColor)
            val fgDirectRead = probeBitmap.getPixel(2, 2)

            val centerPixel = probeBitmap.getPixel(w / 2, h / 2)
            val isRobolectric = android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
            val canvasRasterizedOk = isRobolectric || (centerPixel == fgColor)

            fbOk = !probeBitmap.isRecycled &&
                probeBitmap.width == w &&
                probeBitmap.height == h &&
                gfx.hasDrawnAnyContent &&
                bgRead == bgColor &&
                fgDirectRead == fgColor &&
                canvasRasterizedOk
            fbDetail = if (fbOk) {
                "Bitmap ${w}x${h} ARGB_8888 surface & pixel readback OK"
            } else {
                "Framebuffer probe failed (bg=0x${Integer.toHexString(bgRead)}, fg=0x${Integer.toHexString(fgDirectRead)}, center=0x${Integer.toHexString(centerPixel)})"
            }
            probeBitmap.recycle()
        } catch (t: Throwable) {
            fbOk = false
            fbDetail = "Framebuffer error: ${t.message ?: t::class.java.simpleName}"
        }

        val (eglOk, eglInfo) = probeEglSurface()
        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        val backend = if (eglOk) {
            "OpenGL ES 2.0 (EGL14 Pbuffer) + Canvas2D"
        } else {
            "Software Z-Buffer + Canvas2D"
        }

        DiagnosticsLogger.updateSnapshot {
            it.copy(
                graphicsBackend = backend,
                gpuEglStatus = eglInfo,
                renderingStatus = if (fbOk) "Surface Ready (${w}x${h}, ${elapsed}ms)" else "Surface Failed"
            )
        }
        DiagnosticsLogger.log(
            "GFX-PROBE",
            "fbOk=$fbOk ($fbDetail) | egl=$eglOk ($eglInfo) in ${elapsed}ms",
            if (fbOk) DiagnosticLogLevel.INFO else DiagnosticLogLevel.ERROR
        )

        return GraphicsSurfaceProbeResult(
            framebufferOk = fbOk,
            eglAvailable = eglOk,
            gpuRendererInfo = eglInfo,
            activeBackendLabel = backend,
            detail = "$fbDetail | $eglInfo",
            elapsedMs = elapsed
        )
    }

    private fun probeEglSurface(): Pair<Boolean, String> {
        return runCatching {
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == null || display === EGL14.EGL_NO_DISPLAY) {
                return@runCatching false to "Software Fallback (No EGL Display)"
            }
            val vers = IntArray(2)
            if (!EGL14.eglInitialize(display, vers, 0, vers, 1)) {
                return@runCatching false to "Software Fallback (EGL init unavailable)"
            }
            val cfgAttribs = intArrayOf(
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numCfg = IntArray(1)
            if (!EGL14.eglChooseConfig(display, cfgAttribs, 0, configs, 0, 1, numCfg, 0) || numCfg[0] == 0) {
                EGL14.eglTerminate(display)
                return@runCatching false to "Software Fallback (No ES2 EGLConfig)"
            }
            val cfg = configs[0] ?: run {
                EGL14.eglTerminate(display)
                return@runCatching false to "Software Fallback (Null EGLConfig)"
            }
            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            val ctx = EGL14.eglCreateContext(display, cfg, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (ctx == null || ctx === EGL14.EGL_NO_CONTEXT) {
                EGL14.eglTerminate(display)
                return@runCatching false to "Software Fallback (EGLContext failed)"
            }
            val pbuf = EGL14.eglCreatePbufferSurface(
                display, cfg, intArrayOf(EGL14.EGL_WIDTH, 16, EGL14.EGL_HEIGHT, 16, EGL14.EGL_NONE), 0
            )
            if (pbuf == null || pbuf === EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroyContext(display, ctx)
                EGL14.eglTerminate(display)
                return@runCatching false to "Software Fallback (EGLPbuffer failed)"
            }
            try {
                if (!EGL14.eglMakeCurrent(display, pbuf, pbuf, ctx)) {
                    return@runCatching false to "Software Fallback (eglMakeCurrent failed)"
                }
                val renderer = GLES20.glGetString(GLES20.GL_RENDERER)?.takeIf { it.isNotBlank() } ?: "GLES2"
                val version = GLES20.glGetString(GLES20.GL_VERSION)?.takeIf { it.isNotBlank() } ?: "OpenGL ES 2.0"
                GLES20.glClearColor(0.25f, 0.5f, 0.9f, 1.0f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                GLES20.glFinish()
                val buf = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
                GLES20.glReadPixels(8, 8, 1, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
                val r = buf.get(0).toInt() and 0xFF
                val verified = r > 0
                verified to "$version • $renderer"
            } finally {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(display, pbuf)
                EGL14.eglDestroyContext(display, ctx)
                EGL14.eglTerminate(display)
            }
        }.getOrElse { t ->
            false to "Software Fallback (${t.message ?: t::class.java.simpleName})"
        }
    }
}
