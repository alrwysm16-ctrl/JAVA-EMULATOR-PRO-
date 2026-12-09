package javax.microedition.m3g;

import com.example.j2me.m3g.M3gAnimationController;

public class AnimationController extends Object3D {
    public AnimationController() {
        super(new M3gAnimationController());
    }

    protected AnimationController(M3gAnimationController peer) {
        super(peer);
    }

    protected M3gAnimationController acPeer() {
        return (M3gAnimationController) peer;
    }

    public void setActiveInterval(int start, int end) {
        acPeer().setActiveIntervalStart(start);
        acPeer().setActiveIntervalEnd(end);
    }
    public int getActiveIntervalStart() { return acPeer().getActiveIntervalStart(); }
    public int getActiveIntervalEnd() { return acPeer().getActiveIntervalEnd(); }
    public void setSpeed(float speed, int worldTime) {
        float pos = getPosition(worldTime);
        acPeer().setPosition(pos, worldTime);
        acPeer().setSpeed(speed);
    }
    public float getSpeed() { return acPeer().getSpeed(); }
    public void setPosition(float sequenceTime, int worldTime) {
        acPeer().setPosition(sequenceTime, worldTime);
    }
    public float getPosition(int worldTime) { return acPeer().getPosition(worldTime); }
    public int getRefWorldTime() { return acPeer().getRefWorldTime(); }
    public void setWeight(float weight) { acPeer().setWeight(weight); }
    public float getWeight() { return acPeer().getWeight(); }
}
