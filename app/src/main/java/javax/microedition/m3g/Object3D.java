package javax.microedition.m3g;

import com.example.j2me.m3g.*;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

public abstract class Object3D {
    private static final IdentityHashMap<M3gObject3D, Object3D> WRAPPER_MAP = new IdentityHashMap<>();

    protected final M3gObject3D peer;

    protected Object3D(M3gObject3D peer) {
        this.peer = peer;
        registerWrapper(peer, this);
    }

    protected static synchronized void registerWrapper(M3gObject3D peer, Object3D wrapper) {
        if (peer != null && wrapper != null) {
            WRAPPER_MAP.put(peer, wrapper);
        }
    }

    public static synchronized Object3D wrap(M3gObject3D peer) {
        if (peer == null) return null;
        Object3D existing = WRAPPER_MAP.get(peer);
        if (existing != null) return existing;

        if (peer instanceof M3gWorld) return new World((M3gWorld) peer);
        if (peer instanceof M3gGroup) return new Group((M3gGroup) peer);
        if (peer instanceof M3gCamera) return new Camera((M3gCamera) peer);
        if (peer instanceof M3gLight) return new Light((M3gLight) peer);
        if (peer instanceof M3gSkinnedMesh) return new SkinnedMesh((M3gSkinnedMesh) peer);
        if (peer instanceof M3gMesh) return new Mesh((M3gMesh) peer);
        if (peer instanceof M3gSprite3D) return new Sprite3D((M3gSprite3D) peer);
        if (peer instanceof M3gBackground) return new Background((M3gBackground) peer);
        if (peer instanceof M3gImage2D) return new Image2D((M3gImage2D) peer);
        if (peer instanceof M3gTexture2D) return new Texture2D((M3gTexture2D) peer);
        if (peer instanceof M3gMaterial) return new Material((M3gMaterial) peer);
        if (peer instanceof M3gPolygonMode) return new PolygonMode((M3gPolygonMode) peer);
        if (peer instanceof M3gCompositingMode) return new CompositingMode((M3gCompositingMode) peer);
        if (peer instanceof M3gFog) return new Fog((M3gFog) peer);
        if (peer instanceof M3gAppearance) return new Appearance((M3gAppearance) peer);
        if (peer instanceof M3gVertexArray) return new VertexArray((M3gVertexArray) peer);
        if (peer instanceof M3gVertexBuffer) return new VertexBuffer((M3gVertexBuffer) peer);
        if (peer instanceof M3gTriangleStripArray) return new TriangleStripArray((M3gTriangleStripArray) peer);
        if (peer instanceof M3gKeyframeSequence) return new KeyframeSequence((M3gKeyframeSequence) peer);
        if (peer instanceof M3gAnimationController) return new AnimationController((M3gAnimationController) peer);
        if (peer instanceof M3gAnimationTrack) return new AnimationTrack((M3gAnimationTrack) peer);
        return null;
    }

    public M3gObject3D getPeer() { return peer; }

    public int getUserID() { return peer.getUserId(); }
    public void setUserID(int userID) { peer.setUserId(userID); }
    public Object getUserObject() { return peer.getUserObject(); }
    public void setUserObject(Object userObject) { peer.setUserObject(userObject); }

    public final int animate(int time) { return peer.animate(time); }

    public void addAnimationTrack(AnimationTrack animationTrack) {
        if (animationTrack == null) throw new NullPointerException();
        peer.getAnimationTracks().add((M3gAnimationTrack) animationTrack.peer);
    }

    public void removeAnimationTrack(AnimationTrack animationTrack) {
        if (animationTrack != null) {
            peer.getAnimationTracks().remove(animationTrack.peer);
        }
    }

    public int getAnimationTrackCount() {
        return peer.getAnimationTracks().size();
    }

    public AnimationTrack getAnimationTrack(int index) {
        return (AnimationTrack) wrap(peer.getAnimationTracks().get(index));
    }

    public Object3D find(int userID) {
        return wrap(peer.find(userID));
    }

    public int getReferences(Object3D[] references) {
        List<M3gObject3D> list = new ArrayList<>();
        peer.getReferences(list);
        if (references != null) {
            for (int i = 0; i < Math.min(references.length, list.size()); i++) {
                references[i] = wrap(list.get(i));
            }
        }
        return list.size();
    }

    public final Object3D duplicate() {
        return this;
    }
}
