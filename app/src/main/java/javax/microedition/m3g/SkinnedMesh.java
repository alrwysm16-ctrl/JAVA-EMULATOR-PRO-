package javax.microedition.m3g;

import com.example.j2me.m3g.M3gAppearance;
import com.example.j2me.m3g.M3gGroup;
import com.example.j2me.m3g.M3gIndexBuffer;
import com.example.j2me.m3g.M3gNode;
import com.example.j2me.m3g.M3gSkinnedMesh;
import com.example.j2me.m3g.M3gVertexBuffer;

public class SkinnedMesh extends Mesh {
    public SkinnedMesh(VertexBuffer vertices, IndexBuffer[] submeshes, Appearance[] appearances, Group skeleton) {
        super(new M3gSkinnedMesh(
            vertices != null ? (M3gVertexBuffer) vertices.peer : new M3gVertexBuffer(),
            toIb(submeshes),
            toAp(appearances),
            skeleton != null ? (M3gGroup) skeleton.peer : new M3gGroup()
        ));
    }

    public SkinnedMesh(VertexBuffer vertices, IndexBuffer submesh, Appearance appearance, Group skeleton) {
        super(new M3gSkinnedMesh(
            vertices != null ? (M3gVertexBuffer) vertices.peer : new M3gVertexBuffer(),
            new M3gIndexBuffer[]{ submesh != null ? (M3gIndexBuffer) submesh.peer : null },
            new M3gAppearance[]{ appearance != null ? (M3gAppearance) appearance.peer : null },
            skeleton != null ? (M3gGroup) skeleton.peer : new M3gGroup()
        ));
    }

    protected SkinnedMesh(M3gSkinnedMesh peer) {
        super(peer);
    }

    private static M3gIndexBuffer[] toIb(IndexBuffer[] arr) {
        if (arr == null) return new M3gIndexBuffer[0];
        M3gIndexBuffer[] out = new M3gIndexBuffer[arr.length];
        for (int i = 0; i < arr.length; i++) out[i] = arr[i] != null ? (M3gIndexBuffer) arr[i].peer : null;
        return out;
    }

    private static M3gAppearance[] toAp(Appearance[] arr) {
        if (arr == null) return new M3gAppearance[0];
        M3gAppearance[] out = new M3gAppearance[arr.length];
        for (int i = 0; i < arr.length; i++) out[i] = arr[i] != null ? (M3gAppearance) arr[i].peer : null;
        return out;
    }

    protected M3gSkinnedMesh smPeer() {
        return (M3gSkinnedMesh) peer;
    }

    public Group getSkeleton() {
        return (Group) wrap(smPeer().getSkeleton());
    }

    public void addTransform(Node bone, int weight, int firstVertex, int numVertices) {
        if (bone != null) {
            smPeer().addTransform((M3gNode) bone.peer, weight, firstVertex, numVertices);
        }
    }

    public void getBoneTransform(Node bone, Transform transform) {
        if (bone != null && transform != null) {
            bone.getTransformTo(getSkeleton(), transform);
        }
    }

    public int getBoneVertices(Node bone, int[] indices, float[] weights) {
        return 0;
    }
}
