package javax.microedition.m3g;

import com.example.j2me.m3g.M3gConstants;
import com.example.j2me.m3g.M3gNode;

public abstract class Node extends Transformable {
    public static final int NONE = M3gConstants.NODE_NONE;
    public static final int ORIGIN = M3gConstants.NODE_ORIGIN;
    public static final int X_AXIS = M3gConstants.NODE_X_AXIS;
    public static final int Y_AXIS = M3gConstants.NODE_Y_AXIS;
    public static final int Z_AXIS = M3gConstants.NODE_Z_AXIS;

    protected Node(M3gNode peer) {
        super(peer);
    }

    protected M3gNode nPeer() {
        return (M3gNode) peer;
    }

    public Node getParent() {
        return (Node) wrap(nPeer().getParent());
    }

    public float getAlphaFactor() { return nPeer().getAlphaFactor(); }
    public void setAlphaFactor(float alphaFactor) { nPeer().setAlphaFactor(alphaFactor); }
    public boolean isRenderingEnabled() { return nPeer().getRenderingEnable(); }
    public void setRenderingEnable(boolean enable) { nPeer().setRenderingEnable(enable); }
    public boolean isPickingEnabled() { return nPeer().getPickingEnable(); }
    public void setPickingEnable(boolean enable) { nPeer().setPickingEnable(enable); }
    public int getScope() { return nPeer().getScope(); }
    public void setScope(int scope) { nPeer().setScope(scope); }

    public boolean getTransformTo(Node target, Transform transform) {
        if (target == null || transform == null) return false;
        return nPeer().getTransformTo(target.nPeer(), transform.peer);
    }

    public void setAlignment(Node zRef, int zTarget, Node yRef, int yTarget) {}
    public final void align(Node reference) {}
}
