package javax.microedition.m3g;

import com.example.j2me.m3g.M3gConstants;
import com.example.j2me.m3g.M3gMaterial;

public class Material extends Object3D {
    public static final int AMBIENT = M3gConstants.MAT_AMBIENT;
    public static final int DIFFUSE = M3gConstants.MAT_DIFFUSE;
    public static final int EMISSIVE = M3gConstants.MAT_EMISSIVE;
    public static final int SPECULAR = M3gConstants.MAT_SPECULAR;

    public Material() {
        super(new M3gMaterial());
    }

    protected Material(M3gMaterial peer) {
        super(peer);
    }

    protected M3gMaterial mPeer() {
        return (M3gMaterial) peer;
    }

    public void setColor(int target, int ARGB) { mPeer().setColor(target, ARGB); }
    public int getColor(int target) { return mPeer().getColor(target); }
    public void setShininess(float shininess) { mPeer().setShininess(shininess); }
    public float getShininess() { return mPeer().getShininess(); }
    public void setVertexColorTrackingEnable(boolean enable) { mPeer().setVertexColorTracking(enable); }
    public boolean isVertexColorTrackingEnabled() { return mPeer().getVertexColorTracking(); }
}
