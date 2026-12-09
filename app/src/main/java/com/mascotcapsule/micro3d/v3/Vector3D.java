package com.mascotcapsule.micro3d.v3;

public class Vector3D {
    public int x;
    public int y;
    public int z;

    public Vector3D() {}

    public Vector3D(int x, int y, int z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public Vector3D(Vector3D v) {
        if (v == null) throw new NullPointerException();
        this.x = v.x;
        this.y = v.y;
        this.z = v.z;
    }

    public final int getX() { return x; }
    public final int getY() { return y; }
    public final int getZ() { return z; }
    public final void setX(int x) { this.x = x; }
    public final void setY(int y) { this.y = y; }
    public final void setZ(int z) { this.z = z; }

    public final void set(int x, int y, int z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public final void set(Vector3D v) {
        if (v == null) throw new NullPointerException();
        this.x = v.x;
        this.y = v.y;
        this.z = v.z;
    }

    public final void unit() {
        double len = Math.sqrt((double) x * x + (double) y * y + (double) z * z);
        if (len > 1e-6) {
            x = (int) Math.round(x * 4096.0 / len);
            y = (int) Math.round(y * 4096.0 / len);
            z = (int) Math.round(z * 4096.0 / len);
        } else {
            x = 0; y = 0; z = 4096;
        }
    }

    public final int innerProduct(Vector3D v) {
        return innerProduct(this, v);
    }

    public static int innerProduct(Vector3D v1, Vector3D v2) {
        if (v1 == null || v2 == null) throw new NullPointerException();
        return v1.x * v2.x + v1.y * v2.y + v1.z * v2.z;
    }

    public final void outerProduct(Vector3D v) {
        Vector3D r = outerProduct(this, v);
        set(r);
    }

    public static Vector3D outerProduct(Vector3D v1, Vector3D v2) {
        if (v1 == null || v2 == null) throw new NullPointerException();
        return new Vector3D(
            v1.y * v2.z - v1.z * v2.y,
            v1.z * v2.x - v1.x * v2.z,
            v1.x * v2.y - v1.y * v2.x
        );
    }
}
