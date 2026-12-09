package javax.microedition.m3g;

import com.example.j2me.m3g.M3gVertexArray;

public class VertexArray extends Object3D {
    public VertexArray(int numVertices, int numComponents, int componentSize) {
        super(new M3gVertexArray(numVertices, numComponents, componentSize));
    }

    protected VertexArray(M3gVertexArray peer) {
        super(peer);
    }

    protected M3gVertexArray vaPeer() {
        return (M3gVertexArray) peer;
    }

    public void set(int firstVertex, int numVertices, byte[] values) {
        if (values != null) vaPeer().setBytes(firstVertex, numVertices, values);
    }

    public void set(int firstVertex, int numVertices, short[] values) {
        if (values == null) return;
        int[] ints = new int[values.length];
        for (int i = 0; i < values.length; i++) ints[i] = values[i];
        vaPeer().setShorts(firstVertex, numVertices, ints);
    }

    public void get(int firstVertex, int numVertices, byte[] values) {
        if (values == null) return;
        byte[] src = vaPeer().getByteData();
        if (src == null) return;
        int cc = vaPeer().getComponentCount();
        int start = firstVertex * cc;
        int len = Math.min(numVertices * cc, Math.min(values.length, Math.max(0, src.length - start)));
        if (len > 0 && start >= 0) System.arraycopy(src, start, values, 0, len);
    }

    public void get(int firstVertex, int numVertices, short[] values) {
        if (values == null) return;
        short[] src = vaPeer().getShortData();
        if (src == null) return;
        int cc = vaPeer().getComponentCount();
        int start = firstVertex * cc;
        int len = Math.min(numVertices * cc, Math.min(values.length, Math.max(0, src.length - start)));
        if (len > 0 && start >= 0) System.arraycopy(src, start, values, 0, len);
    }

    public int getVertexCount() { return vaPeer().getVertexCount(); }
    public int getComponentCount() { return vaPeer().getComponentCount(); }
    public int getComponentType() { return vaPeer().getComponentSize(); }
    public float getRawFloat(int vertexIndex, int compIndex) { return vaPeer().getRawFloat(vertexIndex, compIndex); }
}
