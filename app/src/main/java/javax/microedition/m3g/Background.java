package javax.microedition.m3g;

import com.example.j2me.m3g.M3gBackground;
import com.example.j2me.m3g.M3gConstants;
import com.example.j2me.m3g.M3gImage2D;

public class Background extends Object3D {
    public static final int BORDER = M3gConstants.BG_BORDER;
    public static final int REPEAT = M3gConstants.BG_REPEAT;

    public Background() {
        super(new M3gBackground());
    }

    protected Background(M3gBackground peer) {
        super(peer);
    }

    protected M3gBackground bPeer() {
        return (M3gBackground) peer;
    }

    public void setColorClearEnable(boolean enable) { bPeer().setColorClearEnable(enable); }
    public boolean isColorClearEnabled() { return bPeer().getColorClearEnable(); }
    public void setDepthClearEnable(boolean enable) { bPeer().setDepthClearEnable(enable); }
    public boolean isDepthClearEnabled() { return bPeer().getDepthClearEnable(); }
    public void setColor(int ARGB) { bPeer().setColor(ARGB); }
    public int getColor() { return bPeer().getColor(); }
    public void setImage(Image2D image) { bPeer().setImage(image != null ? (M3gImage2D) image.peer : null); }
    public Image2D getImage() { return (Image2D) wrap(bPeer().getImage()); }
    public void setImageMode(int modeX, int modeY) {
        bPeer().setImageModeX(modeX);
        bPeer().setImageModeY(modeY);
    }
    public int getImageModeX() { return bPeer().getImageModeX(); }
    public int getImageModeY() { return bPeer().getImageModeY(); }
    public void setCrop(int cropX, int cropY, int width, int height) {
        bPeer().setCropX(cropX);
        bPeer().setCropY(cropY);
        bPeer().setCropWidth(width);
        bPeer().setCropHeight(height);
    }
    public int getCropX() { return bPeer().getCropX(); }
    public int getCropY() { return bPeer().getCropY(); }
    public int getCropWidth() { return bPeer().getCropWidth(); }
    public int getCropHeight() { return bPeer().getCropHeight(); }
}
