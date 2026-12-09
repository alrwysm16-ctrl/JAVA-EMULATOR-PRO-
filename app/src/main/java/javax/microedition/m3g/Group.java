package javax.microedition.m3g;

import com.example.j2me.m3g.M3gGroup;
import com.example.j2me.m3g.M3gNode;

public class Group extends Node {
    public Group() {
        super(new M3gGroup());
    }

    protected Group(M3gGroup peer) {
        super(peer);
    }

    protected M3gGroup gPeer() {
        return (M3gGroup) peer;
    }

    public void addChild(Node child) {
        if (child == null) throw new NullPointerException();
        gPeer().addChild((M3gNode) child.peer);
    }

    public void removeChild(Node child) {
        if (child != null) gPeer().removeChild((M3gNode) child.peer);
    }

    public int getChildCount() {
        return gPeer().getChildCount();
    }

    public Node getChild(int index) {
        return (Node) wrap(gPeer().getChild(index));
    }

    public boolean pick(int scope, float x, float y, Camera camera, RayIntersection ri) {
        return false;
    }

    public boolean pick(int scope, float ox, float oy, float oz, float dx, float dy, float dz, RayIntersection ri) {
        return false;
    }
}
