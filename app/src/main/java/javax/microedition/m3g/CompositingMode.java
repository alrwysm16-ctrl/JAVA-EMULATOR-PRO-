package javax.microedition.m3g;

import com.example.j2me.m3g.M3gCompositingMode;
import com.example.j2me.m3g.M3gConstants;

public class CompositingMode extends Object3D {
    public static final int ALPHA = M3gConstants.CM_ALPHA;
    public static final int ALPHA_ADD = M3gConstants.CM_ALPHA_ADD;
    public static final int MODULATE = M3gConstants.CM_MODULATE;
    public static final int MODULATE_X2 = M3gConstants.CM_MODULATE_X2;
    public static final int REPLACE = M3gConstants.CM_REPLACE;

    public CompositingMode() {
        super(new M3gCompositingMode());
    }

    protected CompositingMode(M3gCompositingMode peer) {
        super(peer);
    }

    protected M3gCompositingMode cmPeer() {
        return (M3gCompositingMode) peer;
    }

    public void setBlending(int mode) { cmPeer().setBlending(mode); }
    public int getBlending() { return cmPeer().getBlending(); }
    public void setAlphaThreshold(float threshold) { cmPeer().setAlphaThreshold(threshold); }
    public float getAlphaThreshold() { return cmPeer().getAlphaThreshold(); }
    public void setAlphaWriteEnable(boolean enable) { cmPeer().setAlphaWriteEnable(enable); }
    public boolean isAlphaWriteEnabled() { return cmPeer().getAlphaWriteEnable(); }
    public void setColorWriteEnable(boolean enable) { cmPeer().setColorWriteEnable(enable); }
    public boolean isColorWriteEnabled() { return cmPeer().getColorWriteEnable(); }
    public void setDepthWriteEnable(boolean enable) { cmPeer().setDepthWriteEnable(enable); }
    public boolean isDepthWriteEnabled() { return cmPeer().getDepthWriteEnable(); }
    public void setDepthTestEnable(boolean enable) { cmPeer().setDepthTestEnable(enable); }
    public boolean isDepthTestEnabled() { return cmPeer().getDepthTestEnable(); }
    public void setDepthOffset(float factor, float units) {
        cmPeer().setDepthOffsetFactor(factor);
        cmPeer().setDepthOffsetUnits(units);
    }
    public float getDepthOffsetFactor() { return cmPeer().getDepthOffsetFactor(); }
    public float getDepthOffsetUnits() { return cmPeer().getDepthOffsetUnits(); }
}
