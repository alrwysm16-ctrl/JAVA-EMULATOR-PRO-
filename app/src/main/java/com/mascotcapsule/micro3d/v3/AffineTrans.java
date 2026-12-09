package com.mascotcapsule.micro3d.v3;

public class AffineTrans {
    public int m00 = 4096, m01 = 0, m02 = 0, m03 = 0;
    public int m10 = 0, m11 = 4096, m12 = 0, m13 = 0;
    public int m20 = 0, m21 = 0, m22 = 4096, m23 = 0;

    public AffineTrans() {}

    public AffineTrans(int m00, int m01, int m02, int m03,
                       int m10, int m11, int m12, int m13,
                       int m20, int m21, int m22, int m23) {
        set(m00, m01, m02, m03, m10, m11, m12, m13, m20, m21, m22, m23);
    }

    public AffineTrans(AffineTrans a) {
        if (a != null) set(a);
    }

    public AffineTrans(int[] a) {
        if (a != null) set(a, 0);
    }

    public AffineTrans(int[][] a) {
        if (a != null && a.length >= 3) {
            m00 = a[0][0]; m01 = a[0][1]; m02 = a[0][2]; m03 = a[0][3];
            m10 = a[1][0]; m11 = a[1][1]; m12 = a[1][2]; m13 = a[1][3];
            m20 = a[2][0]; m21 = a[2][1]; m22 = a[2][2]; m23 = a[2][3];
        }
    }

    public void setIdentity() {
        m00 = 4096; m01 = 0; m02 = 0; m03 = 0;
        m10 = 0; m11 = 4096; m12 = 0; m13 = 0;
        m20 = 0; m21 = 0; m22 = 4096; m23 = 0;
    }

    public void set(int m00, int m01, int m02, int m03,
                    int m10, int m11, int m12, int m13,
                    int m20, int m21, int m22, int m23) {
        this.m00 = m00; this.m01 = m01; this.m02 = m02; this.m03 = m03;
        this.m10 = m10; this.m11 = m11; this.m12 = m12; this.m13 = m13;
        this.m20 = m20; this.m21 = m21; this.m22 = m22; this.m23 = m23;
    }

    public void set(AffineTrans a) {
        if (a == null) throw new NullPointerException();
        set(a.m00, a.m01, a.m02, a.m03,
            a.m10, a.m11, a.m12, a.m13,
            a.m20, a.m21, a.m22, a.m23);
    }

    public void set(int[] a, int offset) {
        if (a == null || offset + 12 > a.length) return;
        set(a[offset], a[offset + 1], a[offset + 2], a[offset + 3],
            a[offset + 4], a[offset + 5], a[offset + 6], a[offset + 7],
            a[offset + 8], a[offset + 9], a[offset + 10], a[offset + 11]);
    }

    public void get(int[] a, int offset) {
        if (a == null || offset + 12 > a.length) return;
        a[offset] = m00; a[offset + 1] = m01; a[offset + 2] = m02; a[offset + 3] = m03;
        a[offset + 4] = m10; a[offset + 5] = m11; a[offset + 6] = m12; a[offset + 7] = m13;
        a[offset + 8] = m20; a[offset + 9] = m21; a[offset + 10] = m22; a[offset + 11] = m23;
    }

    public void mul(AffineTrans a) {
        mul(this, a);
    }

    public void mul(AffineTrans a1, AffineTrans a2) {
        if (a1 == null || a2 == null) throw new NullPointerException();
        int r00 = (int) (((long) a1.m00 * a2.m00 + (long) a1.m01 * a2.m10 + (long) a1.m02 * a2.m20) >> 12);
        int r01 = (int) (((long) a1.m00 * a2.m01 + (long) a1.m01 * a2.m11 + (long) a1.m02 * a2.m21) >> 12);
        int r02 = (int) (((long) a1.m00 * a2.m02 + (long) a1.m01 * a2.m12 + (long) a1.m02 * a2.m22) >> 12);
        int r03 = (int) (((long) a1.m00 * a2.m03 + (long) a1.m01 * a2.m13 + (long) a1.m02 * a2.m23) >> 12) + a1.m03;

        int r10 = (int) (((long) a1.m10 * a2.m00 + (long) a1.m11 * a2.m10 + (long) a1.m12 * a2.m20) >> 12);
        int r11 = (int) (((long) a1.m10 * a2.m01 + (long) a1.m11 * a2.m11 + (long) a1.m12 * a2.m21) >> 12);
        int r12 = (int) (((long) a1.m10 * a2.m02 + (long) a1.m11 * a2.m12 + (long) a1.m12 * a2.m22) >> 12);
        int r13 = (int) (((long) a1.m10 * a2.m03 + (long) a1.m11 * a2.m13 + (long) a1.m12 * a2.m23) >> 12) + a1.m13;

        int r20 = (int) (((long) a1.m20 * a2.m00 + (long) a1.m21 * a2.m10 + (long) a1.m22 * a2.m20) >> 12);
        int r21 = (int) (((long) a1.m20 * a2.m01 + (long) a1.m21 * a2.m11 + (long) a1.m22 * a2.m21) >> 12);
        int r22 = (int) (((long) a1.m20 * a2.m02 + (long) a1.m21 * a2.m12 + (long) a1.m22 * a2.m22) >> 12);
        int r23 = (int) (((long) a1.m20 * a2.m03 + (long) a1.m21 * a2.m13 + (long) a1.m22 * a2.m23) >> 12) + a1.m23;

        set(r00, r01, r02, r03, r10, r11, r12, r13, r20, r21, r22, r23);
    }

