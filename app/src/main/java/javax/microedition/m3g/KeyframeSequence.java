package javax.microedition.m3g;

import com.example.j2me.m3g.M3gConstants;
import com.example.j2me.m3g.M3gKeyframeSequence;

public class KeyframeSequence extends Object3D {
    public static final int LINEAR = M3gConstants.KF_LINEAR;
    public static final int SLERP = M3gConstants.KF_SLERP;
    public static final int SPLINE = M3gConstants.KF_SPLINE;
    public static final int SQUAD = M3gConstants.KF_SQUAD;
    public static final int STEP = M3gConstants.KF_STEP;
    public static final int CONSTANT = M3gConstants.KF_CONSTANT;
    public static final int LOOP = M3gConstants.KF_LOOP;

    public KeyframeSequence(int numKeyframes, int numComponents, int interpolation) {
        super(new M3gKeyframeSequence(numKeyframes, numComponents, interpolation));
    }

    protected KeyframeSequence(M3gKeyframeSequence peer) {
        super(peer);
    }

    protected M3gKeyframeSequence kfPeer() {
        return (M3gKeyframeSequence) peer;
    }

    public int getComponentCount() { return kfPeer().getComponentCount(); }
    public int getInterpolationType() { return kfPeer().getInterpolationMode(); }
    public int getKeyframeCount() { return kfPeer().getKeyframeCount(); }
    public int getDuration() { return kfPeer().getDuration(); }
    public void setDuration(int duration) { kfPeer().setDuration(duration); }
    public int getRepeatMode() { return kfPeer().getRepeatMode(); }
    public void setRepeatMode(int mode) { kfPeer().setRepeatMode(mode); }
    public void setKeyframe(int index, int time, float[] value) {
        if (value != null) kfPeer().setKeyframe(index, time, value);
    }
    public int getKeyframe(int index, float[] value) {
        return kfPeer().getKeyframe(index, value);
    }
    public void setValidRange(int first, int last) {
        kfPeer().setValidRangeFirst(first);
        kfPeer().setValidRangeLast(last);
    }
    public int getValidRangeFirst() { return kfPeer().getValidRangeFirst(); }
    public int getValidRangeLast() { return kfPeer().getValidRangeLast(); }
}
