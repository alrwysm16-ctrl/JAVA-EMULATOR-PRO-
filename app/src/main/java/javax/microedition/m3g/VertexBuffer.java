package javax.microedition.m3g;

import com.example.j2me.m3g.M3gVertexArray;
import com.example.j2me.m3g.M3gVertexBuffer;

public class VertexBuffer extends Object3D {
    public VertexBuffer() {
        super(new M3gVertexBuffer());
    }

    protected VertexBuffer(M3gVertexBuffer peer) {
        super(peer);
    }

    protected M3gVertexBuffer vbPeer() {
        return (M3gVertexBuffer) peer;
    }

    public int getVertexCount() { return vbPeer().getVertexCount(); }

    public void setPositions(VertexArray positions, float scale, float[] bias) {
        M3gVertexBuffer p = vbPeer();
        p.setPositions(positions != null ? (M3gVertexArray) positions.peer : null);
        p.setPositionScale(scale);
        float[] pb = p.getPositionBias();
        if (bias != null && bias.length >= 3) {
            pb[0] = bias[0]; pb[1] = bias[1]; pb[2] = bias[2];
        } else {
            pb[0] = 0f; pb[1] = 0f; pb[2] = 0f;
        }
    }

    public VertexArray getPositions(float[] scaleBias) {
        M3gVertexBuffer p = vbPeer();
        if (scaleBias != null && scaleBias.length >= 4) {
            scaleBias[0] = p.getPositionScale();
            float[] pb = p.getPositionBias();
            scaleBias[1] = pb[0];
            scaleBias[2] = pb[1];
            scaleBias[3] = pb[2];
        }
        return (VertexArray) wrap(p.getPositions());
    }

    public void setNormals(VertexArray normals) {
        vbPeer().setNormals(normals != null ? (M3gVertexArray) normals.peer : null);
    }

    public VertexArray getNormals() {
        return (VertexArray) wrap(vbPeer().getNormals());
    }

    public void setColors(VertexArray colors) {
        vbPeer().setColors(colors != null ? (M3gVertexArray) colors.peer : null);
    }

    public VertexArray getColors() {
        return (VertexArray) wrap(vbPeer().getColors());
    }

    public void setDefaultColor(int ARGB) {
        vbPeer().setDefaultColor(ARGB);
    }

    public int getDefaultColor() {
        return vbPeer().getDefaultColor();
    }

    public void setTexCoords(int index, VertexArray texCoords, float scale, float[] bias) {
        M3gVertexBuffer p = vbPeer();
        if (index < 0 || index >= p.getTexCoords().length) return;
        p.getTexCoords()[index] = texCoords != null ? (M3gVertexArray) texCoords.peer : null;
        p.getTexCoordScales()[index] = scale;
        float[] tb = p.getTexCoordBiases()[index];
        if (bias != null) {
            tb[0] = bias.length > 0 ? bias[0] : 0f;
            tb[1] = bias.length > 1 ? bias[1] : 0f;
            tb[2] = bias.length > 2 ? bias[2] : 0f;
        } else {
            tb[0] = 0f; tb[1] = 0f; tb[2] = 0f;
        }
    }

    public VertexArray getTexCoords(int index, float[] scaleBias) {
        M3gVertexBuffer p = vbPeer();
        if (index < 0 || index >= p.getTexCoords().length) return null;
        if (scaleBias != null && scaleBias.length >= 4) {
            scaleBias[0] = p.getTexCoordScales()[index];
            float[] tb = p.getTexCoordBiases()[index];
            scaleBias[1] = tb[0];
            scaleBias[2] = tb[1];
            scaleBias[3] = tb[2];
        }
        return (VertexArray) wrap(p.getTexCoords()[index]);
    }
}
