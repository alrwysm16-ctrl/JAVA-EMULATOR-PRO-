package com.example.j2me.midp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.abs

class MidpFont(val face: Int, val fontStyle: Int, val size: Int) {
    val paint: Paint = Paint().apply {
        isAntiAlias = false
        textSize = when (size) {
            8 -> 11f  // SIZE_SMALL
            16 -> 17f // SIZE_LARGE
            else -> 14f // SIZE_MEDIUM
        }
        val baseTypeface = when (face) {
            32 -> Typeface.MONOSPACE
            64 -> Typeface.SANS_SERIF
            else -> Typeface.DEFAULT
        }
        val tfStyle = when {
            (fontStyle and 1) != 0 && (fontStyle and 2) != 0 -> Typeface.BOLD_ITALIC
            (fontStyle and 1) != 0 -> Typeface.BOLD
            (fontStyle and 2) != 0 -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        typeface = Typeface.create(baseTypeface, tfStyle)
    }

    val height: Int
        get() {
            val fm = paint.fontMetricsInt
            return (fm.descent - fm.ascent).coerceAtLeast(10)
        }

    val baselinePosition: Int
        get() = (-paint.fontMetricsInt.ascent).coerceAtLeast(8)

    fun stringWidth(str: String): Int = paint.measureText(str).toInt()
    fun charWidth(c: Char): Int = paint.measureText(c.toString()).toInt()
    fun charsWidth(chars: CharArray, offset: Int, length: Int): Int {
        if (offset < 0 || length <= 0 || offset >= chars.size) return 0
        val safeLen = length.coerceAtMost(chars.size - offset)
        return paint.measureText(chars, offset, safeLen).toInt()
    }
}

class MidpImage(val bitmap: Bitmap, val isMutable: Boolean) {
    val width: Int get() = bitmap.width
    val height: Int get() = bitmap.height

    fun getGraphics(): MidpGraphics {
        return MidpGraphics(bitmap)
    }

    companion object {
        fun createTransformed(
            src: MidpImage,
            xSrc: Int,
            ySrc: Int,
            width: Int,
            height: Int,
            transform: Int
        ): MidpImage {
            val sx = xSrc.coerceIn(0, (src.width - 1).coerceAtLeast(0))
            val sy = ySrc.coerceIn(0, (src.height - 1).coerceAtLeast(0))
            val sw = width.coerceIn(1, (src.width - sx).coerceAtLeast(1))
            val sh = height.coerceIn(1, (src.height - sy).coerceAtLeast(1))
            val sub = Bitmap.createBitmap(src.bitmap, sx, sy, sw, sh)
            if (transform == 0) {
                val copy = sub.copy(Bitmap.Config.ARGB_8888, false)
                sub.recycle()
                return MidpImage(copy, false)
            }
            val matrix = MidpGraphics.matrixForMidpTransform(transform)
            val transformed = Bitmap.createBitmap(sub, 0, 0, sw, sh, matrix, false)
            sub.recycle()
            return MidpImage(transformed, false)
        }
    }
}

class MidpGraphics(val bitmap: Bitmap) {
    private val canvas = Canvas(bitmap)
    private val paint = Paint().apply {
        isAntiAlias = false
        color = 0xFF000000.toInt()
        strokeWidth = 1f
    }

    @Volatile
    var hasDrawnAnyContent: Boolean = false

    var translateX: Int = 0
        private set
    var translateY: Int = 0
        private set
    var clipX: Int = 0
        private set
    var clipY: Int = 0
        private set
    var clipW: Int = bitmap.width
        private set
    var clipH: Int = bitmap.height
        private set

    var strokeStyle: Int = 0
        set(value) {
            field = value
            paint.pathEffect = if (value == 1) DashPathEffect(floatArrayOf(2f, 2f), 0f) else null
        }

    var currentFont: MidpFont = MidpFont(0, 0, 0)
    private var currentColor: Int = 0xFF000000.toInt()

    init {
        canvas.save()
    }

    fun setColor(rgb: Int) {
        currentColor = rgb or (0xFF shl 24)
        paint.color = currentColor
    }

