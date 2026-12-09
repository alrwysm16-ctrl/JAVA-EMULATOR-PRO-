package com.nokia.mid.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

public class DirectGraphicsImp implements DirectGraphics {
    private final Graphics g;
    private final Paint paint = new Paint();

    public DirectGraphicsImp(Graphics g) {
        if (g == null) throw new NullPointerException();
        this.g = g;
        paint.setAntiAlias(false);
    }

    @Override
    public void setARGBColor(int argbColor) {
        g.setARGBColor(argbColor);
    }

    @Override
    public int getAlphaComponent() {
        return (g.getAlphaColor() >>> 24) & 0xFF;
    }

    @Override
    public int getNativePixelFormat() {
        return TYPE_INT_8888_ARGB;
    }

    @Override
    public void drawImage(Image img, int x, int y, int anchor, int manipulation) {
        if (img == null) throw new NullPointerException();
        if (manipulation == 0) {
            g.drawImage(img, x, y, anchor);
            return;
        }
        Bitmap src = img.getBitmap();
        Matrix m = manipulationMatrix(manipulation, src.getWidth(), src.getHeight());
        Bitmap transformed = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, false);
        g.drawImage(new Image(transformed, false), x, y, anchor);
        if (transformed != src) transformed.recycle();
    }

    @Override
    public void drawTriangle(int x1, int y1, int x2, int y2, int x3, int y3, int argbColor) {
        g.hasDrawnAnyContent = true;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        paint.setColor(argbColor);
        Canvas c = new Canvas(g.getBitmap());
        int tx = g.getTranslateX(), ty = g.getTranslateY();
        Path p = new Path();
        p.moveTo(tx + x1, ty + y1);
        p.lineTo(tx + x2, ty + y2);
        p.lineTo(tx + x3, ty + y3);
        p.close();
        c.drawPath(p, paint);
    }

    @Override
    public void fillTriangle(int x1, int y1, int x2, int y2, int x3, int y3, int argbColor) {
        g.setARGBColor(argbColor);
        g.fillTriangle(x1, y1, x2, y2, x3, y3);
    }

    @Override
    public void drawPolygon(int[] xPoints, int xOffset, int[] yPoints, int yOffset, int nPoints, int argbColor) {
        drawPolyInternal(xPoints, xOffset, yPoints, yOffset, nPoints, argbColor, false);
    }

    @Override
    public void fillPolygon(int[] xPoints, int xOffset, int[] yPoints, int yOffset, int nPoints, int argbColor) {
        drawPolyInternal(xPoints, xOffset, yPoints, yOffset, nPoints, argbColor, true);
    }

    private void drawPolyInternal(int[] xp, int xo, int[] yp, int yo, int n, int argbColor, boolean fill) {
        if (xp == null || yp == null || n < 2) return;
        g.hasDrawnAnyContent = true;
        paint.setStyle(fill ? Paint.Style.FILL : Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        paint.setColor(argbColor);
        Path p = new Path();
        int tx = g.getTranslateX(), ty = g.getTranslateY();
        p.moveTo(tx + xp[xo], ty + yp[yo]);
        for (int i = 1; i < n; i++) {
            p.lineTo(tx + xp[xo + i], ty + yp[yo + i]);
        }
        p.close();
        new Canvas(g.getBitmap()).drawPath(p, paint);
    }

    @Override
    public void drawPixels(byte[] pixels, byte[] transparencyMask, int offset, int scanlength,
                           int x, int y, int width, int height, int manipulation, int format) {
        if (pixels == null || width <= 0 || height <= 0) return;
        int[] argb = new int[width * height];
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                int idx = offset + row * scanlength + col;
                int v = (idx >= 0 && idx < pixels.length) ? (pixels[idx] & 0xFF) : 0;
                int alpha = 0xFF;
                if (transparencyMask != null && idx >= 0 && idx < transparencyMask.length && transparencyMask[idx] == 0) {
                    alpha = 0;
                }
                argb[row * width + col] = (alpha << 24) | (v << 16) | (v << 8) | v;
            }
        }
        drawPixels(argb, true, 0, width, x, y, width, height, manipulation, TYPE_INT_8888_ARGB);
    }

    @Override
    public void drawPixels(short[] pixels, boolean transparency, int offset, int scanlength,
                           int x, int y, int width, int height, int manipulation, int format) {
        if (pixels == null || width <= 0 || height <= 0) return;
        int[] argb = new int[width * height];
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                int idx = offset + row * scanlength + col;
                int s = (idx >= 0 && idx < pixels.length) ? (pixels[idx] & 0xFFFF) : 0;
                argb[row * width + col] = shortToArgb(s, format, transparency);
            }
        }
        drawPixels(argb, transparency || format == TYPE_USHORT_4444_ARGB || format == TYPE_USHORT_1555_ARGB,
            0, width, x, y, width, height, manipulation, TYPE_INT_8888_ARGB);
    }

    @Override
    public void drawPixels(int[] pixels, boolean transparency, int offset, int scanlength,
                           int x, int y, int width, int height, int manipulation, int format) {
        if (pixels == null || width <= 0 || height <= 0) return;
        g.hasDrawnAnyContent = true;
        int[] out = new int[width * height];
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                int idx = offset + row * scanlength + col;
                int c = (idx >= 0 && idx < pixels.length) ? pixels[idx] : 0;
                out[row * width + col] = (transparency && format == TYPE_INT_8888_ARGB) ? c : (c | 0xFF000000);
            }
        }
        Bitmap bmp = Bitmap.createBitmap(out, width, height, Bitmap.Config.ARGB_8888);
        if (manipulation != 0) {
            Matrix m = manipulationMatrix(manipulation, width, height);
            Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0, width, height, m, false);
            if (rotated != bmp) bmp.recycle();
            bmp = rotated;
        }
        new Canvas(g.getBitmap()).drawBitmap(bmp, g.getTranslateX() + x, g.getTranslateY() + y, paint);
        bmp.recycle();
    }

    @Override
    public void getPixels(byte[] pixels, byte[] transparencyMask, int offset, int scanlength,
                          int x, int y, int width, int height, int format) {
        if (pixels == null || width <= 0 || height <= 0) return;
        int[] tmp = new int[width * height];
        getPixels(tmp, 0, width, x, y, width, height, TYPE_INT_8888_ARGB);
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                int c = tmp[row * width + col];
                int idx = offset + row * scanlength + col;
                if (idx >= 0 && idx < pixels.length) {
                    int r = (c >>> 16) & 0xFF, gr = (c >>> 8) & 0xFF, b = c & 0xFF;
                    pixels[idx] = (byte) ((r * 30 + gr * 59 + b * 11) / 100);
                    if (transparencyMask != null && idx < transparencyMask.length) {
                        transparencyMask[idx] = (byte) (((c >>> 24) & 0xFF) > 0 ? 1 : 0);
                    }
                }
            }
        }
    }

    @Override
    public void getPixels(short[] pixels, int offset, int scanlength, int x, int y, int width, int height, int format) {
        if (pixels == null || width <= 0 || height <= 0) return;
        int[] tmp = new int[width * height];
        getPixels(tmp, 0, width, x, y, width, height, TYPE_INT_8888_ARGB);
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                int c = tmp[row * width + col];
                int idx = offset + row * scanlength + col;
                if (idx >= 0 && idx < pixels.length) {
                    pixels[idx] = (short) argbToShort(c, format);
                }
            }
        }
    }

    @Override
    public void getPixels(int[] pixels, int offset, int scanlength, int x, int y, int width, int height, int format) {
        if (pixels == null || width <= 0 || height <= 0) return;
        Bitmap bmp = g.getBitmap();
        int sx = Math.max(0, g.getTranslateX() + x);
        int sy = Math.max(0, g.getTranslateY() + y);
        int sw = Math.min(width, bmp.getWidth() - sx);
        int sh = Math.min(height, bmp.getHeight() - sy);
        if (sw <= 0 || sh <= 0) return;
        bmp.getPixels(pixels, offset, scanlength, sx, sy, sw, sh);
    }

    private static int shortToArgb(int s, int format, boolean transparency) {
        switch (format) {
            case TYPE_USHORT_4444_ARGB: {
                int a = transparency ? (((s >>> 12) & 0xF) * 17) : 0xFF;
                int r = ((s >>> 8) & 0xF) * 17;
                int g = ((s >>> 4) & 0xF) * 17;
                int b = (s & 0xF) * 17;
                return (a << 24) | (r << 16) | (g << 8) | b;
            }
            case TYPE_USHORT_444_RGB: {
                int r = ((s >>> 8) & 0xF) * 17;
                int g = ((s >>> 4) & 0xF) * 17;
                int b = (s & 0xF) * 17;
                return (0xFF << 24) | (r << 16) | (g << 8) | b;
            }
            case TYPE_USHORT_1555_ARGB: {
                int a = (transparency && (s & 0x8000) == 0) ? 0 : 0xFF;
                int r = (((s >>> 10) & 0x1F) * 255) / 31;
                int g = (((s >>> 5) & 0x1F) * 255) / 31;
                int b = ((s & 0x1F) * 255) / 31;
                return (a << 24) | (r << 16) | (g << 8) | b;
            }
            default: {
                int r = (((s >>> 11) & 0x1F) * 255) / 31;
                int g = (((s >>> 5) & 0x3F) * 255) / 63;
                int b = ((s & 0x1F) * 255) / 31;
                return (0xFF << 24) | (r << 16) | (g << 8) | b;
            }
        }
    }

    private static int argbToShort(int c, int format) {
        int a = (c >>> 24) & 0xFF;
        int r = (c >>> 16) & 0xFF;
        int g = (c >>> 8) & 0xFF;
        int b = c & 0xFF;
        switch (format) {
            case TYPE_USHORT_4444_ARGB:
                return ((a >>> 4) << 12) | ((r >>> 4) << 8) | ((g >>> 4) << 4) | (b >>> 4);
            case TYPE_USHORT_444_RGB:
                return ((r >>> 4) << 8) | ((g >>> 4) << 4) | (b >>> 4);
            case TYPE_USHORT_1555_ARGB:
                return ((a >= 128 ? 1 : 0) << 15) | ((r >>> 3) << 10) | ((g >>> 3) << 5) | (b >>> 3);
            default:
                return ((r >>> 3) << 11) | ((g >>> 2) << 5) | (b >>> 3);
        }
    }

    private static Matrix manipulationMatrix(int manipulation, int w, int h) {
        Matrix m = new Matrix();
        float sx = (manipulation & FLIP_HORIZONTAL) != 0 ? -1f : 1f;
        float sy = (manipulation & FLIP_VERTICAL) != 0 ? -1f : 1f;
        m.postScale(sx, sy, w / 2f, h / 2f);
        int rot = manipulation & 0x1FFF;
        if (rot == ROTATE_90 || rot == ROTATE_180 || rot == ROTATE_270) {
            m.postRotate(360 - rot, w / 2f, h / 2f);
        }
        return m;
    }
}