    public Vector3D transform(Vector3D v) {
        return transPoint(v);
    }

    public Vector3D transPoint(Vector3D v) {
        if (v == null) throw new NullPointerException();
        int nx = (int) (((long) m00 * v.x + (long) m01 * v.y + (long) m02 * v.z) >> 12) + m03;
        int ny = (int) (((long) m10 * v.x + (long) m11 * v.y + (long) m12 * v.z) >> 12) + m13;
        int nz = (int) (((long) m20 * v.x + (long) m21 * v.y + (long) m22 * v.z) >> 12) + m23;
        return new Vector3D(nx, ny, nz);
    }

    public void setRotationX(int a) { rotationX(a); }
    public void rotationX(int a) {
        double rad = a * (2.0 * Math.PI / 4096.0);
        int c = (int) Math.round(Math.cos(rad) * 4096.0);
        int s = (int) Math.round(Math.sin(rad) * 4096.0);
        set(4096, 0, 0, 0, 0, c, -s, 0, 0, s, c, 0);
    }

    public void setRotationY(int a) { rotationY(a); }
    public void rotationY(int a) {
        double rad = a * (2.0 * Math.PI / 4096.0);
        int c = (int) Math.round(Math.cos(rad) * 4096.0);
        int s = (int) Math.round(Math.sin(rad) * 4096.0);
        set(c, 0, s, 0, 0, 4096, 0, 0, -s, 0, c, 0);
    }

    public void setRotationZ(int a) { rotationZ(a); }
    public void rotationZ(int a) {
        double rad = a * (2.0 * Math.PI / 4096.0);
        int c = (int) Math.round(Math.cos(rad) * 4096.0);
        int s = (int) Math.round(Math.sin(rad) * 4096.0);
        set(c, -s, 0, 0, s, c, 0, 0, 0, 0, 4096, 0);
    }

    public void setRotation(Vector3D v, int a) {
        if (v == null) throw new NullPointerException();
        double len = Math.sqrt((double) v.x * v.x + (double) v.y * v.y + (double) v.z * v.z);
        if (len < 1e-6) {
            setIdentity();
            return;
        }
        double nx = v.x / len, ny = v.y / len, nz = v.z / len;
        double rad = a * (2.0 * Math.PI / 4096.0);
        double c = Math.cos(rad), s = Math.sin(rad), t = 1.0 - c;
        set(
            (int) Math.round((t * nx * nx + c) * 4096),
            (int) Math.round((t * nx * ny - s * nz) * 4096),
            (int) Math.round((t * nx * nz + s * ny) * 4096), 0,
            (int) Math.round((t * nx * ny + s * nz) * 4096),
            (int) Math.round((t * ny * ny + c) * 4096),
            (int) Math.round((t * ny * nz - s * nx) * 4096), 0,
            (int) Math.round((t * nx * nz - s * ny) * 4096),
            (int) Math.round((t * ny * nz + s * nx) * 4096),
            (int) Math.round((t * nz * nz + c) * 4096), 0
        );
    }

    public void lookAt(Vector3D pos, Vector3D look, Vector3D up) {
        setViewTrans(pos, look, up);
    }

    public void setViewTrans(Vector3D pos, Vector3D look, Vector3D up) {
        if (pos == null || look == null || up == null) throw new NullPointerException();
        double lx = look.x, ly = look.y, lz = look.z;
        double lLen = Math.sqrt(lx * lx + ly * ly + lz * lz);
        if (lLen < 1e-6) lLen = 1.0;
        double zx = -lx / lLen, zy = -ly / lLen, zz = -lz / lLen;

        double rx = up.y * zz - up.z * zy;
        double ry = up.z * zx - up.x * zz;
        double rz = up.x * zy - up.y * zx;
        double rLen = Math.sqrt(rx * rx + ry * ry + rz * rz);
        if (rLen < 1e-6) rLen = 1.0;
        rx /= rLen; ry /= rLen; rz /= rLen;

        double ux = zy * rz - zz * ry;
        double uy = zz * rx - zx * rz;
        double uz = zx * ry - zy * rx;

        m00 = (int) Math.round(rx * 4096); m01 = (int) Math.round(ry * 4096); m02 = (int) Math.round(rz * 4096);
        m03 = (int) Math.round(-(rx * pos.x + ry * pos.y + rz * pos.z));
        m10 = (int) Math.round(ux * 4096); m11 = (int) Math.round(uy * 4096); m12 = (int) Math.round(uz * 4096);
        m13 = (int) Math.round(-(ux * pos.x + uy * pos.y + uz * pos.z));
        m20 = (int) Math.round(zx * 4096); m21 = (int) Math.round(zy * 4096); m22 = (int) Math.round(zz * 4096);
        m23 = (int) Math.round(-(zx * pos.x + zy * pos.y + zz * pos.z));
    }
}
