package com.example.j2me.m3g

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import com.example.j2me.engine.DiagnosticLogLevel
import com.example.j2me.engine.DiagnosticsLogger
import com.example.j2me.midp.MidpGraphics
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import java.util.WeakHashMap
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.*

/**
 * Hardware-accelerated OpenGL ES 2.0 M3G renderer using an offscreen EGL14 Pbuffer
 * with automatic Z-buffered software rasterizer fallback when no EGL GPU display is available
 * (e.g., headless JVM / Robolectric tests).
 */
class M3gGraphics3D {

    private var targetGraphics: MidpGraphics? = null
    private var targetImage2D: M3gImage2D? = null
    private var viewportX: Int = 0
    private var viewportY: Int = 0
    private var viewportW: Int = 240
    private var viewportH: Int = 320
    private var depthRangeNear: Float = 0f
    private var depthRangeFar: Float = 1f
    private var hints: Int = M3gConstants.ANTIALIAS or M3gConstants.TRUE_COLOR
    private var depthBufferEnabled: Boolean = true

    private var activeCamera: M3gCamera? = null
    private val activeCameraTransform = M3gTransform()
    private val lights = mutableListOf<Pair<M3gLight, M3gTransform>>()

    private val glBackend = M3gEglRenderer()

    fun getTarget(): Any? = targetImage2D ?: targetGraphics
    fun getViewportX(): Int = viewportX
    fun getViewportY(): Int = viewportY
    fun getViewportWidth(): Int = viewportW
    fun getViewportHeight(): Int = viewportH
    fun getDepthRangeNear(): Float = depthRangeNear
    fun getDepthRangeFar(): Float = depthRangeFar
    fun getHints(): Int = hints
    fun isDepthBufferEnabled(): Boolean = depthBufferEnabled

    fun setViewport(x: Int, y: Int, width: Int, height: Int) {
        viewportX = x
        viewportY = y
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
    }

    fun setDepthRange(near: Float, far: Float) {
        depthRangeNear = near.coerceIn(0f, 1f)
        depthRangeFar = far.coerceIn(0f, 1f)
    }

    fun setCamera(camera: M3gCamera?, transform: M3gTransform?) {
        activeCamera = camera
        if (transform != null) activeCameraTransform.set(transform) else activeCameraTransform.setIdentity()
    }

    fun getCamera(outTransform: M3gTransform?): M3gCamera? {
        outTransform?.set(activeCameraTransform)
        return activeCamera
    }

    fun resetLights() {
        lights.clear()
    }

    fun addLight(light: M3gLight, transform: M3gTransform?): Int {
        val t = M3gTransform()
        if (transform != null) t.set(transform)
        lights.add(light to t)
        return lights.size - 1
    }

    fun getLightCount(): Int = lights.size

    fun getLight(index: Int, outTransform: M3gTransform?): M3gLight? {
        val pair = lights.getOrNull(index) ?: return null
        outTransform?.set(pair.second)
        return pair.first
    }

    fun bindTarget(target: Any?, depthBuffer: Boolean = true, hintsFlags: Int = 0) {
        depthBufferEnabled = depthBuffer
        if (hintsFlags != 0) hints = hintsFlags
        when (target) {
            is MidpGraphics -> {
                targetGraphics = target
                targetImage2D = null
                viewportX = target.clipX.coerceAtLeast(0)
                viewportY = target.clipY.coerceAtLeast(0)
                viewportW = target.clipW.coerceAtLeast(1)
                viewportH = target.clipH.coerceAtLeast(1)
                glBackend.beginFrame(viewportW, viewportH, target.bitmap, depthBufferEnabled)
            }
            is M3gImage2D -> {
                targetImage2D = target
                targetGraphics = null
                viewportX = 0
                viewportY = 0
                viewportW = target.width
                viewportH = target.height
                glBackend.beginFrame(viewportW, viewportH, null, depthBufferEnabled)
            }
        }
    }

    fun releaseTarget() {
        val tg = targetGraphics
        val ti = targetImage2D
        val framePixels = glBackend.finishFramePixels(
            w = viewportW,
            h = viewportH,
            forceOpaqueAlpha = (tg != null)
        )
        if (framePixels != null) {
            if (tg != null) {
                val bw = tg.bitmap.width
                val bh = tg.bitmap.height
                if (viewportX >= 0 && viewportY >= 0 && viewportX + viewportW <= bw && viewportY + viewportH <= bh) {
                    tg.bitmap.setPixels(framePixels, 0, viewportW, viewportX, viewportY, viewportW, viewportH)
                } else {
                    val bmp = Bitmap.createBitmap(framePixels, viewportW, viewportH, Bitmap.Config.ARGB_8888)
                    val c = Canvas(tg.bitmap)
                    val srcRect = Rect(0, 0, bmp.width, bmp.height)
                    val dstRect = Rect(viewportX, viewportY, viewportX + viewportW, viewportY + viewportH)
                    c.drawBitmap(bmp, srcRect, dstRect, null)
                    bmp.recycle()
                }
                tg.hasDrawnAnyContent = true
            } else if (ti != null) {
                if (viewportW == ti.width && viewportH == ti.height) {
                    System.arraycopy(framePixels, 0, ti.argbPixels, 0, minOf(framePixels.size, ti.argbPixels.size))
                } else {
                    val bmp = Bitmap.createBitmap(framePixels, viewportW, viewportH, Bitmap.Config.ARGB_8888)
                    val scaled = Bitmap.createScaledBitmap(bmp, ti.width, ti.height, false)
                    scaled.getPixels(ti.argbPixels, 0, ti.width, 0, 0, ti.width, ti.height)
                    scaled.recycle()
                    bmp.recycle()
                }
                ti.version++
            }
        }
        targetGraphics = null
        targetImage2D = null
    }

    fun clear(background: M3gBackground?) {
        glBackend.clear(background, viewportW, viewportH, depthBufferEnabled)
    }

    fun render(world: M3gWorld) {
        val cam = world.activeCamera ?: return
        val camWorld = M3gTransform()
        cam.getWorldTransform(camWorld)
        setCamera(cam, camWorld)

        resetLights()
        val drawList = ArrayList<RenderItem>(32)
        collectWorldNodes(world, M3gTransform(), drawList)

        clear(world.background)

        // Sort by Appearance layer then opaque-before-blended
        drawList.sortWith(compareBy<RenderItem>({ it.appearance?.layer ?: 0 }, {
            val cm = it.appearance?.compositingMode
            if (cm != null && cm.blending != M3gConstants.CM_REPLACE) 1 else 0
        }))

        val viewMatrix = M3gTransform().apply {
            set(camWorld)
            invert()
        }
        val projMatrix = M3gTransform()
        cam.getProjection(projMatrix)

        for (item in drawList) {
            glBackend.drawMeshSubmesh(
                item = item,
                viewMatrix = viewMatrix,
                projMatrix = projMatrix,
                lights = lights,
                depthBufferEnabled = depthBufferEnabled,
                viewportW = viewportW,
                viewportH = viewportH
            )
        }
    }

    fun render(node: M3gNode, transform: M3gTransform?) {
        val cam = activeCamera ?: return
        val viewMatrix = M3gTransform().apply {
            set(activeCameraTransform)
            invert()
        }
        val projMatrix = M3gTransform()
        cam.getProjection(projMatrix)

        val rootTransform = M3gTransform().apply {
            if (transform != null) set(transform)
        }
        val drawList = ArrayList<RenderItem>(16)
        collectNodeRecursive(node, rootTransform, drawList, collectLights = false)
        drawList.sortBy { it.appearance?.layer ?: 0 }
        for (item in drawList) {
            glBackend.drawMeshSubmesh(
                item = item,
                viewMatrix = viewMatrix,
                projMatrix = projMatrix,
                lights = lights,
                depthBufferEnabled = depthBufferEnabled,
                viewportW = viewportW,
                viewportH = viewportH
            )
        }
    }