    fun setColor(r: Int, g: Int, b: Int) {
        currentColor = (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
        paint.color = currentColor
    }

    fun setGrayScale(value: Int) {
        val g = value.coerceIn(0, 255)
        setColor(g, g, g)
    }

    fun getGrayScale(): Int {
        val r = (currentColor ushr 16) and 0xFF
        val g = (currentColor ushr 8) and 0xFF
        val b = currentColor and 0xFF
        return (r * 30 + g * 59 + b * 11) / 100
    }

    fun setARGBColor(argb: Int) {
        currentColor = argb
        paint.color = argb
    }

    fun getColor(): Int = currentColor and 0x00FFFFFF
    fun getAlphaColor(): Int = currentColor

    fun translate(x: Int, y: Int) {
        translateX += x
        translateY += y
        reapplyClip()
    }

    fun setClip(x: Int, y: Int, w: Int, h: Int) {
        clipX = x
        clipY = y
        clipW = w.coerceAtLeast(0)
        clipH = h.coerceAtLeast(0)
        reapplyClip()
    }

    private fun reapplyClip() {
        canvas.restore()
        canvas.save()
        canvas.clipRect(
            (translateX + clipX).toFloat(),
            (translateY + clipY).toFloat(),
            (translateX + clipX + clipW).toFloat(),
            (translateY + clipY + clipH).toFloat()
        )
    }

    fun clipRect(x: Int, y: Int, w: Int, h: Int) {
        val nx = maxOf(clipX, x)
        val ny = maxOf(clipY, y)
        val nr = minOf(clipX + clipW, x + w)
        val nb = minOf(clipY + clipH, y + h)
        setClip(nx, ny, (nr - nx).coerceAtLeast(0), (nb - ny).coerceAtLeast(0))
    }

    fun fillRect(x: Int, y: Int, w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        hasDrawnAnyContent = true
        paint.style = Paint.Style.FILL
        val left = (x + translateX).toFloat()
        val top = (y + translateY).toFloat()
        canvas.drawRect(left, top, left + w, top + h, paint)
    }

    fun drawRect(x: Int, y: Int, w: Int, h: Int) {
        if (w < 0 || h < 0) return
        hasDrawnAnyContent = true
        paint.style = Paint.Style.STROKE
        val left = (x + translateX).toFloat()
        val top = (y + translateY).toFloat()
        canvas.drawRect(left, top, left + w, top + h, paint)
    }

    private val reusablePath = Path()
    private val reusableArcRectF = RectF()

    fun fillRoundRect(x: Int, y: Int, w: Int, h: Int, arcW: Int, arcH: Int) {
        if (w <= 0 || h <= 0) return
        hasDrawnAnyContent = true
        paint.style = Paint.Style.FILL
        val left = (x + translateX).toFloat()
        val top = (y + translateY).toFloat()
        reusableArcRectF.set(left, top, left + w, top + h)
        canvas.drawRoundRect(reusableArcRectF, arcW / 2f, arcH / 2f, paint)
    }

    fun drawRoundRect(x: Int, y: Int, w: Int, h: Int, arcW: Int, arcH: Int) {
        if (w < 0 || h < 0) return
        hasDrawnAnyContent = true
        paint.style = Paint.Style.STROKE
        val left = (x + translateX).toFloat()
        val top = (y + translateY).toFloat()
        reusableArcRectF.set(left, top, left + w, top + h)
        canvas.drawRoundRect(reusableArcRectF, arcW / 2f, arcH / 2f, paint)
    }

    fun drawLine(x1: Int, y1: Int, x2: Int, y2: Int) {
        hasDrawnAnyContent = true
        paint.style = Paint.Style.STROKE
        canvas.drawLine(
            (x1 + translateX).toFloat(),
            (y1 + translateY).toFloat(),
            (x2 + translateX).toFloat(),
            (y2 + translateY).toFloat(),
            paint
        )
    }

    fun drawArc(x: Int, y: Int, w: Int, h: Int, startAngle: Int, arcAngle: Int) {
        if (w <= 0 || h <= 0) return
        hasDrawnAnyContent = true
        paint.style = Paint.Style.STROKE
        val left = (x + translateX).toFloat()
        val top = (y + translateY).toFloat()
        reusableArcRectF.set(left, top, left + w, top + h)
        canvas.drawArc(
            reusableArcRectF,
            -startAngle.toFloat(),
            -arcAngle.toFloat(),
            false,
            paint
        )
    }

    fun fillArc(x: Int, y: Int, w: Int, h: Int, startAngle: Int, arcAngle: Int) {
        if (w <= 0 || h <= 0) return
        hasDrawnAnyContent = true
        paint.style = Paint.Style.FILL
        val left = (x + translateX).toFloat()
        val top = (y + translateY).toFloat()
        reusableArcRectF.set(left, top, left + w, top + h)
        canvas.drawArc(
            reusableArcRectF,
            -startAngle.toFloat(),
            -arcAngle.toFloat(),
            true,
            paint
        )
    }

    fun fillTriangle(x1: Int, y1: Int, x2: Int, y2: Int, x3: Int, y3: Int) {
        hasDrawnAnyContent = true
        paint.style = Paint.Style.FILL
        reusablePath.rewind()
        reusablePath.moveTo((x1 + translateX).toFloat(), (y1 + translateY).toFloat())
        reusablePath.lineTo((x2 + translateX).toFloat(), (y2 + translateY).toFloat())
        reusablePath.lineTo((x3 + translateX).toFloat(), (y3 + translateY).toFloat())
        reusablePath.close()
        canvas.drawPath(reusablePath, paint)
    }

    fun fillPolygon(xPoints: IntArray, xOffset: Int, yPoints: IntArray, yOffset: Int, nPoints: Int, argbColor: Int) {
        if (nPoints < 3) return
        hasDrawnAnyContent = true
        val oldColor = paint.color
        val oldStyle = paint.style
        paint.color = argbColor
        paint.style = Paint.Style.FILL
        reusablePath.rewind()
        for (i in 0 until nPoints) {
            val xi = xPoints.getOrNull(xOffset + i) ?: break
            val yi = yPoints.getOrNull(yOffset + i) ?: break
            val fx = (xi + translateX).toFloat()
            val fy = (yi + translateY).toFloat()
            if (i == 0) reusablePath.moveTo(fx, fy) else reusablePath.lineTo(fx, fy)
        }
        reusablePath.close()
        canvas.drawPath(reusablePath, paint)
        paint.color = oldColor
        paint.style = oldStyle
    }

    fun drawPolygon(xPoints: IntArray, xOffset: Int, yPoints: IntArray, yOffset: Int, nPoints: Int, argbColor: Int) {
        if (nPoints < 2) return
        hasDrawnAnyContent = true
        val oldColor = paint.color
        val oldStyle = paint.style
        paint.color = argbColor
        paint.style = Paint.Style.STROKE
        reusablePath.rewind()
        for (i in 0 until nPoints) {
            val xi = xPoints.getOrNull(xOffset + i) ?: break
            val yi = yPoints.getOrNull(yOffset + i) ?: break
            val fx = (xi + translateX).toFloat()
            val fy = (yi + translateY).toFloat()
            if (i == 0) reusablePath.moveTo(fx, fy) else reusablePath.lineTo(fx, fy)
        }
        reusablePath.close()
        canvas.drawPath(reusablePath, paint)
        paint.color = oldColor
        paint.style = oldStyle
    }

    fun drawString(str: String, x: Int, y: Int, anchor: Int) {
        if (str.isEmpty()) return
        hasDrawnAnyContent = true
        val textPaint = currentFont.paint
        textPaint.color = currentColor
        val w = textPaint.measureText(str)
        val fm = textPaint.fontMetrics

        var drawX = (x + translateX).toFloat()
        if ((anchor and 8) != 0) drawX -= w // RIGHT
        else if ((anchor and 1) != 0) drawX -= w / 2f // HCENTER

        var drawY = (y + translateY).toFloat()
        when {
            (anchor and 32) != 0 -> drawY -= fm.descent // BOTTOM
            (anchor and 64) != 0 -> {} // BASELINE
            (anchor and 2) != 0 -> drawY -= (fm.ascent + fm.descent) / 2f // VCENTER
            else -> drawY -= fm.ascent // TOP
        }
        canvas.drawText(str, drawX, drawY, textPaint)
    }

    fun drawImage(img: MidpImage, x: Int, y: Int, anchor: Int) {
        hasDrawnAnyContent = true
        var dx = x + translateX
        var dy = y + translateY
        if ((anchor and 8) != 0) dx -= img.width
        else if ((anchor and 1) != 0) dx -= img.width / 2

        if ((anchor and 32) != 0) dy -= img.height
        else if ((anchor and 2) != 0) dy -= img.height / 2

        canvas.drawBitmap(img.bitmap, dx.toFloat(), dy.toFloat(), null)
    }

    private val tmpSrcRect = android.graphics.Rect()
    private val tmpDstRectF = RectF()
    private val tmpBoundsF = RectF()
    private val tmpMatrix = Matrix()
    private var reusableRgbPixels: IntArray = IntArray(0)
    private var reusableRgbBitmap: Bitmap? = null

    fun drawNokiaImage(img: MidpImage, x: Int, y: Int, anchor: Int, manipulation: Int) {
        if (img.bitmap.isRecycled) return
        if (manipulation == 0) {
            drawImage(img, x, y, anchor)
            return
        }
        hasDrawnAnyContent = true
        val flipH = (manipulation and 8192) != 0
        val flipV = (manipulation and 16384) != 0
        val rot = manipulation and 0x1FF
        tmpMatrix.reset()
        if (flipH || flipV) {
            tmpMatrix.postScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f)
        }
        if (rot == 90 || rot == 180 || rot == 270) {
            tmpMatrix.postRotate(-rot.toFloat())
        }
        tmpBoundsF.set(0f, 0f, img.width.toFloat(), img.height.toFloat())
        tmpMatrix.mapRect(tmpBoundsF)
        val outW = abs(tmpBoundsF.width()).toInt().coerceAtLeast(1)
        val outH = abs(tmpBoundsF.height()).toInt().coerceAtLeast(1)
        var dx = x + translateX
        var dy = y + translateY
        if ((anchor and 8) != 0) dx -= outW
        else if ((anchor and 1) != 0) dx -= outW / 2
        if ((anchor and 32) != 0) dy -= outH
        else if ((anchor and 2) != 0) dy -= outH / 2

        canvas.save()
        canvas.translate(dx.toFloat() - tmpBoundsF.left, dy.toFloat() - tmpBoundsF.top)
        canvas.concat(tmpMatrix)
        canvas.drawBitmap(img.bitmap, 0f, 0f, null)
        canvas.restore()
    }

