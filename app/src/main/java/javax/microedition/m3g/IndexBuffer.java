package javax.microedition.m3g;

import com.example.j2me.m3g.M3gIndexBuffer;

public abstract class IndexBuffer extends Object3D {
    protected IndexBuffer(M3gIndexBuffer peer) {
        super(peer);
    }

    protected M3gIndexBuffer ibPeer() {
        return (M3gIndexBuffer) peer;
    }

    public int getIndexCount() {
        return ibPeer().getRawIndices().length;
    }

    public void getIndices(int[] indices) {
        if (indices == null) return;
        int[] raw = ibPeer().getRawIndices();
        System.arraycopy(raw, 0, indices, 0, Math.min(raw.length, indices.length));
    }
}
