package javax.microedition.m3g;

import com.example.j2me.m3g.M3gTriangleStripArray;

public class TriangleStripArray extends IndexBuffer {
    public TriangleStripArray(int firstIndex, int[] stripLengths) {
        super(new M3gTriangleStripArray(firstIndex, stripLengths != null ? stripLengths : new int[0]));
    }

    public TriangleStripArray(int[] indices, int[] stripLengths) {
        super(new M3gTriangleStripArray(
            indices != null ? indices : new int[0],
            stripLengths != null ? stripLengths : new int[0]
        ));
    }

    protected TriangleStripArray(M3gTriangleStripArray peer) {
        super(peer);
    }
}
