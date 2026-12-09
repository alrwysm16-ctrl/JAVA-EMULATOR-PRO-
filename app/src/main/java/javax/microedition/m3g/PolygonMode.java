package javax.microedition.m3g;

import com.example.j2me.m3g.M3gConstants;
import com.example.j2me.m3g.M3gPolygonMode;

public class PolygonMode extends Object3D {
    public static final int CULL_BACK = M3gConstants.CULL_BACK;
    public static final int CULL_FRONT = M3gConstants.CULL_FRONT;
    public static final int CULL_NONE = M3gConstants.CULL_NONE;
    public static final int SHADE_FLAT = M3gConstants.SHADE_FLAT;
    public static final int SHADE_SMOOTH = M3gConstants.SHADE_SMOOTH;
    public static final int WINDING_CCW = M3gConstants.WINDING_CCW;
    public static final int WINDING_CW = M3gConstants.WINDING_CW;

    public PolygonMode() {
        super(new M3gPolygonMode());
    }

    protected PolygonMode(M3gPolygonMode peer) {
        super(peer);
    }

    protected M3gPolygonMode pPeer() {
        return (M3gPolygonMode) peer;
    }

    public void setCulling(int mode) { pPeer().setCulling(mode); }
    public int getCulling() { return pPeer().getCulling(); }
    public void setWinding(int mode) { pPeer().setWinding(mode); }
    public int getWinding() { return pPeer().getWinding(); }
    public void setShading(int mode) { pPeer().setShading(mode); }
    public int getShading() { return pPeer().getShading(); }
    public void setTwoSidedLightingEnable(boolean enable) { pPeer().setTwoSidedLighting(enable); }
    public boolean isTwoSidedLightingEnabled() { return pPeer().getTwoSidedLighting(); }
    public void setLocalCameraLightingEnable(boolean enable) { pPeer().setLocalCameraLighting(enable); }
    public boolean isLocalCameraLightingEnabled() { return pPeer().getLocalCameraLighting(); }
    public void setPerspectiveCorrectionEnable(boolean enable) { pPeer().setPerspectiveCorrection(enable); }
    public boolean isPerspectiveCorrectionEnabled() { return pPeer().getPerspectiveCorrection(); }
}
