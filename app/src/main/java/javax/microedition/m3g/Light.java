package javax.microedition.m3g;

import com.example.j2me.m3g.M3gConstants;
import com.example.j2me.m3g.M3gLight;

public class Light extends Node {
    public static final int AMBIENT = M3gConstants.LIGHT_AMBIENT;
    public static final int DIRECTIONAL = M3gConstants.LIGHT_DIRECTIONAL;
    public static final int OMNI = M3gConstants.LIGHT_OMNI;
    public static final int SPOT = M3gConstants.LIGHT_SPOT;

    public Light() {
        super(new M3gLight());
    }

    protected Light(M3gLight peer) {
        super(peer);
    }

    protected M3gLight lPeer() {
        return (M3gLight) peer;
    }

    public int getMode() { return lPeer().getMode(); }
    public void setMode(int mode) { lPeer().setMode(mode); }
    public int getColor() { return lPeer().getColor(); }
    public void setColor(int RGB) { lPeer().setColor(RGB); }
    public float getIntensity() { return lPeer().getIntensity(); }
    public void setIntensity(float intensity) { lPeer().setIntensity(intensity); }
    public void setAttenuation(float constant, float linear, float quadratic) {
        lPeer().setConstantAttenuation(constant);
        lPeer().setLinearAttenuation(linear);
        lPeer().setQuadraticAttenuation(quadratic);
    }
    public float getConstantAttenuation() { return lPeer().getConstantAttenuation(); }
    public float getLinearAttenuation() { return lPeer().getLinearAttenuation(); }
    public float getQuadraticAttenuation() { return lPeer().getQuadraticAttenuation(); }
    public void setSpotAngle(float angle) { lPeer().setSpotAngle(angle); }
    public float getSpotAngle() { return lPeer().getSpotAngle(); }
    public void setSpotExponent(float exponent) { lPeer().setSpotExponent(exponent); }
    public float getSpotExponent() { return lPeer().getSpotExponent(); }
}
