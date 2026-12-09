package javax.microedition.m3g;

import com.example.j2me.m3g.M3gAppearance;
import com.example.j2me.m3g.M3gBackground;
import com.example.j2me.m3g.M3gCamera;
import com.example.j2me.m3g.M3gConstants;
import com.example.j2me.m3g.M3gGraphics3D;
import com.example.j2me.m3g.M3gIndexBuffer;
import com.example.j2me.m3g.M3gLight;
import com.example.j2me.m3g.M3gNode;
import com.example.j2me.m3g.M3gTransform;
import com.example.j2me.m3g.M3gVertexBuffer;
import com.example.j2me.m3g.M3gWorld;
import java.util.Hashtable;

public class Graphics3D {
    public static final int ANTIALIAS = M3gConstants.ANTIALIAS;
    public static final int DITHER = M3gConstants.DITHER;
    public static final int TRUE_COLOR = M3gConstants.TRUE_COLOR;
    public static final int OVERWRITE = M3gConstants.OVERWRITE;

    private static Graphics3D instance;
    private final M3gGraphics3D peer = new M3gGraphics3D();
    private Object boundTarget;

    private Graphics3D() {}

    public static synchronized Graphics3D getInstance() {
        if (instance == null) {
            instance = new Graphics3D();
        }
        return instance;
    }

    public static Hashtable<String, Object> getProperties() {
        Hashtable<String, Object> props = new Hashtable<>();
        props.put("supportAntialiasing", Boolean.TRUE);
        props.put("supportTrueColor", Boolean.TRUE);
        props.put("supportDithering", Boolean.TRUE);
        props.put("supportMipmapping", Boolean.FALSE);
        props.put("supportPerspectiveCorrection", Boolean.TRUE);
        props.put("supportLocalCameraLighting", Boolean.TRUE);
        props.put("maxLights", 8);
        props.put("maxViewportWidth", 1080);
        props.put("maxViewportHeight", 1920);
        props.put("maxViewportDimension", 1920);
        props.put("maxTextureDimension", 1024);
        props.put("maxSpriteCropDimension", 1024);
        props.put("maxTransformsPerVertex", 4);
        props.put("numTextureUnits", 4);
        return props;
    }

    public void bindTarget(Object target) {
        bindTarget(target, true, 0);
    }

    public void bindTarget(Object target, boolean depthBuffer, int hints) {
        this.boundTarget = target;
        Object unwrapped = (target instanceof Image2D) ? ((Image2D) target).peer : target;
        peer.bindTarget(unwrapped, depthBuffer, hints);
    }

    public void releaseTarget() {
        peer.releaseTarget();
        this.boundTarget = null;
    }

    public Object getTarget() {
        return boundTarget;
    }

    public int getHints() { return peer.getHints(); }
    public boolean isDepthBufferEnabled() { return peer.isDepthBufferEnabled(); }

    public void setViewport(int x, int y, int width, int height) {
        peer.setViewport(x, y, width, height);
    }

    public int getViewportX() { return peer.getViewportX(); }
    public int getViewportY() { return peer.getViewportY(); }
    public int getViewportWidth() { return peer.getViewportWidth(); }
    public int getViewportHeight() { return peer.getViewportHeight(); }

    public void setDepthRange(float near, float far) {
        peer.setDepthRange(near, far);
    }

    public float getDepthRangeNear() { return peer.getDepthRangeNear(); }
    public float getDepthRangeFar() { return peer.getDepthRangeFar(); }

    public void clear(Background background) {
        peer.clear(background != null ? (M3gBackground) background.peer : null);
    }

    public void render(World world) {
        if (world != null) peer.render((M3gWorld) world.peer);
    }

    public void render(Node node, Transform transform) {
        if (node != null) {
            peer.render((M3gNode) node.peer, transform != null ? transform.peer : null);
        }
    }

    public void render(VertexBuffer vertices, IndexBuffer triangles, Appearance appearance, Transform transform) {
        render(vertices, triangles, appearance, transform, -1);
    }

    public void render(VertexBuffer vertices, IndexBuffer triangles, Appearance appearance, Transform transform, int scope) {
        if (vertices != null && triangles != null && appearance != null) {
            peer.render(
                (M3gVertexBuffer) vertices.peer,
                (M3gIndexBuffer) triangles.peer,
                (M3gAppearance) appearance.peer,
                transform != null ? transform.peer : null,
                scope
            );
        }
    }

    public void setCamera(Camera camera, Transform transform) {
        peer.setCamera(
            camera != null ? (M3gCamera) camera.peer : null,
            transform != null ? transform.peer : null
        );
    }

    public Camera getCamera(Transform transform) {
        M3gTransform t = transform != null ? transform.peer : null;
        return (Camera) Object3D.wrap(peer.getCamera(t));
    }

    public int addLight(Light light, Transform transform) {
        if (light == null) throw new NullPointerException();
        return peer.addLight((M3gLight) light.peer, transform != null ? transform.peer : null);
    }

    public void resetLights() { peer.resetLights(); }
    public int getLightCount() { return peer.getLightCount(); }

    public Light getLight(int index, Transform transform) {
        return (Light) Object3D.wrap(peer.getLight(index, transform != null ? transform.peer : null));
    }

    public void setLight(int index, Light light, Transform transform) {
        // Best-effort helper
        if (light != null) addLight(light, transform);
    }
}
