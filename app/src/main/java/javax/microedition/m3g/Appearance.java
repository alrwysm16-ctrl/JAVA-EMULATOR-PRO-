package javax.microedition.m3g;

import com.example.j2me.m3g.*;

public class Appearance extends Object3D {
    public Appearance() {
        super(new M3gAppearance());
    }

    protected Appearance(M3gAppearance peer) {
        super(peer);
    }

    protected M3gAppearance aPeer() {
        return (M3gAppearance) peer;
    }

    public void setLayer(int layer) { aPeer().setLayer(layer); }
    public int getLayer() { return aPeer().getLayer(); }
    public void setPolygonMode(PolygonMode polygonMode) {
        aPeer().setPolygonMode(polygonMode != null ? (M3gPolygonMode) polygonMode.peer : null);
    }
    public PolygonMode getPolygonMode() { return (PolygonMode) wrap(aPeer().getPolygonMode()); }
    public void setCompositingMode(CompositingMode compositingMode) {
        aPeer().setCompositingMode(compositingMode != null ? (M3gCompositingMode) compositingMode.peer : null);
    }
    public CompositingMode getCompositingMode() { return (CompositingMode) wrap(aPeer().getCompositingMode()); }
    public void setMaterial(Material material) {
        aPeer().setMaterial(material != null ? (M3gMaterial) material.peer : null);
    }
    public Material getMaterial() { return (Material) wrap(aPeer().getMaterial()); }
    public void setFog(Fog fog) {
        aPeer().setFog(fog != null ? (M3gFog) fog.peer : null);
    }
    public Fog getFog() { return (Fog) wrap(aPeer().getFog()); }
    public void setTexture(int index, Texture2D texture) {
        if (index >= 0 && index < aPeer().getTextures().length) {
            aPeer().getTextures()[index] = texture != null ? (M3gTexture2D) texture.peer : null;
        }
    }
    public Texture2D getTexture(int index) {
        if (index >= 0 && index < aPeer().getTextures().length) {
            return (Texture2D) wrap(aPeer().getTextures()[index]);
        }
        return null;
    }
}
