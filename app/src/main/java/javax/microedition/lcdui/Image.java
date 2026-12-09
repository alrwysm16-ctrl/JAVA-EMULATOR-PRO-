package javax.microedition.lcdui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import com.example.j2me.runtime.J2meRuntimeHost;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import javax.microedition.lcdui.game.Sprite;

public class Image {
    private final Bitmap bitmap;
    private final boolean mutable;

    public Image(Bitmap bitmap, boolean mutable) {
        this.bitmap = bitmap;
        this.mutable = mutable;
    }

    public Bitmap getBitmap() {
        return bitmap;
    }

    public int getWidth() {
        return bitmap.getWidth();
    }

    public int getHeight() {
        return bitmap.getHeight();
    }

    public boolean isMutable() {
        return mutable;
    }

    public Graphics getGraphics() {
        if (!mutable) {
            throw new IllegalStateException("Image is immutable");
        }
        return new Graphics(bitmap);
    }

    public void getRGB(int[] rgbData, int offset, int scanlength, int x, int y, int width, int height) {
        if (rgbData == null || width <= 0 || height <= 0) return;
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        int sx = Math.max(0, x);
        int sy = Math.max(0, y);
        int sw = Math.min(width, w - sx);
        int sh = Math.min(height, h - sy);
        if (sw <= 0 || sh <= 0) return;
        bitmap.getPixels(rgbData, offset + (sy - y) * scanlength + (sx - x), scanlength, sx, sy, sw, sh);
    }

    public static Image createImage(int width, int height) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid image size");
        Bitmap bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bmp.eraseColor(0xFFFFFFFF);
        return new Image(bmp, true);
    }

    public static Image createImage(String name) throws IOException {
        if (name == null) throw new NullPointerException("Image name is null");
        byte[] data = J2meRuntimeHost.INSTANCE.readResourceBytes(name, null);
        if (data == null) {
            throw new IOException("Image resource not found: " + name);
        }
        return createImage(data, 0, data.length);
    }

    public static Image createImage(byte[] imageData, int imageOffset, int imageLength) {
        if (imageData == null) throw new NullPointerException("imageData is null");
        Bitmap bmp = BitmapFactory.decodeByteArray(imageData, imageOffset, imageLength);
        if (bmp == null) {
            throw new IllegalArgumentException("Failed to decode image bytes");
        }
        Bitmap copy = bmp.isMutable() ? bmp : bmp.copy(Bitmap.Config.ARGB_8888, true);
        if (copy != bmp) bmp.recycle();
        return new Image(copy, false);
    }

    public static Image createImage(InputStream stream) throws IOException {
        if (stream == null) throw new NullPointerException("stream is null");
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = stream.read(buf)) > 0) {
            baos.write(buf, 0, n);
        }
        byte[] bytes = baos.toByteArray();
        return createImage(bytes, 0, bytes.length);
    }

    public static Image createImage(Image source) {
        if (source == null) throw new NullPointerException("source is null");
        Bitmap copy = source.bitmap.copy(Bitmap.Config.ARGB_8888, false);
        return new Image(copy, false);
    }

    public static Image createImage(Image image, int x, int y, int width, int height, int transform) {
        if (image == null) throw new NullPointerException("image is null");
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid region dimensions");
        int sx = Math.max(0, Math.min(x, image.getWidth() - 1));
        int sy = Math.max(0, Math.min(y, image.getHeight() - 1));
        int sw = Math.max(1, Math.min(width, image.getWidth() - sx));
        int sh = Math.max(1, Math.min(height, image.getHeight() - sy));
        Matrix m = Sprite.matrixForTransform(transform, sw, sh);
        Bitmap cropped = Bitmap.createBitmap(image.bitmap, sx, sy, sw, sh, m, false);
        Bitmap argb = cropped.getConfig() == Bitmap.Config.ARGB_8888 ? cropped : cropped.copy(Bitmap.Config.ARGB_8888, false);
        if (argb != cropped) cropped.recycle();
        return new Image(argb, false);
    }

    public static Image createRGBImage(int[] rgb, int width, int height, boolean processAlpha) {
        if (rgb == null) throw new NullPointerException("rgb is null");
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid dimensions");
        int[] copy = new int[width * height];
        int n = Math.min(rgb.length, copy.length);
        if (processAlpha) {
            System.arraycopy(rgb, 0, copy, 0, n);
        } else {
            for (int i = 0; i < n; i++) {
                copy[i] = rgb[i] | 0xFF000000;
            }
        }
        Bitmap bmp = Bitmap.createBitmap(copy, width, height, Bitmap.Config.ARGB_8888);
        return new Image(bmp, false);
    }
}
