package javax.microedition.m3g;

import com.example.j2me.m3g.M3gRayIntersection;

public class RayIntersection {
    public final M3gRayIntersection peer = new M3gRayIntersection();

    public Node getIntersected() {
        return (Node) Object3D.wrap(peer.getIntersected());
    }

    public float getDistance() { return peer.getDistance(); }
    public int getSubmeshIndex() { return peer.getSubmeshIndex(); }
    public float getTextureS(int index) { return peer.getTextureS(); }
    public float getTextureT(int index) { return peer.getTextureT(); }
    public float getNormalX() { return peer.getNormalX(); }
    public float getNormalY() { return peer.getNormalY(); }
    public float getNormalZ() { return peer.getNormalZ(); }
    public void getRay(float[] ray) {
        if (ray != null && ray.length >= 6) {
            for (int i = 0; i < 6; i++) ray[i] = 0f;
            ray[5] = -1f;
        }
    }
}