    fun render(
        vb: M3gVertexBuffer,
        ib: M3gIndexBuffer,
        appearance: M3gAppearance,
        transform: M3gTransform?,
        scope: Int = -1
    ) {
        val cam = activeCamera ?: return
        val viewMatrix = M3gTransform().apply {
            set(activeCameraTransform)
            invert()
        }
        val projMatrix = M3gTransform()
        cam.getProjection(projMatrix)
        val model = M3gTransform().apply { if (transform != null) set(transform) }
        glBackend.drawMeshSubmesh(
            item = RenderItem(vb, ib, appearance, model, 1f, null),
            viewMatrix = viewMatrix,
            projMatrix = projMatrix,
            lights = lights,
            depthBufferEnabled = depthBufferEnabled,
            viewportW = viewportW,
            viewportH = viewportH
        )
    }

    private fun collectWorldNodes(world: M3gWorld, identity: M3gTransform, out: MutableList<RenderItem>) {
        collectNodeRecursive(world, identity, out, collectLights = true)
    }

    private fun collectNodeRecursive(
        node: M3gNode,
        parentWorld: M3gTransform,
        out: MutableList<RenderItem>,
        collectLights: Boolean
    ) {
        if (!node.renderingEnable) return
        val local = M3gTransform()
        node.getCompositeTransform(local)
        val world = M3gTransform().apply {
            set(parentWorld)
            postMultiply(local)
        }
        when (node) {
            is M3gLight -> {
                if (collectLights) lights.add(node to world)
            }
            is M3gMesh -> {
                val count = minOf(node.submeshes.size, node.appearances.size)
                for (i in 0 until count) {
                    val ib = node.submeshes[i] ?: continue
                    val ap = node.appearances[i]
                    out.add(RenderItem(node.vertexBuffer, ib, ap, world, node.alphaFactor, node as? M3gSkinnedMesh))
                }
            }
            is M3gSprite3D -> {
                val spriteQuad = buildSpriteQuad(node)
                out.add(RenderItem(spriteQuad.first, spriteQuad.second, spriteQuad.third, world, node.alphaFactor, null))
            }
            is M3gGroup -> {
                for (child in node.children) {
                    collectNodeRecursive(child, world, out, collectLights)
                }
            }
        }
    }

    private fun buildSpriteQuad(sprite: M3gSprite3D): Triple<M3gVertexBuffer, M3gIndexBuffer, M3gAppearance> {
        val pos = M3gVertexArray(4, 3, 2).apply {
            setShorts(0, 4, intArrayOf(
                -1, -1, 0,
                1, -1, 0,
                -1, 1, 0,
                1, 1, 0
            ))
        }
        val tc = M3gVertexArray(4, 2, 2).apply {
            setShorts(0, 4, intArrayOf(
                0, 1,
                1, 1,
                0, 0,
                1, 0
            ))
        }
        val vb = M3gVertexBuffer().apply {
            positions = pos
            positionScale = 0.5f
            texCoords[0] = tc
        }
        val ib = M3gTriangleStripArray(0, intArrayOf(4))
        val ap = sprite.appearance ?: M3gAppearance().apply {
            textures[0] = M3gTexture2D(sprite.image)
            compositingMode = M3gCompositingMode().apply { blending = M3gConstants.CM_ALPHA }
            polygonMode = M3gPolygonMode().apply { culling = M3gConstants.CULL_NONE }
        }
        return Triple(vb, ib, ap)
    }

    fun release() {
        glBackend.release()
    }
}

data class RenderItem(
    val vb: M3gVertexBuffer,
    val ib: M3gIndexBuffer,
    val appearance: M3gAppearance?,
    val modelMatrix: M3gTransform,
    val alphaFactor: Float,
    val skinnedMesh: M3gSkinnedMesh?
)

/**
 * Dual-path 3D rasterizer:
 * - Path A (Device/Emulator): Real EGL14 offscreen Pbuffer + OpenGL ES 2.0 GPU shader pipeline
 *   running on a dedicated GL thread for zero thread-hopping bugs and fast hardware rendering.
 * - Path B (Headless JVM / Robolectric): Z-buffered perspective triangle rasterizer with lighting & textures.
 */
private class M3gEglRenderer {

    private sealed interface FrameCmd {
        data class Clear(val bg: M3gBackground?, val depthEnabled: Boolean) : FrameCmd
        data class Draw(
            val item: RenderItem,
            val viewMatrix: M3gTransform,
            val projMatrix: M3gTransform,
            val lights: List<Pair<M3gLight, M3gTransform>>,
            val depthBufferEnabled: Boolean
        ) : FrameCmd
    }

    private class ShaderLocations(prog: Int) {
        val uMvpMatrix = GLES20.glGetUniformLocation(prog, "uMvpMatrix")
        val uMvMatrix = GLES20.glGetUniformLocation(prog, "uMvMatrix")
        val uTexMatrix = GLES20.glGetUniformLocation(prog, "uTexMatrix")
        val uTexture = GLES20.glGetUniformLocation(prog, "uTexture")
        val uHasTex = GLES20.glGetUniformLocation(prog, "uHasTex")
        val uTexMode = GLES20.glGetUniformLocation(prog, "uTexMode")
        val uUseLighting = GLES20.glGetUniformLocation(prog, "uUseLighting")
        val uVertexColorTrack = GLES20.glGetUniformLocation(prog, "uVertexColorTrack")
        val uMatAmbient = GLES20.glGetUniformLocation(prog, "uMatAmbient")
        val uMatDiffuse = GLES20.glGetUniformLocation(prog, "uMatDiffuse")
        val uMatEmissive = GLES20.glGetUniformLocation(prog, "uMatEmissive")
        val uLightAmbient = GLES20.glGetUniformLocation(prog, "uLightAmbient")
        val uLightDir = GLES20.glGetUniformLocation(prog, "uLightDir")
        val uLightColor = GLES20.glGetUniformLocation(prog, "uLightColor")
        val uAlphaFactor = GLES20.glGetUniformLocation(prog, "uAlphaFactor")
        val uAlphaThreshold = GLES20.glGetUniformLocation(prog, "uAlphaThreshold")
        val uFogMode = GLES20.glGetUniformLocation(prog, "uFogMode")
        val uFogColor = GLES20.glGetUniformLocation(prog, "uFogColor")
        val uFogParams = GLES20.glGetUniformLocation(prog, "uFogParams")

        val aPosition = GLES20.glGetAttribLocation(prog, "aPosition")
        val aNormal = GLES20.glGetAttribLocation(prog, "aNormal")
        val aColor = GLES20.glGetAttribLocation(prog, "aColor")
        val aTexCoord = GLES20.glGetAttribLocation(prog, "aTexCoord")
    }

