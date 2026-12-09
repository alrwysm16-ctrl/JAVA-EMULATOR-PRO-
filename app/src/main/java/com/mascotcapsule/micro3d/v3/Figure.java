package com.mascotcapsule.micro3d.v3;

import com.example.j2me.runtime.J2meRuntimeHost;
import java.io.IOException;

public class Figure {
    private Texture[] textures = new Texture[0];
    private int selectedTexture = 0;
    private int pattern = 0;
    public int activeAction = 0;
    public int activeFrame = 0;

    public Figure(byte[] data) {
        if (data == null) throw new NullPointerException();
    }

    public Figure(String name) throws IOException {
        if (name == null) throw new NullPointerException();
        byte[] data = J2meRuntimeHost.INSTANCE.readResourceBytes(name, null);
        if (data == null || data.length == 0) {
            throw new IOException("Figure MBAC not found: " + name);
        }
    }

    public final void setPosture(ActionTable act, int action, int frame) {
        this.activeAction = action;
        this.activeFrame = frame;
    }

    public final Texture getTexture() {
        return textures.length > 0 ? textures[Math.max(0, Math.min(selectedTexture, textures.length - 1))] : null;
    }

    public final void setTexture(Texture t) {
        this.textures = t != null ? new Texture[]{ t } : new Texture[0];
        this.selectedTexture = 0;
    }

    public final void setTexture(Texture[] t) {
        this.textures = t != null ? t.clone() : new Texture[0];
        this.selectedTexture = 0;
    }

    public final int getNumTextures() { return textures.length; }

    public final void selectTexture(int idx) {
        if (idx >= 0 && idx < textures.length) this.selectedTexture = idx;
    }

    public final int getNumPattern() { return 1; }
    public final void setPattern(int p) { this.pattern = p; }
    public final int getPattern() { return pattern; }
    public final void dispose() {}
}
