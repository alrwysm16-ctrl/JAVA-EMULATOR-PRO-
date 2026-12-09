package com.mascotcapsule.micro3d.v3;

public class Light {
    private Vector3D dir = new Vector3D(0, 0, 4096);
    private int dirIntensity = 4096;
    private int ambIntensity = 1024;

    public Light() {}

    public Light(Vector3D dir, int dirIntensity, int ambIntensity) {
        if (dir != null) this.dir = new Vector3D(dir);
        this.dirIntensity = dirIntensity;
        this.ambIntensity = ambIntensity;
    }

    public final Vector3D getDirection() { return new Vector3D(dir); }
    public final void setDirection(Vector3D v) { if (v != null) this.dir = new Vector3D(v); }
    public final Vector3D getParallelLightDirection() { return getDirection(); }
    public final void setParallelLightDirection(Vector3D v) { setDirection(v); }
    public final int getDirIntensity() { return dirIntensity; }
    public final void setDirIntensity(int v) { dirIntensity = v; }
    public final int getParallelLightIntensity() { return dirIntensity; }
    public final void setParallelLightIntensity(int v) { dirIntensity = v; }
    public final int getAmbIntensity() { return ambIntensity; }
    public final void setAmbIntensity(int v) { ambIntensity = v; }
    public final int getAmbientIntensity() { return ambIntensity; }
    public final void setAmbientIntensity(int v) { ambIntensity = v; }
}
