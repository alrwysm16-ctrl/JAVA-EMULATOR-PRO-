package javax.microedition.m3g;

import com.example.j2me.m3g.M3gAppearance;
import com.example.j2me.m3g.M3gIndexBuffer;
import com.example.j2me.m3g.M3gMesh;
import com.example.j2me.m3g.M3gVertexBuffer;

public class MorphingMesh extends Mesh {
    private final VertexBuffer[] targets;
    private final float[] weights;

    public MorphingMesh(VertexBuffer base, VertexBuffer[] targets, IndexBuffer[] submeshes, Appearance[] appearances) {
        super(new M3gMesh(
            base != null ? (M3gVertexBuffer) base.peer : new M3gVertexBuffer(),
            toIb(submeshes),
            toAp(appearances)
        ));
        this.targets = targets != null ? targets.clone() : new VertexBuffer[0];
        this.weights = new float[this.targets.length];
    }

    public MorphingMesh(VertexBuffer base, VertexBuffer[] targets, IndexBuffer submesh, Appearance appearance) {
        super(new M3gMesh(
            base != null ? (M3gVertexBuffer) base.peer : new M3gVertexBuffer(),
            new M3gIndexBuffer[]{ submesh != null ? (M3gIndexBuffer) submesh.peer : null },
            new M3gAppearance[]{ appearance != null ? (M3gAppearance) appearance.peer : null }
        ));
        this.targets = targets != null ? targets.clone() : new VertexBuffer[0];
        this.weights = new float[this.targets.length];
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

    public int getMorphTargetCount() { return targets.length; }
    public VertexBuffer getMorphTarget(int index) { return targets[index]; }

    public void setWeights(float[] weights) {
        if (weights == null) return;
        System.arraycopy(weights, 0, this.weights, 0, Math.min(weights.length, this.weights.length));
    }

    public void getWeights(float[] weights) {
        if (weights == null) return;
        System.arraycopy(this.weights, 0, weights, 0, Math.min(weights.length, this.weights.length));
    }
}
