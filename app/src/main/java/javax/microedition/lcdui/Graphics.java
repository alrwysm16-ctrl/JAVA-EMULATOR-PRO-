package javax.microedition.lcdui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import javax.microedition.lcdui.game.Sprite;

public class Graphics {
    public static final int HCENTER = 1;
    public static final int VCENTER = 2;
    public static final int LEFT = 4;
    public static final int RIGHT = 8;
    public static final int TOP = 16;
    public static final int BOTTOM = 32;
    public static final int BASELINE = 64;

    public static final int SOLID = 0;
    public static final int DOTTED = 1;

    private final Bitmap bitmap;
    private final Canvas canvas;
    private final Paint paint = new Paint();
    private final Paint bitmapPaint = new Paint();
    private final Paint dottedPaint = new Paint();
    private Font font = Font.getDefaultFont();
    private int color = 0xFF000000;
    private int translateX = 0;
    private int translateY = 0;
    private int clipX = 0;
    private int clipY = 0;
    private int clipW;
    private int clipH;
    private int strokeStyle = SOLID;
    public boolean hasDrawnAnyContent = false;

    public Graphics(Bitmap bitmap) {
        this.bitmap = bitmap;
        this.canvas = new Canvas(bitmap);
        this.clipW = bitmap.getWidth();
        this.clipH = bitmap.getHeight();
        paint.setAntiAlias(false);
        paint.setColor(color);
        bitmapPaint.setFilterBitmap(false);
        dottedPaint.setAntiAlias(false);
        dottedPaint.setPathEffect(new DashPathEffect(new float[]{3f, 3f}, 0f));
    }

    public Bitmap getBitmap() {
        return bitmap;
    }

    public Canvas getCanvas() {
        return canvas;
    }

    public int getColor() { return color & 0x00FFFFFF; }
    public int getAlphaColor() { return color; }
    public int getRedComponent() { return (color >>> 16) & 0xFF; }
    public int getGreenComponent() { return (color >>> 8) & 0xFF; }
    public int getBlueComponent() { return color & 0xFF; }
    public int getGrayScale() {
        int r = getRedComponent();
        int g = getGreenComponent();
        int b = getBlueComponent();
        return (r * 30 + g * 59 + b * 11) / 100;
    }

    public int getDisplayColor(int rgb) {
        return rgb & 0x00FFFFFF;
    }

    public void setColor(int rgb) {
        this.color = 0xFF000000 | (rgb & 0x00FFFFFF);
        paint.setColor(this.color);
    }