    fun drawRegion(
        src: MidpImage,
        xSrc: Int,
        ySrc: Int,
        width: Int,
        height: Int,
        transform: Int,
        xDest: Int,
        yDest: Int,
        anchor: Int
    ) {
        if (width <= 0 || height <= 0 || src.bitmap.isRecycled) return
        val sx = xSrc.coerceIn(0, src.width)
        val sy = ySrc.coerceIn(0, src.height)
        val sw = width.coerceAtMost(src.width - sx)
        val sh = height.coerceAtMost(src.height - sy)
        if (sw <= 0 || sh <= 0) return
        hasDrawnAnyContent = true

        val (outW, outH) = transformedBounds(sw, sh, transform)
        var dx = xDest + translateX
        var dy = yDest + translateY
        if ((anchor and 8) != 0) dx -= outW
        else if ((anchor and 1) != 0) dx -= outW / 2
        if ((anchor and 32) != 0) dy -= outH
        else if ((anchor and 2) != 0) dy -= outH / 2

        tmpSrcRect.set(sx, sy, sx + sw, sy + sh)
        if (transform == 0) {
            tmpDstRectF.set(dx.toFloat(), dy.toFloat(), (dx + sw).toFloat(), (dy + sh).toFloat())
            canvas.drawBitmap(src.bitmap, tmpSrcRect, tmpDstRectF, null)
            return
        }

        val matrix = matrixForMidpTransform(transform)
        tmpBoundsF.set(0f, 0f, sw.toFloat(), sh.toFloat())
        matrix.mapRect(tmpBoundsF)
        canvas.save()
        canvas.translate(dx.toFloat() - tmpBoundsF.left, dy.toFloat() - tmpBoundsF.top)
        canvas.concat(matrix)
        tmpDstRectF.set(0f, 0f, sw.toFloat(), sh.toFloat())
        canvas.drawBitmap(src.bitmap, tmpSrcRect, tmpDstRectF, null)
        canvas.restore()
    }

