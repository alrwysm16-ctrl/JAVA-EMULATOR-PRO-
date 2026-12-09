package com.siemens.mp.game;

import javax.microedition.lcdui.Graphics;

public abstract class GraphicObject {
    protected boolean visible = true;

    public void setVisible(boolean visible) {
        this.visible = visible;
    }

    public boolean getVisible() {
        return visible;
    }

    protected abstract void paint(Graphics g, int x, int y);
}