    public void setColor(int r, int g, int b) {
        this.color = (0xFF << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
        paint.setColor(this.color);
    }

    public void setARGBColor(int argb) {
        this.color = argb;
        paint.setColor(argb);
    }

    public void setGrayScale(int value) {
        int v = value & 0xFF;
        setColor(v, v, v);
    }

    public Font getFont() { return font; }
    public void setFont(Font font) {
        this.font = (font != null) ? font : Font.getDefaultFont();
    }

    public int getStrokeStyle() { return strokeStyle; }
    public void setStrokeStyle(int style) { this.strokeStyle = style; }

    public int getTranslateX() { return translateX; }
    public int getTranslateY() { return translateY; }

    public void translate(int x, int y) {
        translateX += x;
        translateY += y;
        clipX -= x;
        clipY -= y;
    }

    public int getClipX() { return clipX; }
    public int getClipY() { return clipY; }
    public int getClipWidth() { return clipW; }
    public int getClipHeight() { return clipH; }

    public void setClip(int x, int y, int width, int height) {
        clipX = x;
        clipY = y;
        clipW = Math.max(0, width);
        clipH = Math.max(0, height);
        applyCanvasClip();
    }

    public void clipRect(int x, int y, int width, int height) {
        int x1 = Math.max(clipX, x);
        int y1 = Math.max(clipY, y);
        int x2 = Math.min(clipX + clipW, x + Math.max(0, width));
        int y2 = Math.min(clipY + clipH, y + Math.max(0, height));
        clipX = x1;
        clipY = y1;
        clipW = Math.max(0, x2 - x1);
        clipH = Math.max(0, y2 - y1);
        applyCanvasClip();
    }

    private void applyCanvasClip() {
        canvas.restoreToCount(1);
        canvas.save();
        canvas.clipRect(
            translateX + clipX,
            translateY + clipY,
            translateX + clipX + clipW,
            translateY + clipY + clipH
        );
    }

    private Paint activeStrokePaint() {
        if (strokeStyle == DOTTED) {
            dottedPaint.setColor(color);
            dottedPaint.setStyle(Paint.Style.STROKE);
            dottedPaint.setStrokeWidth(1f);
            return dottedPaint;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        return paint;
    }

    public void fillRect(int x, int y, int width, int height) {
        if (width <= 0 || height <= 0) return;
        hasDrawnAnyContent = true;
        paint.setStyle(Paint.Style.FILL);
        float px = translateX + x;
        float py = translateY + y;
        canvas.drawRect(px, py, px + width, py + height, paint);
    }

    public void drawRect(int x, int y, int width, int height) {
        if (width < 0 || height < 0) return;
        hasDrawnAnyContent = true;
        Paint p = activeStrokePaint();
        float px = translateX + x;
        float py = translateY + y;
        canvas.drawRect(px, py, px + width, py + height, p);
    }

    public void fillRoundRect(int x, int y, int width, int height, int arcWidth, int arcHeight) {
        if (width <= 0 || height <= 0) return;
        hasDrawnAnyContent = true;
        paint.setStyle(Paint.Style.FILL);
        float px = translateX + x;
        float py = translateY + y;
        canvas.drawRoundRect(new RectF(px, py, px + width, py + height), arcWidth / 2f, arcHeight / 2f, paint);
    }

    public void drawRoundRect(int x, int y, int width, int height, int arcWidth, int arcHeight) {
        if (width < 0 || height < 0) return;
        hasDrawnAnyContent = true;
        Paint p = activeStrokePaint();
        float px = translateX + x;
        float py = translateY + y;
        canvas.drawRoundRect(new RectF(px, py, px + width, py + height), arcWidth / 2f, arcHeight / 2f, p);
    }

    public void drawLine(int x1, int y1, int x2, int y2) {
        hasDrawnAnyContent = true;
        Paint p = activeStrokePaint();
        canvas.drawLine(translateX + x1, translateY + y1, translateX + x2, translateY + y2, p);
    }

    public void drawArc(int x, int y, int width, int height, int startAngle, int arcAngle) {
        if (width <= 0 || height <= 0) return;
        hasDrawnAnyContent = true;
        Paint p = activeStrokePaint();
        float px = translateX + x;
        float py = translateY + y;
        canvas.drawArc(new RectF(px, py, px + width, py + height), -startAngle, -arcAngle, false, p);
    }

    public void fillArc(int x, int y, int width, int height, int startAngle, int arcAngle) {
        if (width <= 0 || height <= 0) return;
        hasDrawnAnyContent = true;
        paint.setStyle(Paint.Style.FILL);
        float px = translateX + x;
        float py = translateY + y;
        canvas.drawArc(new RectF(px, py, px + width, py + height), -startAngle, -arcAngle, true, paint);
    }

    public void fillTriangle(int x1, int y1, int x2, int y2, int x3, int y3) {
        hasDrawnAnyContent = true;
        paint.setStyle(Paint.Style.FILL);
        Path path = new Path();
        path.moveTo(translateX + x1, translateY + y1);
        path.lineTo(translateX + x2, translateY + y2);
        path.lineTo(translateX + x3, translateY + y3);
        path.close();
        canvas.drawPath(path, paint);
    }

    public void drawString(String str, int x, int y, int anchor) {
        if (str == null) return;
        hasDrawnAnyContent = true;
        Paint fp = new Paint(font.getPaint());
        fp.setColor(color);
        int textW = font.stringWidth(str);
        int a = (anchor == 0) ? (TOP | LEFT) : anchor;
        float drawX = translateX + x;
        if ((a & HCENTER) != 0) drawX -= textW / 2f;
        else if ((a & RIGHT) != 0) drawX -= textW;

        Paint.FontMetrics fm = fp.getFontMetrics();
        float drawY = translateY + y;
        if ((a & TOP) != 0) drawY -= fm.ascent;
        else if ((a & BOTTOM) != 0) drawY -= fm.descent;
        else if ((a & VCENTER) != 0) drawY -= (fm.ascent + fm.descent) / 2f;
        // BASELINE uses drawY as-is
        canvas.drawText(str, drawX, drawY, fp);
    }

    public void drawSubstring(String str, int offset, int len, int x, int y, int anchor) {
        if (str == null || offset < 0 || len <= 0 || offset + len > str.length()) return;
        drawString(str.substring(offset, offset + len), x, y, anchor);
    }

    public void drawChar(char ch, int x, int y, int anchor) {
        drawString(String.valueOf(ch), x, y, anchor);
    }

    public void drawChars(char[] data, int offset, int length, int x, int y, int anchor) {
        if (data == null || offset < 0 || length <= 0 || offset + length > data.length) return;
        drawString(new String(data, offset, length), x, y, anchor);
    }

    public void drawImage(Image img, int x, int y, int anchor) {
        if (img == null) throw new NullPointerException("Image is null");
        hasDrawnAnyContent = true;
        int w = img.getWidth();
        int h = img.getHeight();
        int a = (anchor == 0) ? (TOP | LEFT) : anchor;
        int dx = translateX + x;
        int dy = translateY + y;
        if ((a & HCENTER) != 0) dx -= w / 2;
        else if ((a & RIGHT) != 0) dx -= w;
        if ((a & VCENTER) != 0) dy -= h / 2;
        else if ((a & BOTTOM) != 0) dy -= h;
        canvas.drawBitmap(img.getBitmap(), dx, dy, bitmapPaint);
    }

    public void drawRegion(
        Image src, int x_src, int y_src, int width, int height,
        int transform, int x_dest, int y_dest, int anchor
    ) {
        if (src == null) throw new NullPointerException("src image is null");
        if (width <= 0 || height <= 0) return;
        hasDrawnAnyContent = true;

        int sx = Math.max(0, Math.min(x_src, src.getWidth() - 1));
        int sy = Math.max(0, Math.min(y_src, src.getHeight() - 1));
        int sw = Math.max(1, Math.min(width, src.getWidth() - sx));
        int sh = Math.max(1, Math.min(height, src.getHeight() - sy));

        boolean swapWH = (transform & Sprite.TRANS_ROT90) != 0 || transform == 4 || transform == 5 || transform == 6 || transform == 7;
        // More exact MIDP Sprite transform dimensions:
        // TRANS_NONE=0, TRANS_MIRROR_ROT180=1, TRANS_MIRROR=2, TRANS_ROT180=3 -> sw x sh
        // TRANS_MIRROR_ROT270=4, TRANS_ROT90=5, TRANS_ROT270=6, TRANS_MIRROR_ROT90=7 -> sh x sw
        boolean rotated = (transform >= 4 && transform <= 7);
        int dw = rotated ? sh : sw;
        int dh = rotated ? sw : sh;

        int a = (anchor == 0) ? (TOP | LEFT) : anchor;
        int dx = translateX + x_dest;
        int dy = translateY + y_dest;
        if ((a & HCENTER) != 0) dx -= dw / 2;
        else if ((a & RIGHT) != 0) dx -= dw;
        if ((a & VCENTER) != 0) dy -= dh / 2;
        else if ((a & BOTTOM) != 0) dy -= dh;

        if (transform == Sprite.TRANS_NONE) {
            canvas.drawBitmap(
                src.getBitmap(),
                new Rect(sx, sy, sx + sw, sy + sh),
                new Rect(dx, dy, dx + sw, dy + sh),
                bitmapPaint
            );
        } else {
            Matrix m = Sprite.matrixForTransform(transform, sw, sh);
            Bitmap sub = Bitmap.createBitmap(src.getBitmap(), sx, sy, sw, sh, m, false);
            canvas.drawBitmap(sub, dx, dy, bitmapPaint);
            if (sub != src.getBitmap()) sub.recycle();
        }
    }

    public void drawRGB(
        int[] rgbData, int offset, int scanlength,
        int x, int y, int width, int height, boolean processAlpha
    ) {
        if (rgbData == null || width <= 0 || height <= 0) return;
        hasDrawnAnyContent = true;
        int[] pixels = new int[width * height];
        for (int row = 0; row < height; row++) {
            int srcOff = offset + row * scanlength;
            for (int col = 0; col < width; col++) {
                int idx = srcOff + col;
                int px = (idx >= 0 && idx < rgbData.length) ? rgbData[idx] : 0;
                pixels[row * width + col] = processAlpha ? px : (px | 0xFF000000);
            }
        }
        Bitmap tmp = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
        canvas.drawBitmap(tmp, translateX + x, translateY + y, bitmapPaint);
        tmp.recycle();
    }

    public void copyArea(int x_src, int y_src, int width, int height, int x_dest, int y_dest, int anchor) {
        if (width <= 0 || height <= 0) return;
        hasDrawnAnyContent = true;
        int sx = Math.max(0, Math.min(translateX + x_src, bitmap.getWidth() - 1));
        int sy = Math.max(0, Math.min(translateY + y_src, bitmap.getHeight() - 1));
        int sw = Math.max(1, Math.min(width, bitmap.getWidth() - sx));
        int sh = Math.max(1, Math.min(height, bitmap.getHeight() - sy));
        Bitmap region = Bitmap.createBitmap(bitmap, sx, sy, sw, sh);
        int a = (anchor == 0) ? (TOP | LEFT) : anchor;
        int dx = translateX + x_dest;
        int dy = translateY + y_dest;
        if ((a & HCENTER) != 0) dx -= sw / 2;
        else if ((a & RIGHT) != 0) dx -= sw;
        if ((a & VCENTER) != 0) dy -= sh / 2;
        else if ((a & BOTTOM) != 0) dy -= sh;
        canvas.drawBitmap(region, dx, dy, null);
        region.recycle();
    }
}