    fun drawRGB(
        rgbData: IntArray,
        offset: Int,
        scanlength: Int,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        processAlpha: Boolean
    ) {
        if (width <= 0 || height <= 0 || rgbData.isEmpty()) return
        hasDrawnAnyContent = true
        val needed = width * height
        if (reusableRgbPixels.size < needed) {
            reusableRgbPixels = IntArray(needed)
        }
        val pixels = reusableRgbPixels
        for (row in 0 until height) {
            val rowStart = offset + row * scanlength
            val destRow = row * width
            for (col in 0 until width) {
                val srcIdx = rowStart + col
                val argb = if (srcIdx in rgbData.indices) rgbData[srcIdx] else 0
                pixels[destRow + col] = if (processAlpha) argb else (argb or 0xFF000000.toInt())
            }
        }
        val bmp = reusableRgbBitmap?.takeIf { !it.isRecycled && it.width == width && it.height == height }
            ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                reusableRgbBitmap?.recycle()
                reusableRgbBitmap = it
            }
        bmp.setPixels(pixels, 0, width, 0, 0, width, height)
        canvas.drawBitmap(bmp, (x + translateX).toFloat(), (y + translateY).toFloat(), null)
    }

    fun drawPixelsShort(
        pixels: ShortArray,
        transparency: Boolean,
        offset: Int,
        scanlength: Int,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        manipulation: Int,
        format: Int
    ) {
        if (width <= 0 || height <= 0 || pixels.isEmpty()) return
        val argb = IntArray(width * height)
        for (row in 0 until height) {
            val srcRow = offset + row * scanlength
            for (col in 0 until width) {
                val sIdx = srcRow + col
                val px = if (sIdx in pixels.indices) pixels[sIdx].toInt() and 0xFFFF else 0
                argb[row * width + col] = when (format) {
                    4444 -> {
                        val a = if (transparency) ((px ushr 12) and 0xF) * 17 else 0xFF
                        val r = ((px ushr 8) and 0xF) * 17
                        val g = ((px ushr 4) and 0xF) * 17
                        val b = (px and 0xF) * 17
                        (a shl 24) or (r shl 16) or (g shl 8) or b
                    }
                    555 -> {
                        val a = if (transparency && (px and 0x8000) == 0) 0 else 0xFF
                        val r = ((px ushr 10) and 0x1F) * 255 / 31
                        val g = ((px ushr 5) and 0x1F) * 255 / 31
                        val b = (px and 0x1F) * 255 / 31
                        (a shl 24) or (r shl 16) or (g shl 8) or b
                    }
                    else -> { // 565
                        val r = ((px ushr 11) and 0x1F) * 255 / 31
                        val g = ((px ushr 5) and 0x3F) * 255 / 63
                        val b = (px and 0x1F) * 255 / 31
                        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
        }
        val raw = MidpImage(Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888), false)
        drawNokiaImage(raw, x, y, 20, manipulation)
        raw.bitmap.recycle()
    }

    fun getPixelsInt(
        pixels: IntArray,
        offset: Int,
        scanlength: Int,
        x: Int,
        y: Int,
        width: Int,
        height: Int
    ) {
        if (width <= 0 || height <= 0 || bitmap.isRecycled || pixels.isEmpty()) return
        val sx = (x + translateX).coerceIn(0, bitmap.width)
        val sy = (y + translateY).coerceIn(0, bitmap.height)
        val sw = width.coerceAtMost(bitmap.width - sx)
        val sh = height.coerceAtMost(bitmap.height - sy)
        if (sw <= 0 || sh <= 0) return
        val tmp = IntArray(sw * sh)
        bitmap.getPixels(tmp, 0, sw, sx, sy, sw, sh)
        for (row in 0 until sh) {
            val dstRow = offset + row * scanlength
            for (col in 0 until sw) {
                val di = dstRow + col
                if (di in pixels.indices) pixels[di] = tmp[row * sw + col]
            }
        }
    }

    fun getPixelsShort(
        pixels: IntArray,
        offset: Int,
        scanlength: Int,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        format: Int
    ) {
        if (width <= 0 || height <= 0 || bitmap.isRecycled || pixels.isEmpty()) return
        val sx = (x + translateX).coerceIn(0, bitmap.width)
        val sy = (y + translateY).coerceIn(0, bitmap.height)
        val sw = width.coerceAtMost(bitmap.width - sx)
        val sh = height.coerceAtMost(bitmap.height - sy)
        if (sw <= 0 || sh <= 0) return
        val tmp = IntArray(sw * sh)
        bitmap.getPixels(tmp, 0, sw, sx, sy, sw, sh)
        for (row in 0 until sh) {
            val dstRow = offset + row * scanlength
            for (col in 0 until sw) {
                val di = dstRow + col
                if (di !in pixels.indices) continue
                val argb = tmp[row * sw + col]
                val a = (argb ushr 24) and 0xFF
                val r = (argb ushr 16) and 0xFF
                val g = (argb ushr 8) and 0xFF
                val b = argb and 0xFF
                pixels[di] = when (format) {
                    4444 -> (((a ushr 4) shl 12) or ((r ushr 4) shl 8) or ((g ushr 4) shl 4) or (b ushr 4))
                    555 -> ((if (a >= 128) 0x8000 else 0) or ((r ushr 3) shl 10) or ((g ushr 3) shl 5) or (b ushr 3))
                    else -> (((r ushr 3) shl 11) or ((g ushr 2) shl 5) or (b ushr 3))
                }
            }
        }
    }

    fun copyArea(xSrc: Int, ySrc: Int, w: Int, h: Int, xDest: Int, yDest: Int, anchor: Int) {
        val sx = (xSrc + translateX).coerceIn(0, bitmap.width)
        val sy = (ySrc + translateY).coerceIn(0, bitmap.height)
        val sw = w.coerceAtMost(bitmap.width - sx)
        val sh = h.coerceAtMost(bitmap.height - sy)
        if (sw <= 0 || sh <= 0) return
        val copy = Bitmap.createBitmap(bitmap, sx, sy, sw, sh)
        drawImage(MidpImage(copy, false), xDest, yDest, anchor)
        copy.recycle()
    }

    companion object {
        fun transformedBounds(w: Int, h: Int, transform: Int): Pair<Int, Int> {
            return when (transform) {
                4, 5, 6, 7 -> abs(h) to abs(w)
                else -> abs(w) to abs(h)
            }
        }

        fun matrixForMidpTransform(transform: Int): Matrix {
            val matrix = Matrix()
            when (transform) {
                1 -> matrix.postScale(1f, -1f) // TRANS_MIRROR_ROT180
                2 -> matrix.postScale(-1f, 1f) // TRANS_MIRROR
                3 -> matrix.postRotate(180f) // TRANS_ROT180
                4 -> { // TRANS_MIRROR_ROT270
                    matrix.postScale(-1f, 1f)
                    matrix.postRotate(270f)
                }
                5 -> matrix.postRotate(90f) // TRANS_ROT90
                6 -> matrix.postRotate(270f) // TRANS_ROT270
                7 -> { // TRANS_MIRROR_ROT90
                    matrix.postScale(-1f, 1f)
                    matrix.postRotate(90f)
                }
            }
            return matrix
        }
    }
}