    private val glExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "M3G-OpenGL-Thread").apply { isDaemon = true }
    }

    private var eglDisplay: EGLDisplay? = null
    private var eglContext: EGLContext? = null
    private var eglSurface: EGLSurface? = null
    private var surfaceW: Int = 0
    private var surfaceH: Int = 0
    private var eglUnavailable: Boolean = false

    private var programId: Int = 0
    private var locs: ShaderLocations? = null
    private var backdropTexId: Int = 0
    private val texCache = WeakHashMap<M3gImage2D, Pair<Int, Int>>()

    private var readbackPixels: IntArray = IntArray(0)
    private var readbackByteBuf: ByteBuffer? = null
    private var readbackRowTmp: ByteArray = ByteArray(0)

    private var scratchPosBuf: FloatBuffer? = null
    private var scratchNormBuf: FloatBuffer? = null
    private var scratchColBuf: FloatBuffer? = null
    private var scratchTcBuf: FloatBuffer? = null
    private var scratchIdxBuf: ShortBuffer? = null
    private var scratchQuadPosBuf: FloatBuffer? = null
    private var scratchQuadTcBuf: FloatBuffer? = null

    private val mvScratch = M3gTransform()
    private val mvpScratch = M3gTransform()
    private val texScratch = M3gTransform()
    private val lvScratch = M3gTransform()
    private val colMajorScratch = FloatArray(16)
    private val identFloat16 = FloatArray(16).apply { this[0] = 1f; this[5] = 1f; this[10] = 1f; this[15] = 1f }
    private val lightTmpVec = FloatArray(4)
    private val lightOrigVec = FloatArray(4)

    private var softwareFallback: M3gSoftwareRasterizer? = null

    private val queuedCommands = ArrayList<FrameCmd>(64)
    private var frameExistingBitmap: Bitmap? = null
    private var frameDepthEnabled: Boolean = true
    private var frameW: Int = 240
    private var frameH: Int = 320

    fun beginFrame(w: Int, h: Int, existingBitmap: Bitmap?, depthEnabled: Boolean) {
        queuedCommands.clear()
        frameW = w
        frameH = h
        frameDepthEnabled = depthEnabled
        frameExistingBitmap = existingBitmap
        if (eglUnavailable || glExecutor.isShutdown) {
            ensureSoftware(w, h, existingBitmap, depthEnabled)
        }
    }

    private fun ensureSoftware(w: Int, h: Int, existingBitmap: Bitmap?, depthEnabled: Boolean) {
        val sw = softwareFallback?.takeIf { it.width == w && it.height == h }
            ?: M3gSoftwareRasterizer(w, h).also { softwareFallback = it }
        sw.beginFrame(existingBitmap, depthEnabled)
    }

    fun clear(bg: M3gBackground?, w: Int, h: Int, depthEnabled: Boolean) {
        if (eglUnavailable || glExecutor.isShutdown) {
            softwareFallback?.clear(bg, depthEnabled)
            return
        }
        queuedCommands.add(FrameCmd.Clear(bg, depthEnabled))
    }

    fun drawMeshSubmesh(
        item: RenderItem,
        viewMatrix: M3gTransform,
        projMatrix: M3gTransform,
        lights: List<Pair<M3gLight, M3gTransform>>,
        depthBufferEnabled: Boolean,
        viewportW: Int,
        viewportH: Int
    ) {
        if (eglUnavailable || glExecutor.isShutdown) {
            softwareFallback?.drawMeshSubmesh(item, viewMatrix, projMatrix, lights, depthBufferEnabled)
            return
        }
        // Snapshot transforms because callers may mutate or pool view/proj/light matrices across calls
        val viewCopy = M3gTransform().apply { set(viewMatrix) }
        val projCopy = M3gTransform().apply { set(projMatrix) }
        val lightsCopy = if (lights.isEmpty()) emptyList() else lights.map { (l, t) ->
            l to M3gTransform().apply { set(t) }
        }
        queuedCommands.add(FrameCmd.Draw(item, viewCopy, projCopy, lightsCopy, depthBufferEnabled))
    }

    fun finishFramePixels(w: Int, h: Int, forceOpaqueAlpha: Boolean): IntArray? {
        if (eglUnavailable || glExecutor.isShutdown) {
            val out = softwareFallback?.finishPixels()
            queuedCommands.clear()
            frameExistingBitmap = null
            return out
        }
        val cmds = queuedCommands.toList()
        val existingBmp = frameExistingBitmap
        val depthOn = frameDepthEnabled
        queuedCommands.clear()
        frameExistingBitmap = null

        val glPixels: IntArray? = try {
            glExecutor.submit(Callable {
                if (!ensureGlInitialized(w, h)) return@Callable null
                ensureReadbackBuffers(w, h)

                val startsWithOpaqueColorClear = (cmds.firstOrNull() as? FrameCmd.Clear)?.let {
                    it.bg == null || (it.bg.colorClearEnable && ((it.bg.color ushr 24) and 0xFF) > 0)
                } ?: false

                // Preserve pre-drawn 2D MIDlet background unless the first clear wipes color completely
                if (!startsWithOpaqueColorClear && existingBmp != null && !existingBmp.isRecycled) {
                    drawExistingBitmapBackdropGl(existingBmp)
                } else {
                    GLES20.glClearColor(0f, 0f, 0f, 1f)
                    GLES20.glDepthMask(true)
                    GLES20.glClearDepthf(1f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
                }

                for (cmd in cmds) {
                    when (cmd) {
                        is FrameCmd.Clear -> executeClearGl(cmd.bg, w, h, cmd.depthEnabled)
                        is FrameCmd.Draw -> renderSubmeshGl(
                            item = cmd.item,
                            viewMatrix = cmd.viewMatrix,
                            projMatrix = cmd.projMatrix,
                            lights = cmd.lights,
                            depthBufferEnabled = cmd.depthBufferEnabled,
                            viewportW = w,
                            viewportH = h
                        )
                    }
                }

                val buf = readbackByteBuf ?: return@Callable null
                buf.rewind()
                GLES20.glFinish()
                GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
                val px = readbackPixels
                val rowStride = w * 4
                if (readbackRowTmp.size < rowStride) {
                    readbackRowTmp = ByteArray(rowStride)
                }
                val rowTmp = readbackRowTmp
                val alphaMask = if (forceOpaqueAlpha) 0xFF else 0
                for (y in 0 until h) {
                    buf.position((h - 1 - y) * rowStride)
                    buf.get(rowTmp, 0, rowStride)
                    val outRow = y * w
                    for (x in 0 until w) {
                        val o = x * 4
                        val r = rowTmp[o].toInt() and 0xFF
                        val g = rowTmp[o + 1].toInt() and 0xFF
                        val b = rowTmp[o + 2].toInt() and 0xFF
                        val a = if (forceOpaqueAlpha) alphaMask else (rowTmp[o + 3].toInt() and 0xFF)
                        px[outRow + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
                px
            }).get()
        } catch (t: Throwable) {
            DiagnosticsLogger.log("M3G", "EGL frame execution fallback: ${t.message}", DiagnosticLogLevel.WARN)
            null
        }

        if (glPixels != null) {
            DiagnosticsLogger.updateSnapshot { it.copy(graphicsBackend = "OpenGL ES 2.0 (EGL Pbuffer)") }
            return glPixels
        }

        // Seamless automatic fallback to Z-buffered software rasterizer
        eglUnavailable = true
        DiagnosticsLogger.updateSnapshot { it.copy(graphicsBackend = "Software Z-Buffer Rasterizer") }
        ensureSoftware(w, h, existingBmp, depthOn)
        val sw = softwareFallback ?: return null
        for (cmd in cmds) {
            when (cmd) {
                is FrameCmd.Clear -> sw.clear(cmd.bg, cmd.depthEnabled)
                is FrameCmd.Draw -> sw.drawMeshSubmesh(
                    cmd.item, cmd.viewMatrix, cmd.projMatrix, cmd.lights, cmd.depthBufferEnabled
                )
            }
        }
        return sw.finishPixels()
    }

    private fun executeClearGl(bg: M3gBackground?, w: Int, h: Int, depthEnabled: Boolean) {
        val clearColor = bg?.colorClearEnable ?: true
        val clearDepth = (bg?.depthClearEnable ?: true) && depthEnabled
        var mask = 0
        if (clearColor) {
            val argb = bg?.color ?: 0x00000000
            // J2ME Background.setColor frequently passes 24-bit 0x00RRGGBB where alpha byte is 0
            val rawA = (argb ushr 24) and 0xFF
            val a = if (rawA == 0) 1f else rawA / 255f
            val r = ((argb ushr 16) and 0xFF) / 255f
            val g = ((argb ushr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            GLES20.glClearColor(r, g, b, a)
            mask = mask or GLES20.GL_COLOR_BUFFER_BIT
        }
        if (clearDepth) {
            GLES20.glDepthMask(true)
            GLES20.glClearDepthf(1f)
            mask = mask or GLES20.GL_DEPTH_BUFFER_BIT
        }
        if (mask != 0) GLES20.glClear(mask)
        val bgImg = bg?.image
        if (bgImg != null && clearColor) {
            drawBackgroundQuadGl(bgImg)
        }
    }

    private fun ensureReadbackBuffers(w: Int, h: Int) {
        val needed = w * h
        if (readbackPixels.size != needed || readbackByteBuf == null) {
            readbackPixels = IntArray(needed)
            readbackByteBuf = ByteBuffer.allocateDirect(needed * 4).order(ByteOrder.nativeOrder())
        }
    }

    private fun ensureGlInitialized(w: Int, h: Int): Boolean {
        return runCatching {
            if (eglDisplay == null || eglDisplay === EGL14.EGL_NO_DISPLAY) {
                eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                if (eglDisplay == null || eglDisplay === EGL14.EGL_NO_DISPLAY) return false
                val vers = IntArray(2)
                if (!EGL14.eglInitialize(eglDisplay, vers, 0, vers, 1)) return false
            }
            if (eglContext == null || eglContext === EGL14.EGL_NO_CONTEXT || surfaceW != w || surfaceH != h ||
                eglSurface == null || eglSurface === EGL14.EGL_NO_SURFACE
            ) {
                if (eglSurface != null && eglSurface !== EGL14.EGL_NO_SURFACE) {
                    EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    EGL14.eglDestroySurface(eglDisplay, eglSurface)
                    eglSurface = EGL14.EGL_NO_SURFACE
                }
                val cfgAttribs = intArrayOf(
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_DEPTH_SIZE, 16,
                    EGL14.EGL_NONE
                )
                val configs = arrayOfNulls<EGLConfig>(1)
                val numCfg = IntArray(1)
                if (!EGL14.eglChooseConfig(eglDisplay, cfgAttribs, 0, configs, 0, 1, numCfg, 0) || numCfg[0] == 0) {
                    return false
                }
                val cfg = configs[0] ?: return false
                if (eglContext == null || eglContext === EGL14.EGL_NO_CONTEXT) {
                    val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
                    eglContext = EGL14.eglCreateContext(eglDisplay, cfg, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
                    if (eglContext == null || eglContext === EGL14.EGL_NO_CONTEXT) return false
                }
                val pbufAttribs = intArrayOf(
                    EGL14.EGL_WIDTH, w,
                    EGL14.EGL_HEIGHT, h,
                    EGL14.EGL_NONE
                )
                eglSurface = EGL14.eglCreatePbufferSurface(eglDisplay, cfg, pbufAttribs, 0)
                if (eglSurface == null || eglSurface === EGL14.EGL_NO_SURFACE) return false
                if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false
                surfaceW = w
                surfaceH = h
                val glVer = GLES20.glGetString(GLES20.GL_VERSION)
                if (glVer.isNullOrBlank()) return false
                if (programId == 0) {
                    programId = buildM3gShaderProgram()
                    if (programId != 0) locs = ShaderLocations(programId)
                }
                if (programId == 0 || locs == null) return false
            } else {
                // Ensure EGL context stays current on this dedicated thread
                if (EGL14.eglGetCurrentContext() !== eglContext || EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW) !== eglSurface) {
                    if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false
                }
            }
            GLES20.glViewport(0, 0, w, h)
            true
        }.getOrDefault(false)
    }

    private fun renderSubmeshGl(
        item: RenderItem,
        viewMatrix: M3gTransform,
        projMatrix: M3gTransform,
        lights: List<Pair<M3gLight, M3gTransform>>,
        depthBufferEnabled: Boolean,
        viewportW: Int,
        viewportH: Int
    ) {
        val loc = locs ?: return
        if (programId == 0) return
        val vb = item.vb
        val posArr = vb.positions ?: return
        val triIndices = item.ib.getTriangleIndices()
        if (triIndices.isEmpty()) return

        GLES20.glUseProgram(programId)
        GLES20.glViewport(0, 0, viewportW, viewportH)

        mvScratch.set(viewMatrix)
        mvScratch.postMultiply(item.modelMatrix)
        mvpScratch.set(projMatrix)
        mvpScratch.postMultiply(mvScratch)
        GLES20.glUniformMatrix4fv(loc.uMvpMatrix, 1, false, mvpScratch.toColumnMajor(colMajorScratch), 0)
        GLES20.glUniformMatrix4fv(loc.uMvMatrix, 1, false, mvScratch.toColumnMajor(colMajorScratch), 0)

        val pm = item.appearance?.polygonMode
        val cullMode = pm?.culling ?: M3gConstants.CULL_BACK
        if (cullMode == M3gConstants.CULL_NONE) {
            GLES20.glDisable(GLES20.GL_CULL_FACE)
        } else {
            GLES20.glEnable(GLES20.GL_CULL_FACE)
            GLES20.glFrontFace(if (pm?.winding == M3gConstants.WINDING_CW) GLES20.GL_CW else GLES20.GL_CCW)
            GLES20.glCullFace(if (cullMode == M3gConstants.CULL_FRONT) GLES20.GL_FRONT else GLES20.GL_BACK)
        }

        val cm = item.appearance?.compositingMode
        if (depthBufferEnabled && (cm?.depthTestEnable ?: true)) {
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        } else {
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        }
        GLES20.glDepthMask(cm?.depthWriteEnable ?: true)

        val blending = cm?.blending ?: M3gConstants.CM_REPLACE
        when (blending) {
            M3gConstants.CM_ALPHA -> {
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            }
            M3gConstants.CM_ALPHA_ADD -> {
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
            }
            M3gConstants.CM_MODULATE -> {
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_DST_COLOR, GLES20.GL_ZERO)
            }
            M3gConstants.CM_MODULATE_X2 -> {
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_DST_COLOR, GLES20.GL_SRC_COLOR)
            }
            else -> GLES20.glDisable(GLES20.GL_BLEND)
        }

        if (cm != null && (cm.depthOffsetFactor != 0f || cm.depthOffsetUnits != 0f)) {
            GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL)
            GLES20.glPolygonOffset(cm.depthOffsetFactor, cm.depthOffsetUnits)
        } else {
            GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL)
        }

        val vCount = vb.vertexCount.coerceAtLeast(1)
        val posBuf = obtainPosBuffer(vCount * 3)
        val scale = vb.positionScale
        val bx = vb.positionBias[0]; val by = vb.positionBias[1]; val bz = vb.positionBias[2]
        for (v in 0 until vCount) {
            posBuf.put(posArr.getRawFloat(v, 0) * scale + bx)
            posBuf.put(posArr.getRawFloat(v, 1) * scale + by)
            posBuf.put(if (posArr.componentCount >= 3) posArr.getRawFloat(v, 2) * scale + bz else 0f)
        }
        posBuf.flip()
        GLES20.glEnableVertexAttribArray(loc.aPosition)
        GLES20.glVertexAttribPointer(loc.aPosition, 3, GLES20.GL_FLOAT, false, 0, posBuf)

        val normArr = vb.normals
        if (normArr != null) {
            val normBuf = obtainNormBuffer(vCount * 3)
            for (v in 0 until vCount) {
                val nx = normArr.getRawFloat(v, 0)
                val ny = normArr.getRawFloat(v, 1)
                val nz = if (normArr.componentCount >= 3) normArr.getRawFloat(v, 2) else 0f
                val l = sqrt(nx * nx + ny * ny + nz * nz)
                if (l > 1e-5f) {
                    normBuf.put(nx / l); normBuf.put(ny / l); normBuf.put(nz / l)
                } else {
                    normBuf.put(0f); normBuf.put(0f); normBuf.put(1f)
                }
            }
            normBuf.flip()
            GLES20.glEnableVertexAttribArray(loc.aNormal)
            GLES20.glVertexAttribPointer(loc.aNormal, 3, GLES20.GL_FLOAT, false, 0, normBuf)
        } else {
            GLES20.glDisableVertexAttribArray(loc.aNormal)
            GLES20.glVertexAttrib3f(loc.aNormal, 0f, 0f, 1f)
        }

        val colArr = vb.colors
        if (colArr != null) {
            val cb = obtainColBuffer(vCount * 4)
            for (v in 0 until vCount) {
                cb.put(colArr.getUnsignedByte(v, 0) / 255f)
                cb.put(colArr.getUnsignedByte(v, 1) / 255f)
                cb.put(colArr.getUnsignedByte(v, 2) / 255f)
                cb.put(if (colArr.componentCount >= 4) colArr.getUnsignedByte(v, 3) / 255f else 1f)
            }
            cb.flip()
            GLES20.glEnableVertexAttribArray(loc.aColor)
            GLES20.glVertexAttribPointer(loc.aColor, 4, GLES20.GL_FLOAT, false, 0, cb)
        } else {
            GLES20.glDisableVertexAttribArray(loc.aColor)
            val dc = vb.defaultColor
            val rawA = (dc ushr 24) and 0xFF
            val a = if (rawA == 0 && blending == M3gConstants.CM_REPLACE && (dc and 0x00FFFFFF) != 0) 1f else rawA / 255f
            GLES20.glVertexAttrib4f(
                loc.aColor,
                ((dc ushr 16) and 0xFF) / 255f,
                ((dc ushr 8) and 0xFF) / 255f,
                (dc and 0xFF) / 255f,
                a
            )
        }

        val tex0 = item.appearance?.textures?.getOrNull(0)
        val tcArr = vb.texCoords[0]
        if (tex0 != null && tcArr != null) {
            val tcb = obtainTcBuffer(vCount * 2)
            val ts = vb.texCoordScales[0]
            val tbx = vb.texCoordBiases[0][0]
            val tby = vb.texCoordBiases[0][1]
            for (v in 0 until vCount) {
                tcb.put(tcArr.getRawFloat(v, 0) * ts + tbx)
                tcb.put(tcArr.getRawFloat(v, 1) * ts + tby)
            }
            tcb.flip()
            GLES20.glEnableVertexAttribArray(loc.aTexCoord)
            GLES20.glVertexAttribPointer(loc.aTexCoord, 2, GLES20.GL_FLOAT, false, 0, tcb)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, getOrUploadTexture(tex0))
            GLES20.glUniform1i(loc.uTexture, 0)
            GLES20.glUniform1i(loc.uHasTex, 1)
            GLES20.glUniform1i(loc.uTexMode, tex0.blending)
            tex0.getCompositeTransform(texScratch)
            GLES20.glUniformMatrix4fv(loc.uTexMatrix, 1, false, texScratch.toColumnMajor(colMajorScratch), 0)
        } else {
            GLES20.glDisableVertexAttribArray(loc.aTexCoord)
            GLES20.glVertexAttrib2f(loc.aTexCoord, 0f, 0f)
            GLES20.glUniform1i(loc.uHasTex, 0)
        }

        val mat = item.appearance?.material
        GLES20.glUniform1i(loc.uUseLighting, if (mat != null) 1 else 0)
        if (mat != null) {
            setColorUniform3Loc(loc.uMatAmbient, mat.ambientColor)
            setColorUniform4Loc(loc.uMatDiffuse, mat.diffuseColor)
            setColorUniform3Loc(loc.uMatEmissive, mat.emissiveColor)
            GLES20.glUniform1i(loc.uVertexColorTrack, if (mat.vertexColorTracking) 1 else 0)
        }
        GLES20.glUniform1f(loc.uAlphaFactor, item.alphaFactor)
        GLES20.glUniform1f(loc.uAlphaThreshold, cm?.alphaThreshold ?: 0f)

        var ambR = 0.25f; var ambG = 0.25f; var ambB = 0.25f
        var dirX = 0.3f; var dirY = 0.7f; var dirZ = 0.6f
        var dirR = 0.85f; var dirG = 0.85f; var dirB = 0.85f
        for ((l, lTransform) in lights) {
            val lr = ((l.color ushr 16) and 0xFF) / 255f * l.intensity
            val lg = ((l.color ushr 8) and 0xFF) / 255f * l.intensity
            val lb = (l.color and 0xFF) / 255f * l.intensity
            if (l.mode == M3gConstants.LIGHT_AMBIENT) {
                ambR += lr; ambG += lg; ambB += lb
            } else {
                lvScratch.set(viewMatrix)
                lvScratch.postMultiply(lTransform)
                lvScratch.transformPoint(0f, 0f, -1f, lightTmpVec)
                lvScratch.transformPoint(0f, 0f, 0f, lightOrigVec)
                val dx = -(lightTmpVec[0] - lightOrigVec[0])
                val dy = -(lightTmpVec[1] - lightOrigVec[1])
                val dz = -(lightTmpVec[2] - lightOrigVec[2])
                val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f)
                dirX = dx / len; dirY = dy / len; dirZ = dz / len
                dirR = lr; dirG = lg; dirB = lb
            }
        }
        GLES20.glUniform3f(loc.uLightAmbient, ambR, ambG, ambB)
        GLES20.glUniform3f(loc.uLightDir, dirX, dirY, dirZ)
        GLES20.glUniform3f(loc.uLightColor, dirR, dirG, dirB)

        val fog = item.appearance?.fog
        if (fog != null) {
            GLES20.glUniform1i(loc.uFogMode, fog.mode)
            setColorUniform3Loc(loc.uFogColor, fog.color)
            GLES20.glUniform3f(loc.uFogParams, fog.nearDistance, fog.farDistance, fog.density)
        } else {
            GLES20.glUniform1i(loc.uFogMode, 0)
        }

        val idxBuf = obtainIdxBuffer(triIndices.size)
        for (idx in triIndices) idxBuf.put(idx.toShort())
        idxBuf.flip()

        GLES20.glDrawElements(GLES20.GL_TRIANGLES, triIndices.size, GLES20.GL_UNSIGNED_SHORT, idxBuf)
    }

    private fun drawExistingBitmapBackdropGl(bmp: Bitmap) {
        val loc = locs ?: return
        if (programId == 0 || bmp.isRecycled) return
        if (backdropTexId == 0) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            backdropTexId = ids[0]
        }
        if (backdropTexId == 0) return
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, backdropTexId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)

        GLES20.glUseProgram(programId)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUniformMatrix4fv(loc.uMvpMatrix, 1, false, identFloat16, 0)
        GLES20.glUniformMatrix4fv(loc.uMvMatrix, 1, false, identFloat16, 0)
        GLES20.glUniformMatrix4fv(loc.uTexMatrix, 1, false, identFloat16, 0)
        GLES20.glUniform1i(loc.uTexture, 0)
        GLES20.glUniform1i(loc.uUseLighting, 0)
        GLES20.glUniform1i(loc.uFogMode, 0)
        GLES20.glUniform1i(loc.uHasTex, 1)
        GLES20.glUniform1i(loc.uTexMode, M3gConstants.FUNC_REPLACE)
        GLES20.glUniform1f(loc.uAlphaFactor, 1f)
        GLES20.glUniform1f(loc.uAlphaThreshold, 0f)

        val quadPos = (scratchQuadPosBuf ?: allocFloatBuffer(12).also { scratchQuadPosBuf = it }).apply {
            clear()
            put(floatArrayOf(-1f, -1f, 0.999f, 1f, -1f, 0.999f, -1f, 1f, 0.999f, 1f, 1f, 0.999f))
            flip()
        }
        val quadTc = (scratchQuadTcBuf ?: allocFloatBuffer(8).also { scratchQuadTcBuf = it }).apply {
            clear()
            put(floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f))
            flip()
        }
        GLES20.glEnableVertexAttribArray(loc.aPosition)
        GLES20.glVertexAttribPointer(loc.aPosition, 3, GLES20.GL_FLOAT, false, 0, quadPos)
        GLES20.glDisableVertexAttribArray(loc.aNormal)
        GLES20.glVertexAttrib3f(loc.aNormal, 0f, 0f, 1f)
        GLES20.glDisableVertexAttribArray(loc.aColor)
        GLES20.glVertexAttrib4f(loc.aColor, 1f, 1f, 1f, 1f)
        GLES20.glEnableVertexAttribArray(loc.aTexCoord)
        GLES20.glVertexAttribPointer(loc.aTexCoord, 2, GLES20.GL_FLOAT, false, 0, quadTc)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDepthMask(true)
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
    }

    private fun drawBackgroundQuadGl(bgImg: M3gImage2D) {
        val loc = locs ?: return
        if (programId == 0) return
        GLES20.glUseProgram(programId)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUniformMatrix4fv(loc.uMvpMatrix, 1, false, identFloat16, 0)
        GLES20.glUniformMatrix4fv(loc.uMvMatrix, 1, false, identFloat16, 0)
        GLES20.glUniformMatrix4fv(loc.uTexMatrix, 1, false, identFloat16, 0)
        GLES20.glUniform1i(loc.uTexture, 0)
        GLES20.glUniform1i(loc.uUseLighting, 0)
        GLES20.glUniform1i(loc.uFogMode, 0)
        GLES20.glUniform1i(loc.uHasTex, 1)
        GLES20.glUniform1i(loc.uTexMode, M3gConstants.FUNC_REPLACE)
        GLES20.glUniform1f(loc.uAlphaFactor, 1f)
        GLES20.glUniform1f(loc.uAlphaThreshold, 0f)

        val tex = M3gTexture2D(bgImg)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, getOrUploadTexture(tex))

        val quadPos = (scratchQuadPosBuf ?: allocFloatBuffer(12).also { scratchQuadPosBuf = it }).apply {
            clear()
            put(floatArrayOf(-1f, -1f, 0.999f, 1f, -1f, 0.999f, -1f, 1f, 0.999f, 1f, 1f, 0.999f))
            flip()
        }
        val quadTc = (scratchQuadTcBuf ?: allocFloatBuffer(8).also { scratchQuadTcBuf = it }).apply {
            clear()
            put(floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f))
            flip()
        }
        GLES20.glEnableVertexAttribArray(loc.aPosition)
        GLES20.glVertexAttribPointer(loc.aPosition, 3, GLES20.GL_FLOAT, false, 0, quadPos)
        GLES20.glDisableVertexAttribArray(loc.aNormal)
        GLES20.glVertexAttrib3f(loc.aNormal, 0f, 0f, 1f)
        GLES20.glDisableVertexAttribArray(loc.aColor)
        GLES20.glVertexAttrib4f(loc.aColor, 1f, 1f, 1f, 1f)
        GLES20.glEnableVertexAttribArray(loc.aTexCoord)
        GLES20.glVertexAttribPointer(loc.aTexCoord, 2, GLES20.GL_FLOAT, false, 0, quadTc)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDepthMask(true)
    }

    private fun getOrUploadTexture(tex: M3gTexture2D): Int {
        val img = tex.image
        val cached = texCache[img]
        val texId: Int
        if (cached == null || cached.second != img.version) {
            val id = if (cached != null) cached.first else {
                val ids = IntArray(1)
                GLES20.glGenTextures(1, ids, 0)
                ids[0]
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
            val bmp = img.toBitmap()
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            bmp.recycle()
            texCache[img] = id to img.version
            texId = id
        } else {
            texId = cached.first
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        }
        val filter = if (tex.imageFilter == M3gConstants.FILTER_LINEAR) GLES20.GL_LINEAR else GLES20.GL_NEAREST
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, filter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, filter)
        GLES20.glTexParameteri(
            GLES20.GL_TEXTURE_2D,
            GLES20.GL_TEXTURE_WRAP_S,
            if (tex.wrappingS == M3gConstants.WRAP_CLAMP) GLES20.GL_CLAMP_TO_EDGE else GLES20.GL_REPEAT
        )
        GLES20.glTexParameteri(
            GLES20.GL_TEXTURE_2D,
            GLES20.GL_TEXTURE_WRAP_T,
            if (tex.wrappingT == M3gConstants.WRAP_CLAMP) GLES20.GL_CLAMP_TO_EDGE else GLES20.GL_REPEAT
        )
        return texId
    }

    private fun setColorUniform3Loc(locId: Int, rgb: Int) {
        GLES20.glUniform3f(
            locId,
            ((rgb ushr 16) and 0xFF) / 255f,
            ((rgb ushr 8) and 0xFF) / 255f,
            (rgb and 0xFF) / 255f
        )
    }

    private fun setColorUniform4Loc(locId: Int, argb: Int) {
        val rawA = (argb ushr 24) and 0xFF
        GLES20.glUniform4f(
            locId,
            ((argb ushr 16) and 0xFF) / 255f,
            ((argb ushr 8) and 0xFF) / 255f,
            (argb and 0xFF) / 255f,
            if (rawA == 0 && (argb and 0x00FFFFFF) != 0) 1f else rawA / 255f
        )
    }

    private fun obtainPosBuffer(floats: Int): FloatBuffer {
        val cur = scratchPosBuf
        val buf = if (cur != null && cur.capacity() >= floats) cur else allocFloatBuffer(maxOf(floats, 512)).also { scratchPosBuf = it }
        buf.clear()
        return buf
    }

    private fun obtainNormBuffer(floats: Int): FloatBuffer {
        val cur = scratchNormBuf
        val buf = if (cur != null && cur.capacity() >= floats) cur else allocFloatBuffer(maxOf(floats, 512)).also { scratchNormBuf = it }
        buf.clear()
        return buf
    }

    private fun obtainColBuffer(floats: Int): FloatBuffer {
        val cur = scratchColBuf
        val buf = if (cur != null && cur.capacity() >= floats) cur else allocFloatBuffer(maxOf(floats, 512)).also { scratchColBuf = it }
        buf.clear()
        return buf
    }

    private fun obtainTcBuffer(floats: Int): FloatBuffer {
        val cur = scratchTcBuf
        val buf = if (cur != null && cur.capacity() >= floats) cur else allocFloatBuffer(maxOf(floats, 512)).also { scratchTcBuf = it }
        buf.clear()
        return buf
    }

    private fun obtainIdxBuffer(shorts: Int): ShortBuffer {
        val cur = scratchIdxBuf
        val buf = if (cur != null && cur.capacity() >= shorts) cur else ByteBuffer.allocateDirect(maxOf(shorts, 512) * 2).order(ByteOrder.nativeOrder()).asShortBuffer().also { scratchIdxBuf = it }
        buf.clear()
        return buf
    }

    private fun allocFloatBuffer(floats: Int): FloatBuffer =
        ByteBuffer.allocateDirect(floats * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    private fun buildM3gShaderProgram(): Int {
        val vs = """
            uniform mat4 uMvpMatrix;
            uniform mat4 uMvMatrix;
            uniform mat4 uTexMatrix;
            attribute vec3 aPosition;
            attribute vec3 aNormal;
            attribute vec4 aColor;
            attribute vec2 aTexCoord;
            varying vec4 vColor;
            varying vec2 vTexCoord;
            varying vec3 vNormalView;
            varying float vViewDist;
            vec3 safeNorm(vec3 v) {
                float len = length(v);
                return (len > 0.0001) ? (v / len) : vec3(0.0, 0.0, 1.0);
            }
            void main() {
                vec4 p = vec4(aPosition, 1.0);
                vec4 vp = uMvMatrix * p;
                vViewDist = length(vp.xyz);
                vNormalView = safeNorm(mat3(uMvMatrix) * aNormal);
                vColor = aColor;
                vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
                gl_Position = uMvpMatrix * p;
            }
        """.trimIndent()
        val fs = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform sampler2D uTexture;
            uniform int uHasTex;
            uniform int uTexMode;
            uniform int uUseLighting;
            uniform int uVertexColorTrack;
            uniform vec3 uMatAmbient;
            uniform vec4 uMatDiffuse;
            uniform vec3 uMatEmissive;
            uniform vec3 uLightAmbient;
            uniform vec3 uLightDir;
            uniform vec3 uLightColor;
            uniform float uAlphaFactor;
            uniform float uAlphaThreshold;
            uniform int uFogMode;
            uniform vec3 uFogColor;
            uniform vec3 uFogParams;
            varying vec4 vColor;
            varying vec2 vTexCoord;
            varying vec3 vNormalView;
            varying float vViewDist;
            vec3 safeNormFrag(vec3 v) {
                float len = length(v);
                return (len > 0.0001) ? (v / len) : vec3(0.0, 0.0, 1.0);
            }
            void main() {
                vec4 baseCol = vColor;
                if (uUseLighting != 0) {
                    vec3 amb = (uVertexColorTrack != 0) ? vColor.rgb : uMatAmbient;
                    vec4 diff = (uVertexColorTrack != 0) ? vColor : uMatDiffuse;
                    float ndl = max(dot(safeNormFrag(vNormalView), safeNormFrag(uLightDir)), 0.0);
                    vec3 lit = uMatEmissive + amb * uLightAmbient + diff.rgb * uLightColor * ndl;
                    baseCol = vec4(clamp(lit, 0.0, 1.0), diff.a);
                }
                if (uHasTex != 0) {
                    vec4 tc = texture2D(uTexture, vTexCoord);
                    if (uTexMode == 228) {
                        baseCol = tc;
                    } else if (uTexMode == 224) {
                        baseCol = vec4(clamp(baseCol.rgb + tc.rgb, 0.0, 1.0), baseCol.a);
                    } else {
                        baseCol = baseCol * tc;
                    }
                }
                baseCol.a *= uAlphaFactor;
                if (baseCol.a < uAlphaThreshold) discard;
                if (uFogMode == 81) {
                    float f = clamp((uFogParams.y - vViewDist) / max(uFogParams.y - uFogParams.x, 0.001), 0.0, 1.0);
                    baseCol.rgb = mix(uFogColor, baseCol.rgb, f);
                } else if (uFogMode == 80) {
                    float f = clamp(exp(-uFogParams.z * vViewDist), 0.0, 1.0);
                    baseCol.rgb = mix(uFogColor, baseCol.rgb, f);
                }
                gl_FragColor = baseCol;
            }
        """.trimIndent()
        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, vs)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fs)
        if (vShader == 0 || fShader == 0) return 0
        val prog = GLES20.glCreateProgram()
        if (prog == 0) return 0
        GLES20.glAttachShader(prog, vShader)
        GLES20.glAttachShader(prog, fShader)
        GLES20.glLinkProgram(prog)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == GLES20.GL_FALSE) {
            GLES20.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        if (s == 0) return 0
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == GLES20.GL_FALSE) {
            GLES20.glDeleteShader(s)
            return 0
        }
        return s
    }

    fun release() {
        runCatching {
            if (!eglUnavailable && eglDisplay != null && eglDisplay !== EGL14.EGL_NO_DISPLAY) {
                glExecutor.submit {
                    val texIds = texCache.values.map { it.first }.toIntArray()
                    if (texIds.isNotEmpty()) GLES20.glDeleteTextures(texIds.size, texIds, 0)
                    texCache.clear()
                    if (backdropTexId != 0) {
                        GLES20.glDeleteTextures(1, intArrayOf(backdropTexId), 0)
                        backdropTexId = 0
                    }
                    if (programId != 0) {
                        GLES20.glDeleteProgram(programId)
                        programId = 0
                        locs = null
                    }
                    if (eglSurface != null && eglSurface !== EGL14.EGL_NO_SURFACE) {
                        EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                        EGL14.eglDestroySurface(eglDisplay, eglSurface)
                        eglSurface = null
                    }
                    if (eglContext != null && eglContext !== EGL14.EGL_NO_CONTEXT) {
                        EGL14.eglDestroyContext(eglDisplay, eglContext)
                        eglContext = null
                    }
                    EGL14.eglTerminate(eglDisplay)
                    eglDisplay = null
                }.get()
            }
            queuedCommands.clear()
            frameExistingBitmap = null
            readbackByteBuf = null
            scratchPosBuf = null
            scratchNormBuf = null
            scratchColBuf = null
            scratchTcBuf = null
            scratchIdxBuf = null
            scratchQuadPosBuf = null
            scratchQuadTcBuf = null
            softwareFallback?.release()
            glExecutor.shutdownNow()
        }
    }
}

/**
 * Deterministic Z-buffered perspective software 3D rasterizer used automatically
 * when EGL hardware context cannot be acquired (e.g. headless Robolectric unit tests).
 */
private class M3gSoftwareRasterizer(val width: Int, val height: Int) {
    private val pixels = IntArray(width * height)
    private val zBuffer = FloatArray(width * height) { Float.MAX_VALUE }
    private var bitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

    fun beginFrame(existingBitmap: Bitmap?, depthEnabled: Boolean) {
        if (existingBitmap != null && existingBitmap.width == width && existingBitmap.height == height) {
            existingBitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        }
        if (depthEnabled) zBuffer.fill(Float.MAX_VALUE)
    }

    fun clear(bg: M3gBackground?, depthEnabled: Boolean) {
        if (bg == null || bg.colorClearEnable) {
            val c = (bg?.color ?: 0x00000000) or (if ((bg?.color ?: 0) ushr 24 == 0) 0xFF000000.toInt() else 0)
            pixels.fill(c)
        }
        val bgImg = bg?.image
        if (bgImg != null && bg.colorClearEnable) {
            for (y in 0 until height) {
                val sy = (y * bgImg.height) / height
                for (x in 0 until width) {
                    val sx = (x * bgImg.width) / width
                    pixels[y * width + x] = bgImg.argbPixels[sy * bgImg.width + sx]
                }
            }
        }
        if ((bg?.depthClearEnable ?: true) && depthEnabled) {
            zBuffer.fill(Float.MAX_VALUE)
        }
    }

    fun drawMeshSubmesh(
        item: RenderItem,
        viewMatrix: M3gTransform,
        projMatrix: M3gTransform,
        lights: List<Pair<M3gLight, M3gTransform>>,
        depthBufferEnabled: Boolean
    ) {
        val vb = item.vb
        val posArr = vb.positions ?: return
        val tris = item.ib.getTriangleIndices()
        if (tris.isEmpty()) return

        val mv = M3gTransform().apply { set(viewMatrix); postMultiply(item.modelMatrix) }
        val mvp = M3gTransform().apply { set(projMatrix); postMultiply(mv) }

        val vCount = vb.vertexCount
        val sx = FloatArray(vCount)
        val sy = FloatArray(vCount)
        val sz = FloatArray(vCount)
        val sw = FloatArray(vCount)
        val tmp = FloatArray(4)

        val scale = vb.positionScale
        val bx = vb.positionBias[0]; val by = vb.positionBias[1]; val bz = vb.positionBias[2]

        for (i in 0 until vCount) {
            val px = posArr.getRawFloat(i, 0) * scale + bx
            val py = posArr.getRawFloat(i, 1) * scale + by
            val pz = (if (posArr.componentCount >= 3) posArr.getRawFloat(i, 2) else 0f) * scale + bz
            mvp.transformPoint(px, py, pz, tmp)
            sw[i] = tmp[3]
            val invW = if (abs(tmp[3]) > 1e-4f) 1f / tmp[3] else 1f
            sx[i] = (tmp[0] * invW * 0.5f + 0.5f) * width
            sy[i] = (0.5f - tmp[1] * invW * 0.5f) * height
            sz[i] = tmp[2] * invW
        }

        val mat = item.appearance?.material
        val diffuse = mat?.diffuseColor ?: vb.defaultColor
        val tex = item.appearance?.textures?.getOrNull(0)
        val tcArr = vb.texCoords[0]
        val tcScale = vb.texCoordScales[0]
        val tcBx = vb.texCoordBiases[0][0]
        val tcBy = vb.texCoordBiases[0][1]

        // Simple directional diffuse term
        var lightBoost = if (lights.isEmpty() || mat == null) 1f else 0.45f
        for ((l, _) in lights) {
            if (l.mode == M3gConstants.LIGHT_AMBIENT) lightBoost += 0.35f * l.intensity
            else lightBoost += 0.55f * l.intensity
        }
        lightBoost = lightBoost.coerceIn(0.25f, 1.3f)

        val cm = item.appearance?.compositingMode
        val depthTest = depthBufferEnabled && (cm?.depthTestEnable ?: true)
        val depthWrite = cm?.depthWriteEnable ?: true

        var t = 0
        while (t + 2 < tris.size) {
            val i0 = tris[t]; val i1 = tris[t + 1]; val i2 = tris[t + 2]
            t += 3
            if (i0 !in 0 until vCount || i1 !in 0 until vCount || i2 !in 0 until vCount) continue
            if (sw[i0] <= 0.02f || sw[i1] <= 0.02f || sw[i2] <= 0.02f) continue

            val x0 = sx[i0]; val y0 = sy[i0]; val z0 = sz[i0]
            val x1 = sx[i1]; val y1 = sy[i1]; val z1 = sz[i1]
            val x2 = sx[i2]; val y2 = sy[i2]; val z2 = sz[i2]

            val area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0)
            if (abs(area) < 0.01f) continue

            val minX = minOf(x0, x1, x2).toInt().coerceIn(0, width - 1)
            val maxX = maxOf(x0, x1, x2).toInt().coerceIn(0, width - 1)
            val minY = minOf(y0, y1, y2).toInt().coerceIn(0, height - 1)
            val maxY = maxOf(y0, y1, y2).toInt().coerceIn(0, height - 1)

            val c0 = vb.colors?.let { packVertexColor(it, i0) } ?: diffuse
            val c1 = vb.colors?.let { packVertexColor(it, i1) } ?: diffuse
            val c2 = vb.colors?.let { packVertexColor(it, i2) } ?: diffuse

            val invArea = 1f / area
            for (py in minY..maxY) {
                val pyf = py + 0.5f
                val rowOff = py * width
                for (px in minX..maxX) {
                    val pxf = px + 0.5f
                    val w0 = ((x1 - pxf) * (y2 - pyf) - (x2 - pxf) * (y1 - pyf)) * invArea
                    val w1 = ((x2 - pxf) * (y0 - pyf) - (x0 - pxf) * (y2 - pyf)) * invArea
                    val w2 = 1f - w0 - w1
                    if (w0 < -0.001f || w1 < -0.001f || w2 < -0.001f) continue

                    val depth = w0 * z0 + w1 * z1 + w2 * z2
                    val idx = rowOff + px
                    if (depthTest && depth >= zBuffer[idx]) continue

                    var r = ((((c0 ushr 16) and 0xFF) * w0 + ((c1 ushr 16) and 0xFF) * w1 + ((c2 ushr 16) and 0xFF) * w2) * lightBoost).toInt().coerceIn(0, 255)
                    var g = ((((c0 ushr 8) and 0xFF) * w0 + ((c1 ushr 8) and 0xFF) * w1 + ((c2 ushr 8) and 0xFF) * w2) * lightBoost).toInt().coerceIn(0, 255)
                    var b = (((c0 and 0xFF) * w0 + (c1 and 0xFF) * w1 + (c2 and 0xFF) * w2) * lightBoost).toInt().coerceIn(0, 255)

                    if (tex != null && tcArr != null) {
                        val u = (tcArr.getRawFloat(i0, 0) * w0 + tcArr.getRawFloat(i1, 0) * w1 + tcArr.getRawFloat(i2, 0) * w2) * tcScale + tcBx
                        val v = (tcArr.getRawFloat(i0, 1) * w0 + tcArr.getRawFloat(i1, 1) * w1 + tcArr.getRawFloat(i2, 1) * w2) * tcScale + tcBy
                        val img = tex.image
                        val tx = (((u % 1f) + 1f) % 1f * (img.width - 1)).toInt().coerceIn(0, img.width - 1)
                        val ty = (((v % 1f) + 1f) % 1f * (img.height - 1)).toInt().coerceIn(0, img.height - 1)
                        val tp = img.argbPixels[ty * img.width + tx]
                        if (tex.blending == M3gConstants.FUNC_REPLACE) {
                            r = (tp ushr 16) and 0xFF
                            g = (tp ushr 8) and 0xFF
                            b = tp and 0xFF
                        } else {
                            r = (r * ((tp ushr 16) and 0xFF)) / 255
                            g = (g * ((tp ushr 8) and 0xFF)) / 255
                            b = (b * (tp and 0xFF)) / 255
                        }
                    }

                    pixels[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    if (depthWrite) zBuffer[idx] = depth
                }
            }
        }
    }

    private fun packVertexColor(arr: M3gVertexArray, v: Int): Int {
        val r = arr.getUnsignedByte(v, 0)
        val g = arr.getUnsignedByte(v, 1)
        val b = arr.getUnsignedByte(v, 2)
        val a = if (arr.componentCount >= 4) arr.getUnsignedByte(v, 3) else 255
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    fun finishPixels(): IntArray = pixels

    fun release() {
        runCatching { bitmap.recycle() }
    }
}
