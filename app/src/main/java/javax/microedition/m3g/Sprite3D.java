package javax.microedition.m3g;

import com.example.j2me.m3g.M3gAppearance;
import com.example.j2me.m3g.M3gConstants;
import com.example.j2me.m3g.M3gImage2D;
import com.example.j2me.m3g.M3gSprite3D;

public class Sprite3D extends Node {
    public Sprite3D(boolean scaled, Image2D image, Appearance appearance) {
        super(new M3gSprite3D(
            scaled,
            image != null ? (M3gImage2D) image.peer : new M3gImage2D(M3gConstants.RGBA, 1, 1, null, null),
            appearance != null ? (M3gAppearance) appearance.peer : null
        ));
    }

    protected Sprite3D(M3gSprite3D peer) {
        super(peer);
    }

    protected M3gSprite3D sPeer() {
        return (M3gSprite3D) peer;
    }

    public boolean isScaled() { return sPeer().getScaled(); }
    public void setImage(Image2D image) {
        if (image != null) sPeer().setImage((M3gImage2D) image.peer);
    }
    public Image2D getImage() { return (Image2D) wrap(sPeer().getImage()); }
    public void setAppearance(Appearance appearance) {
        sPeer().setAppearance(appearance != null ? (M3gAppearance) appearance.peer : null);
    }
    public Appearance getAppearance() { return (Appearance) wrap(sPeer().getAppearance()); }
    public void setCrop(int cropX, int cropY, int width, int height) {
        M3gSprite3D p = sPeer();
        p.setCropX(cropX);
        p.setCropY(cropY);
        p.setCropWidth(width);
        p.setCropHeight(height);
    }
    public int getCropX() { return sPeer().getCropX(); }
    public int getCropY() { return sPeer().getCropY(); }
    public int getCropWidth() { return sPeer().getCropWidth(); }
    public int getCropHeight() { return sPeer().getCropHeight(); }
}
