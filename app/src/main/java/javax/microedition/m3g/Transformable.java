package javax.microedition.m3g;

import com.example.j2me.m3g.M3gTransformable;

public abstract class Transformable extends Object3D {
    protected Transformable(M3gTransformable peer) {
        super(peer);
    }

    protected M3gTransformable tPeer() {
        return (M3gTransformable) peer;
    }

    public void setOrientation(float angle, float ax, float ay, float az) {
        tPeer().setOrientation(angle, ax, ay, az);
    }

    public void preRotate(float angle, float ax, float ay, float az) {
        tPeer().preRotate(angle, ax, ay, az);
    }

    public void postRotate(float angle, float ax, float ay, float az) {
        tPeer().postRotate(angle, ax, ay, az);
    }

    public void getOrientation(float[] angleAxis) {
        if (angleAxis != null && angleAxis.length >= 4) {
            tPeer().getOrientation(angleAxis);
        }
    }

    public void setScale(float sx, float sy, float sz) {
        tPeer().setSx(sx);
        tPeer().setSy(sy);
        tPeer().setSz(sz);
    }

    public void scale(float sx, float sy, float sz) {
        tPeer().setSx(tPeer().getSx() * sx);
        tPeer().setSy(tPeer().getSy() * sy);
        tPeer().setSz(tPeer().getSz() * sz);
    }

    public void getScale(float[] xyz) {
        if (xyz != null && xyz.length >= 3) {
            xyz[0] = tPeer().getSx();
            xyz[1] = tPeer().getSy();
            xyz[2] = tPeer().getSz();
        }
    }

    public void setTranslation(float tx, float ty, float tz) {
        tPeer().setTx(tx);
        tPeer().setTy(ty);
        tPeer().setTz(tz);
    }

    public void translate(float tx, float ty, float tz) {
        tPeer().setTx(tPeer().getTx() + tx);
        tPeer().setTy(tPeer().getTy() + ty);
        tPeer().setTz(tPeer().getTz() + tz);
    }

    public void getTranslation(float[] xyz) {
        if (xyz != null && xyz.length >= 3) {
            xyz[0] = tPeer().getTx();
            xyz[1] = tPeer().getTy();
            xyz[2] = tPeer().getTz();
        }
    }

    public void setTransform(Transform transform) {
        tPeer().setTransform(transform != null ? transform.peer : null);
    }

    public void getTransform(Transform transform) {
        if (transform != null) {
            transform.peer.set(tPeer().getGenericTransform());
        }
    }

    public void getCompositeTransform(Transform transform) {
        if (transform != null) {
            tPeer().getCompositeTransform(transform.peer);
        }
    }
}
