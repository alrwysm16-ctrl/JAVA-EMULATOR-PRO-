package com.siemens.mp.game;

import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

public class Sprite extends GraphicObject {
    private Image pixels;
    private Image mask;
    private int width;
    private int height;
    private int frameCount;
    private int currentFrame = 0;
    private int x = 0;
    private int y = 0;
    private int collX = 0;
    private int collY = 0;
    private int collW;
    private int collH;

    public Sprite(byte[] pixels, int pixelOffset, int width, int height,
                  byte[] mask, int maskOffset, int numFrames) {
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
        this.frameCount = Math.max(1, numFrames);
        this.collW = this.width;
        this.collH = this.height;
        this.pixels = Image.createImage(this.width, this.height * this.frameCount);
        if (pixels != null) {
            ExtendedImage ei = new ExtendedImage(this.pixels);
            ei.setPixels(pixels, 0, 0, this.width, this.height * this.frameCount);
        }
    }

    public Sprite(ExtendedImage pixels, ExtendedImage mask, int numFrames) {
        this(pixels != null ? pixels.getImage() : null, mask != null ? mask.getImage() : null, numFrames);
    }

    public Sprite(Image pixels, Image mask, int numFrames) {
        this.pixels = pixels;
        this.mask = mask;
        this.frameCount = Math.max(1, numFrames);
        this.width = pixels != null ? pixels.getWidth() : 16;
        this.height = pixels != null ? Math.max(1, pixels.getHeight() / this.frameCount) : 16;
        this.collW = this.width;
        this.collH = this.height;
    }

    public void setFrame(int framenumber) {
        if (framenumber >= 0 && framenumber < frameCount) {
            this.currentFrame = framenumber;
        }
    }

    public int getFrame() {
        return currentFrame;
    }

    public int getFrameCount() {
        return frameCount;
    }

    public void setPosition(int x, int y) {
        this.x = x;
        this.y = y;
    }

    public int getXPosition() {
        return x;
    }

    public int getYPosition() {
        return y;
    }

    public void setCollisionRectangle(int x, int y, int width, int height) {
        this.collX = x;
        this.collY = y;
        this.collW = Math.max(0, width);
        this.collH = Math.max(0, height);
    }

    public boolean isCollidingWith(Sprite other) {
        if (other == null || !visible || !other.visible) return false;
        return x + collX < other.x + other.collX + other.collW &&
               x + collX + collW > other.x + other.collX &&
               y + collY < other.y + other.collY + other.collH &&
               y + collY + collH > other.y + other.collY;
    }

    public boolean isCollidingWithPos(int xpos, int ypos) {
        return visible &&
               xpos >= x + collX && xpos < x + collX + collW &&
               ypos >= y + collY && ypos < y + collY + collH;
    }

    @Override
    protected void paint(Graphics g, int offsetX, int offsetY) {
        if (!visible || pixels == null) return;
        int sy = currentFrame * height;
        if (sy + height <= pixels.getHeight()) {
            g.drawRegion(
                pixels, 0, sy, width, height,
                javax.microedition.lcdui.game.Sprite.TRANS_NONE,
                x - offsetX, y - offsetY,
                Graphics.TOP | Graphics.LEFT
            );
        }
    }
}
