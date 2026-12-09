package javax.microedition.m3g;

import com.example.j2me.m3g.M3gTransform;

public class Transform {
    public final M3gTransform peer;

    public Transform() {
        this.peer = new M3gTransform();
    }

    public Transform(Transform transform) {
        this.peer = new M3gTransform();
        if (transform != null) {
            this.peer.set(transform.peer);
        }
    }

    public void setIdentity() { peer.setIdentity(); }
    public void set(Transform transform) { if (transform != null) peer.set(transform.peer); }
    public void set(float[] matrix) { if (matrix != null) peer.set(matrix); }
    public void get(float[] matrix) { if (matrix != null) peer.get(matrix); }
    public void invert() { peer.invert(); }
    public void transpose() { peer.transpose(); }
    public void postMultiply(Transform transform) { if (transform != null) peer.postMultiply(transform.peer); }
    public void postScale(float sx, float sy, float sz) { peer.postScale(sx, sy, sz); }
    public void postTranslate(float tx, float ty, float tz) { peer.postTranslate(tx, ty, tz); }
    public void postRotate(float angle, float ax, float ay, float az) { peer.postRotate(angle, ax, ay, az); }
    public void postRotateQuat(float qx, float qy, float qz, float qw) { peer.postRotateQuat(qx, qy, qz, qw); }

    public void transform(float[] vectors) {
        if (vectors != null) peer.transformPoints(vectors);
    }

    public void transform(VertexArray in, float[] out, boolean W) {
        if (in == null || out == null) return;
        int n = in.getVertexCount();
        float[] tmp = new float[4];
        for (int i = 0; i < n && (i * 4 + 3) < out.length; i++) {
            float x = in.getRawFloat(i, 0);
            float y = in.getRawFloat(i, 1);
            float z = in.getComponentCount() >= 3 ? in.getRawFloat(i, 2) : 0f;
            peer.transformPoint(x, y, z, tmp);
            out[i * 4] = tmp[0];
            out[i * 4 + 1] = tmp[1];
            out[i * 4 + 2] = tmp[2];
            out[i * 4 + 3] = W ? tmp[3] : 1f;
        }
    }
}
