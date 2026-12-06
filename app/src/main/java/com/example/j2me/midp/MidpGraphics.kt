package com.example.j2me.midp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface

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
}

class MidpImage(val bitmap: Bitmap, val isMutable: Boolean) {
    val width: Int get() = bitmap.width
    val height: Int get() = bitmap.height

    fun getGraphics(): MidpGraphics {
        return MidpGraphics(bitmap)
    }
}

class MidpGraphics(val bitmap: Bitmap) {
    private val canvas = Canvas(bitmap)
    private val paint = Paint().apply {
        isAntiAlias = false
        color = 0xFF000000.toInt()
        strokeWidth = 1f
    }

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

    fun setARGBColor(argb: Int) {
        currentColor = argb
        paint.color = argb
    }

    fun getColor(): Int = currentColor and 0x00FFFFFF

    fun translate(x: Int, y: Int) {
        translateX += x
        translateY += y
    }

    fun setClip(x: Int, y: Int, w: Int, h: Int) {
        clipX = x
        clipY = y
        clipW = w.coerceAtLeast(0)
        clipH = h.coerceAtLeast(0)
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
        paint.style = Paint.Style.FILL
        val left = (x + translateX).toFloat()
        val top = (y + translateY).toFloat()
        canvas.drawRect(left, top, left + w, top + h, paint)
    }

    fun drawRect(x: Int, y: Int, w: Int, h: Int) {
        if (w < 0 || h < 0) return
        paint.style = Paint.Style.STROKE
        val left = (x + translateX).toFloat()
        val top = (y + translateY).toFloat()
        canvas.drawRect(left, top, left + w, top + h, paint)
    }

    fun fillRoundRect(x: Int, y: Int, w: Int, h: Int, arcW: Int, arcH: Int) {
        if (w <= 0 || h <= 0) return
        paint.style = Paint.Style.FILL
        val left = (x + translateX).toFloat()
        val top = (y + translateY).toFloat()
        canvas.drawRoundRect(RectF(left, top, left + w, top + h), arcW / 2f, arcH / 2f, paint)
    }

    fun drawRoundRect(x: Int, y: Int, w: Int, h: Int, arcW: Int, arcH: Int) {
        if (w < 0 || h < 0) return
        paint.style = Paint.Style.STROKE
        val left = (x + translateX).toFloat()
        val top = (y + translateY).toFloat()
        canvas.drawRoundRect(RectF(left, top, left + w, top + h), arcW / 2f, arcH / 2f, paint)
    }

    fun drawLine(x1: Int, y1: Int, x2: Int, y2: Int) {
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
        paint.style = Paint.Style.STROKE
        val left = (x + translateX).toFloat()
        val top = (y + translateY).toFloat()
        canvas.drawArc(
            RectF(left, top, left + w, top + h),
            -startAngle.toFloat(),
            -arcAngle.toFloat(),
            false,
            paint
        )
    }

    fun fillArc(x: Int, y: Int, w: Int, h: Int, startAngle: Int, arcAngle: Int) {
        if (w <= 0 || h <= 0) return
        paint.style = Paint.Style.FILL
        val left = (x + translateX).toFloat()
        val top = (y + translateY).toFloat()
        canvas.drawArc(
            RectF(left, top, left + w, top + h),
            -startAngle.toFloat(),
            -arcAngle.toFloat(),
            true,
            paint
        )
    }

    fun fillTriangle(x1: Int, y1: Int, x2: Int, y2: Int, x3: Int, y3: Int) {
        paint.style = Paint.Style.FILL
        val path = Path().apply {
            moveTo((x1 + translateX).toFloat(), (y1 + translateY).toFloat())
            lineTo((x2 + translateX).toFloat(), (y2 + translateY).toFloat())
            lineTo((x3 + translateX).toFloat(), (y3 + translateY).toFloat())
            close()
        }
        canvas.drawPath(path, paint)
    }

    fun drawString(str: String, x: Int, y: Int, anchor: Int) {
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
            else -> drawY -= fm.ascent // TOP (default 16 or 0)
        }
        canvas.drawText(str, drawX, drawY, textPaint)
    }

    fun drawImage(img: MidpImage, x: Int, y: Int, anchor: Int) {
        var dx = x + translateX
        var dy = y + translateY
        if ((anchor and 8) != 0) dx -= img.width
        else if ((anchor and 1) != 0) dx -= img.width / 2

        if ((anchor and 32) != 0) dy -= img.height
        else if ((anchor and 2) != 0) dy -= img.height / 2

        canvas.drawBitmap(img.bitmap, dx.toFloat(), dy.toFloat(), null)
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
        if (width <= 0 || height <= 0) return
        val sx = xSrc.coerceIn(0, src.width)
        val sy = ySrc.coerceIn(0, src.height)
        val sw = width.coerceAtMost(src.width - sx)
        val sh = height.coerceAtMost(src.height - sy)
        if (sw <= 0 || sh <= 0) return

        val sub = Bitmap.createBitmap(src.bitmap, sx, sy, sw, sh)
        val matrix = Matrix()
        var outW = sw
        var outH = sh
        when (transform) {
            1 -> { // TRANS_MIRROR_ROT180
                matrix.postScale(1f, -1f)
            }
            2 -> { // TRANS_MIRROR
                matrix.postScale(-1f, 1f)
            }
            3 -> { // TRANS_ROT180
                matrix.postRotate(180f)
            }
            4 -> { // TRANS_MIRROR_ROT270
                matrix.postScale(-1f, 1f)
                matrix.postRotate(270f)
                outW = sh; outH = sw
            }
            5 -> { // TRANS_ROT90
                matrix.postRotate(90f)
                outW = sh; outH = sw
            }
            6 -> { // TRANS_ROT270
                matrix.postRotate(270f)
                outW = sh; outH = sw
            }
            7 -> { // TRANS_MIRROR_ROT90
                matrix.postScale(-1f, 1f)
                matrix.postRotate(90f)
                outW = sh; outH = sw
            }
        }
        val transformed = if (transform == 0) sub else Bitmap.createBitmap(sub, 0, 0, sw, sh, matrix, false)
        var dx = xDest + translateX
        var dy = yDest + translateY
        if ((anchor and 8) != 0) dx -= outW
        else if ((anchor and 1) != 0) dx -= outW / 2
        if ((anchor and 32) != 0) dy -= outH
        else if ((anchor and 2) != 0) dy -= outH / 2

        canvas.drawBitmap(transformed, dx.toFloat(), dy.toFloat(), null)
        if (transformed !== sub) transformed.recycle()
        sub.recycle()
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
        if (width <= 0 || height <= 0) return
        val colors = if (processAlpha) {
            rgbData
        } else {
            IntArray(rgbData.size) { idx -> rgbData[idx] or 0xFF000000.toInt() }
        }
        val bmp = Bitmap.createBitmap(colors, offset, scanlength, width, height, Bitmap.Config.ARGB_8888)
        canvas.drawBitmap(bmp, (x + translateX).toFloat(), (y + translateY).toFloat(), null)
        bmp.recycle()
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
}
