package com.mascotcapsule.micro3d.v3;

public class Effect3D {
    public static final int NORMAL_SHADING = 0;
    public static final int TOON_SHADING = 1;

    private Light light;
    private int shading = NORMAL_SHADING;
    private boolean semiTransparent = false;
    private Texture sphereTexture;
    private int threshold = 128;
    private int toonHigh = 255;
    private int toonLow = 64;

    public Effect3D() {}

    public Effect3D(Light light, int shading, boolean isEnableTrans, Texture tex) {
        this.light = light;
        this.shading = shading;
        this.semiTransparent = isEnableTrans;
        this.sphereTexture = tex;
    }

    public final Light getLight() { return light; }
    public final void setLight(Light light) { this.light = light; }
    public final int getShadingType() { return shading; }
    public final int getShading() { return shading; }
    public final void setShadingType(int shading) { this.shading = shading; }
    public final void setShading(int shading) { this.shading = shading; }
    public final boolean isSemiTransparentEnabled() { return semiTransparent; }
    public final boolean isTransparency() { return semiTransparent; }
    public final void setSemiTransparentEnabled(boolean b) { semiTransparent = b; }
    public final void setTransparency(boolean b) { semiTransparent = b; }
    public final Texture getSphereTexture() { return sphereTexture; }
    public final Texture getSphereMap() { return sphereTexture; }
    public final void setSphereTexture(Texture tex) { sphereTexture = tex; }
    public final void setSphereMap(Texture tex) { sphereTexture = tex; }
    public final int getThreshold() { return threshold; }
    public final void setThreshold(int t) { threshold = t; }
    public final void setThreshold(int threshold, int high, int low) {
        this.threshold = threshold;
        this.toonHigh = high;
        this.toonLow = low;
    }
    public final int getThresholdHigh() { return toonHigh; }
    public final int getToonHigh() { return toonHigh; }
    public final int getThresholdLow() { return toonLow; }
    public final int getToonLow() { return toonLow; }
}
