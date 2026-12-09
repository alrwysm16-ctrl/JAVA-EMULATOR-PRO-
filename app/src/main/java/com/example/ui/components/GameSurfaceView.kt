package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Choreographer
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.ScalingMode
import com.example.j2me.runtime.J2meRuntimeHost
import kotlin.math.floor

/**
 * Hardware-accelerated SurfaceView synchronized with Choreographer on a dedicated render thread.
 * Copies J2meRuntimeHost frames off the main thread, scales via GPU Matrix, applies optional
 * bilinear filtering / scanlines / CRT vignette, and translates touch coordinates back to J2ME space.
 */
@SuppressLint("ViewConstructor")
class GameSurfaceView(
    context: Context,
    private val onPointerDown: (Int, Int) -> Unit = { x, y -> J2meRuntimeHost.sendPointerDown(x, y) },
    private val onPointerDrag: (Int, Int) -> Unit = { x, y -> J2meRuntimeHost.sendPointerDrag(x, y) },
    private val onPointerUp: (Int, Int) -> Unit = { x, y -> J2meRuntimeHost.sendPointerUp(x, y) }
) : SurfaceView(context), SurfaceHolder.Callback {

    @Volatile var scalingMode: ScalingMode = ScalingMode.KEEP_ASPECT
        set(value) { field = value; configDirty = true }
    @Volatile var smoothScaling: Boolean = false
        set(value) { field = value; configDirty = true }
    @Volatile var scanlinesEnabled: Boolean = true
        set(value) { field = value; configDirty = true }
    @Volatile var crtFilterEnabled: Boolean = false
        set(value) { field = value; configDirty = true }
    @Volatile var fpsLimit: Int = 60

    @Volatile private var configDirty = true
    @Volatile private var surfaceReady = false

    private var renderThread: HandlerThread? = null
    private var renderHandler: Handler? = null
    private var choreographer: Choreographer? = null

    private var scratchBitmap: Bitmap? = null
    private var lastDrawnSeq = -1L
    private var lastDrawTimeMs = 0L

    private val destRect = RectF()
    private val drawMatrix = Matrix()
    private val bitmapPaint = Paint()
    private val bgPaint = Paint().apply { color = Color.rgb(4, 2, 10) }
    private val scanlinePaint = Paint().apply {
        color = Color.argb(52, 0, 0, 0)
        strokeWidth = 1.5f
    }
    private val crtPaint = Paint()
    private var crtRadius = -1f

    private var isTouching = false
    private var lastTouchX = -1
    private var lastTouchY = -1

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!surfaceReady) return
            val nowMs = frameTimeNanos / 1_000_000L
            val minIntervalMs = (1000L / fpsLimit.coerceIn(15, 60)).coerceAtLeast(1L)
            val seq = J2meRuntimeHost.frameSequenceId
            if ((seq != lastDrawnSeq || configDirty) && (nowMs - lastDrawTimeMs >= minIntervalMs || configDirty)) {
                drawLatestFrame()
                lastDrawTimeMs = nowMs
            }
            if (surfaceReady) {
                choreographer?.postFrameCallback(this)
            }
        }
    }

    init {
        holder.addCallback(this)
        isFocusable = false
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceReady = true
        lastDrawnSeq = -1L
        configDirty = true
        val thread = HandlerThread("J2ME-Surface-Renderer").apply { start() }
        renderThread = thread
        val handler = Handler(thread.looper)
        renderHandler = handler
        handler.post {
            choreographer = Choreographer.getInstance()
            drawLatestFrame()
            choreographer?.postFrameCallback(frameCallback)
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        configDirty = true
        renderHandler?.post { drawLatestFrame() }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
        val thread = renderThread
        val handler = renderHandler
        renderThread = null
        renderHandler = null
        if (handler != null) {
            handler.post {
                runCatching { choreographer?.removeFrameCallback(frameCallback) }
                choreographer = null
                scratchBitmap?.let { if (!it.isRecycled) it.recycle() }
                scratchBitmap = null
                thread?.quitSafely()
            }
        } else {
            thread?.quitSafely()
        }
    }

    private fun drawLatestFrame() {
        if (!surfaceReady) return
        val h = holder
        if (!h.surface.isValid) return

        val copy = J2meRuntimeHost.copyFrontFrame(scratchBitmap)
        if (copy != null && !copy.isRecycled) {
            scratchBitmap = copy
        }
        val bmp = scratchBitmap ?: return
        if (bmp.isRecycled) return

        lastDrawnSeq = J2meRuntimeHost.frameSequenceId
        configDirty = false

        var canvas: Canvas? = null
        try {
            canvas = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                h.lockHardwareCanvas()
            } else {
                h.lockCanvas()
            }
            if (canvas == null) return

            val vw = canvas.width.toFloat().coerceAtLeast(1f)
            val vh = canvas.height.toFloat().coerceAtLeast(1f)
            val bw = bmp.width.toFloat().coerceAtLeast(1f)
            val bh = bmp.height.toFloat().coerceAtLeast(1f)

            canvas.drawRect(0f, 0f, vw, vh, bgPaint)

            computeDestRect(vw, vh, bw, bh, scalingMode, destRect)
            drawMatrix.reset()
            drawMatrix.setScale(destRect.width() / bw, destRect.height() / bh)
            drawMatrix.postTranslate(destRect.left, destRect.top)

            bitmapPaint.isFilterBitmap = smoothScaling && scalingMode != ScalingMode.PIXEL_PERFECT
            canvas.drawBitmap(bmp, drawMatrix, bitmapPaint)

            if (scanlinesEnabled) {
                var y = destRect.top
                while (y < destRect.bottom) {
                    canvas.drawLine(destRect.left, y, destRect.right, y, scanlinePaint)
                    y += 5f
                }
            }

            if (crtFilterEnabled) {
                val r = maxOf(vw, vh) * 0.72f
                if (crtRadius != r || crtPaint.shader == null) {
                    crtRadius = r
                    crtPaint.shader = RadialGradient(
                        vw / 2f,
                        vh / 2f,
                        r.coerceAtLeast(1f),
                        Color.TRANSPARENT,
                        Color.argb(120, 0, 0, 0),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(destRect, crtPaint)
            }
        } catch (_: Throwable) {
            // Surface destroyed concurrently during lock/unlock
        } finally {
            if (canvas != null) {
                runCatching { h.unlockCanvasAndPost(canvas) }
            }
        }
    }

    private fun computeDestRect(
        vw: Float,
        vh: Float,
        bw: Float,
        bh: Float,
        mode: ScalingMode,
        out: RectF
    ) {
        when (mode) {
            ScalingMode.STRETCH_FULL -> out.set(0f, 0f, vw, vh)
            ScalingMode.FIT_SCREEN, ScalingMode.KEEP_ASPECT -> {
                val s = minOf(vw / bw, vh / bh)
                val dw = bw * s
                val dh = bh * s
                val left = (vw - dw) / 2f
                val top = (vh - dh) / 2f
                out.set(left, top, left + dw, top + dh)
            }
            ScalingMode.PIXEL_PERFECT -> {
                val s = floor(minOf(vw / bw, vh / bh)).coerceAtLeast(1f)
                val dw = minOf(vw, bw * s)
                val dh = minOf(vh, bh * s)
                val left = (vw - dw) / 2f
                val top = (vh - dh) / 2f
                out.set(left, top, left + dw, top + dh)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val w = J2meRuntimeHost.screenWidth.coerceAtLeast(1)
        val h = J2meRuntimeHost.screenHeight.coerceAtLeast(1)
        val dw = destRect.width().takeIf { it > 1f } ?: width.toFloat().coerceAtLeast(1f)
        val dh = destRect.height().takeIf { it > 1f } ?: height.toFloat().coerceAtLeast(1f)
        val left = if (destRect.width() > 1f) destRect.left else 0f
        val top = if (destRect.height() > 1f) destRect.top else 0f

        val nx = (((event.x - left) / dw) * w).toInt().coerceIn(0, w - 1)
        val ny = (((event.y - top) / dh) * h).toInt().coerceIn(0, h - 1)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isTouching = true
                lastTouchX = nx
                lastTouchY = ny
                onPointerDown(nx, ny)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isTouching && (nx != lastTouchX || ny != lastTouchY)) {
                    lastTouchX = nx
                    lastTouchY = ny
                    onPointerDrag(nx, ny)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isTouching) {
                    isTouching = false
                    onPointerUp(nx, ny)
                }
                return true
            }
        }
        return Looper.myLooper() == Looper.getMainLooper() && super.onTouchEvent(event)
    }
}

@Composable
fun GameSurfaceViewport(
    scalingMode: ScalingMode,
    smoothScaling: Boolean,
    scanlinesEnabled: Boolean,
    crtFilterEnabled: Boolean,
    fpsLimit: Int,
    modifier: Modifier = Modifier,
    onPointerDown: (Int, Int) -> Unit,
    onPointerDrag: (Int, Int) -> Unit,
    onPointerUp: (Int, Int) -> Unit
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            GameSurfaceView(ctx, onPointerDown, onPointerDrag, onPointerUp).apply {
                this.scalingMode = scalingMode
                this.smoothScaling = smoothScaling
                this.scanlinesEnabled = scanlinesEnabled
                this.crtFilterEnabled = crtFilterEnabled
                this.fpsLimit = fpsLimit
            }
        },
        update = { view ->
            view.scalingMode = scalingMode
            view.smoothScaling = smoothScaling
            view.scanlinesEnabled = scanlinesEnabled
            view.crtFilterEnabled = crtFilterEnabled
            view.fpsLimit = fpsLimit
        }
    )
}
