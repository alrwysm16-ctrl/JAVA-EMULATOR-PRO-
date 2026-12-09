package javax.microedition.m3g;

import com.example.j2me.m3g.M3gConstants;
import com.example.j2me.m3g.M3gImage2D;
import com.example.j2me.m3g.M3gTexture2D;

public class Texture2D extends Transformable {
    public static final int FILTER_BASE_LEVEL = M3gConstants.FILTER_BASE_LEVEL;
    public static final int FILTER_LINEAR = M3gConstants.FILTER_LINEAR;
    public static final int FILTER_NEAREST = M3gConstants.FILTER_NEAREST;

    public static final int FUNC_ADD = M3gConstants.FUNC_ADD;
    public static final int FUNC_BLEND = M3gConstants.FUNC_BLEND;
    public static final int FUNC_DECAL = M3gConstants.FUNC_DECAL;
    public static final int FUNC_MODULATE = M3gConstants.FUNC_MODULATE;
    public static final int FUNC_REPLACE = M3gConstants.FUNC_REPLACE;

    public static final int WRAP_CLAMP = M3gConstants.WRAP_CLAMP;
    public static final int WRAP_REPEAT = M3gConstants.WRAP_REPEAT;

    public Texture2D(Image2D image) {
        super(new M3gTexture2D((M3gImage2D) image.peer));
    }

    protected Texture2D(M3gTexture2D peer) {
        super(peer);
    }

    protected M3gTexture2D texPeer() {
        return (M3gTexture2D) peer;
    }

    public void setImage(Image2D image) {
        if (image != null) texPeer().setImage((M3gImage2D) image.peer);
    }

    public Image2D getImage() { return (Image2D) wrap(texPeer().getImage()); }

    public void setFiltering(int levelFilter, int imageFilter) {
        texPeer().setLevelFilter(levelFilter);
        texPeer().setImageFilter(imageFilter);
    }
    public int getLevelFilter() { return texPeer().getLevelFilter(); }
    public int getImageFilter() { return texPeer().getImageFilter(); }

    public void setWrapping(int wrapS, int wrapT) {
        texPeer().setWrappingS(wrapS);
        texPeer().setWrappingT(wrapT);
    }
    public int getWrappingS() { return texPeer().getWrappingS(); }
    public int getWrappingT() { return texPeer().getWrappingT(); }

    public void setBlending(int func) { texPeer().setBlending(func); }
    public int getBlending() { return texPeer().getBlending(); }
    public void setBlendColor(int RGB) { texPeer().setBlendColor(RGB); }
    public int getBlendColor() { return texPeer().getBlendColor(); }
}
