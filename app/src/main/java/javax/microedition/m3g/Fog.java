package javax.microedition.m3g;

import com.example.j2me.m3g.M3gConstants;
import com.example.j2me.m3g.M3gFog;

public class Fog extends Object3D {
    public static final int EXPONENTIAL = M3gConstants.FOG_EXPONENTIAL;
    public static final int LINEAR = M3gConstants.FOG_LINEAR;

    public Fog() {
        super(new M3gFog());
    }

    protected Fog(M3gFog peer) {
        super(peer);
    }

    protected M3gFog fPeer() {
        return (M3gFog) peer;
    }

    public void setMode(int mode) { fPeer().setMode(mode); }
    public int getMode() { return fPeer().getMode(); }
    public void setLinear(float near, float far) {
        fPeer().setNearDistance(near);
        fPeer().setFarDistance(far);
    }
    public float getNearDistance() { return fPeer().getNearDistance(); }
    public float getFarDistance() { return fPeer().getFarDistance(); }
    public void setDensity(float density) { fPeer().setDensity(density); }
    public float getDensity() { return fPeer().getDensity(); }
    public void setColor(int RGB) { fPeer().setColor(RGB); }
    public int getColor() { return fPeer().getColor(); }
}
