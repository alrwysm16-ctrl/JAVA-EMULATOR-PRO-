package javax.microedition.m3g;

import com.example.j2me.m3g.M3gCamera;
import com.example.j2me.m3g.M3gConstants;

public class Camera extends Node {
    public static final int GENERIC = M3gConstants.CAM_GENERIC;
    public static final int PARALLEL = M3gConstants.CAM_PARALLEL;
    public static final int PERSPECTIVE = M3gConstants.CAM_PERSPECTIVE;

    public Camera() {
        super(new M3gCamera());
    }

    protected Camera(M3gCamera peer) {
        super(peer);
    }

    protected M3gCamera cPeer() {
        return (M3gCamera) peer;
    }

    public void setGeneric(Transform transform) {
        if (transform != null) cPeer().setGeneric(transform.peer);
    }

    public void setParallel(float fovy, float aspectRatio, float near, float far) {
        cPeer().setParallel(fovy, aspectRatio, near, far);
    }

    public void setPerspective(float fovy, float aspectRatio, float near, float far) {
        cPeer().setPerspective(fovy, aspectRatio, near, far);
    }

    public int getProjection(Transform transform) {
        return cPeer().getProjection(transform != null ? transform.peer : null);
    }

    public int getProjection(float[] params) {
        return cPeer().getProjectionParams(params);
    }
}
