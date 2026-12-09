package javax.microedition.m3g;

import com.example.j2me.m3g.M3gBackground;
import com.example.j2me.m3g.M3gCamera;
import com.example.j2me.m3g.M3gWorld;

public class World extends Group {
    public World() {
        super(new M3gWorld());
    }

    protected World(M3gWorld peer) {
        super(peer);
    }

    protected M3gWorld wPeer() {
        return (M3gWorld) peer;
    }

    public void setActiveCamera(Camera camera) {
        wPeer().setActiveCamera(camera != null ? (M3gCamera) camera.peer : null);
    }

    public Camera getActiveCamera() {
        return (Camera) wrap(wPeer().getActiveCamera());
    }

    public void setBackground(Background background) {
        wPeer().setBackground(background != null ? (M3gBackground) background.peer : null);
    }

    public Background getBackground() {
        return (Background) wrap(wPeer().getBackground());
    }
}
