package javax.microedition.m3g;

import com.example.j2me.m3g.M3gAppearance;
import com.example.j2me.m3g.M3gIndexBuffer;
import com.example.j2me.m3g.M3gMesh;
import com.example.j2me.m3g.M3gVertexBuffer;

public class Mesh extends Node {
    public Mesh(VertexBuffer vertices, IndexBuffer[] submeshes, Appearance[] appearances) {
        super(new M3gMesh(
            vertices != null ? (M3gVertexBuffer) vertices.peer : new M3gVertexBuffer(),
            toIbArray(submeshes),
            toApArray(appearances)
        ));
    }

    public Mesh(VertexBuffer vertices, IndexBuffer submesh, Appearance appearance) {
        super(new M3gMesh(
            vertices != null ? (M3gVertexBuffer) vertices.peer : new M3gVertexBuffer(),
            new M3gIndexBuffer[]{ submesh != null ? (M3gIndexBuffer) submesh.peer : null },
            new M3gAppearance[]{ appearance != null ? (M3gAppearance) appearance.peer : null }
        ));
    }

    protected Mesh(M3gMesh peer) {
        super(peer);
    }

    private static M3gIndexBuffer[] toIbArray(IndexBuffer[] arr) {
        if (arr == null) return new M3gIndexBuffer[0];
        M3gIndexBuffer[] out = new M3gIndexBuffer[arr.length];
        for (int i = 0; i < arr.length; i++) {
            out[i] = arr[i] != null ? (M3gIndexBuffer) arr[i].peer : null;
        }
        return out;
    }

    private static M3gAppearance[] toApArray(Appearance[] arr) {
        if (arr == null) return new M3gAppearance[0];
        M3gAppearance[] out = new M3gAppearance[arr.length];
        for (int i = 0; i < arr.length; i++) {
            out[i] = arr[i] != null ? (M3gAppearance) arr[i].peer : null;
        }
        return out;
    }

    protected M3gMesh mPeer() {
        return (M3gMesh) peer;
    }

    public int getSubmeshCount() {
        return mPeer().getSubmeshes().length;
    }

    public VertexBuffer getVertexBuffer() {
        return (VertexBuffer) wrap(mPeer().getVertexBuffer());
    }

    public IndexBuffer getIndexBuffer(int index) {
        M3gIndexBuffer[] sms = mPeer().getSubmeshes();
        if (index < 0 || index >= sms.length) return null;
        return (IndexBuffer) wrap(sms[index]);
    }

    public void setAppearance(int index, Appearance appearance) {
        M3gAppearance[] aps = mPeer().getAppearances();
        if (index >= 0 && index < aps.length) {
            aps[index] = appearance != null ? (M3gAppearance) appearance.peer : null;
        }
    }

    public Appearance getAppearance(int index) {
        M3gAppearance[] aps = mPeer().getAppearances();
        if (index < 0 || index >= aps.length) return null;
        return (Appearance) wrap(aps[index]);
    }
}
