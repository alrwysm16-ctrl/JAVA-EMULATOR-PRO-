package javax.microedition.m3g;

import com.example.j2me.m3g.M3gAnimationController;
import com.example.j2me.m3g.M3gAnimationTrack;
import com.example.j2me.m3g.M3gConstants;
import com.example.j2me.m3g.M3gKeyframeSequence;

public class AnimationTrack extends Object3D {
    public static final int ALPHA = M3gConstants.ANIM_ALPHA;
    public static final int AMBIENT_COLOR = M3gConstants.ANIM_AMBIENT_COLOR;
    public static final int COLOR = M3gConstants.ANIM_COLOR;
    public static final int CROP = M3gConstants.ANIM_CROP;
    public static final int DENSITY = M3gConstants.ANIM_DENSITY;
    public static final int DIFFUSE_COLOR = M3gConstants.ANIM_DIFFUSE_COLOR;
    public static final int EMISSIVE_COLOR = M3gConstants.ANIM_EMISSIVE_COLOR;
    public static final int FAR_DISTANCE = M3gConstants.ANIM_FAR_DISTANCE;
    public static final int FIELD_OF_VIEW = M3gConstants.ANIM_FIELD_OF_VIEW;
    public static final int INTENSITY = M3gConstants.ANIM_INTENSITY;
    public static final int MORPH_WEIGHTS = M3gConstants.ANIM_MORPH_WEIGHTS;
    public static final int NEAR_DISTANCE = M3gConstants.ANIM_NEAR_DISTANCE;
    public static final int ORIENTATION = M3gConstants.ANIM_ORIENTATION;
    public static final int PICKABILITY = M3gConstants.ANIM_PICKABILITY;
    public static final int SCALE = M3gConstants.ANIM_SCALE;
    public static final int SHININESS = M3gConstants.ANIM_SHININESS;
    public static final int SPECULAR_COLOR = M3gConstants.ANIM_SPECULAR_COLOR;
    public static final int SPOT_ANGLE = M3gConstants.ANIM_SPOT_ANGLE;
    public static final int SPOT_EXPONENT = M3gConstants.ANIM_SPOT_EXPONENT;
    public static final int TRANSLATION = M3gConstants.ANIM_TRANSLATION;
    public static final int VISIBILITY = M3gConstants.ANIM_VISIBILITY;

    public AnimationTrack(KeyframeSequence sequence, int property) {
        super(new M3gAnimationTrack(
            sequence != null ? (M3gKeyframeSequence) sequence.peer : new M3gKeyframeSequence(1, 3, KeyframeSequence.LINEAR),
            property
        ));
    }

    protected AnimationTrack(M3gAnimationTrack peer) {
        super(peer);
    }

    protected M3gAnimationTrack atPeer() {
        return (M3gAnimationTrack) peer;
    }

    public AnimationController getController() {
        return (AnimationController) wrap(atPeer().getController());
    }

    public void setController(AnimationController controller) {
        atPeer().setController(controller != null ? (M3gAnimationController) controller.peer : null);
    }

    public KeyframeSequence getKeyframeSequence() {
        return (KeyframeSequence) wrap(atPeer().getKeyframeSequence());
    }

    public int getTargetProperty() {
        return atPeer().getTargetProperty();
    }
}
