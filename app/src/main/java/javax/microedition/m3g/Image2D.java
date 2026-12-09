package javax.microedition.m3g;

import com.example.j2me.m3g.M3gConstants;
import com.example.j2me.m3g.M3gImage2D;
import javax.microedition.lcdui.Image;

public class Image2D extends Object3D {
    public static final int ALPHA = M3gConstants.ALPHA;
    public static final int LUMINANCE = M3gConstants.LUMINANCE;
    public static final int LUMINANCE_ALPHA = M3gConstants.LUMINANCE_ALPHA;
    public static final int RGB = M3gConstants.RGB;
    public static final int RGBA = M3gConstants.RGBA;

    public Image2D(int format, Object image) {
        super(new M3gImage2D(format, (Image) image));
    }

    public Image2D(int format, int width, int height) {
        super(new M3gImage2D(format, width, height, null, null));
    }

    public Image2D(int format, int width, int height, byte[] image) {
        super(new M3gImage2D(format, width, height, image, null));
    }

    public Image2D(int format, int width, int height, byte[] image, byte[] palette) {
        super(new M3gImage2D(format, width, height, image, palette));
    }

    protected Image2D(M3gImage2D peer) {
        super(peer);
    }

    protected M3gImage2D iPeer() {
        return (M3gImage2D) peer;
    }

    public void set(int x, int y, int width, int height, byte[] image) {
        if (image != null) iPeer().setPixels(x, y, width, height, image);
    }

    public boolean isMutable() { return iPeer().isMutable(); }
    public int getFormat() { return iPeer().getFormat(); }
    public int getWidth() { return iPeer().getWidth(); }
    public int getHeight() { return iPeer().getHeight(); }
}
