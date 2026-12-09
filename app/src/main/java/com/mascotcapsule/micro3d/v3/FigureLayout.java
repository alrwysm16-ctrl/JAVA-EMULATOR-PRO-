package com.mascotcapsule.micro3d.v3;

public class FigureLayout {
    private AffineTrans affine = new AffineTrans();
    private AffineTrans[] affineArray = new AffineTrans[]{ affine };
    private int scaleX = 256;
    private int scaleY = 256;
    private int centerX = 120;
    private int centerY = 160;
    private int parallelWidth = 240;
    private int parallelHeight = 320;
    private boolean isPerspective = false;
    private int nearZ = 16;
    private int farZ = 4096;
    private int fovAngle = 512;

    public FigureLayout() {}

    public FigureLayout(AffineTrans trans, int sx, int sy, int cx, int cy) {
        if (trans != null) this.affine.set(trans);
        this.scaleX = sx;
        this.scaleY = sy;
        this.centerX = cx;
        this.centerY = cy;
    }

    public final AffineTrans getAffineTrans() { return affine; }
    public final void setAffineTrans(AffineTrans trans) {
        if (trans != null) affine.set(trans);
    }
    public final AffineTrans[] getAffineTransArray() { return affineArray; }
    public final void setAffineTrans(AffineTrans[] trans) {
        if (trans != null && trans.length > 0) {
            this.affineArray = trans;
            if (trans[0] != null) affine.set(trans[0]);
        }
    }
    public final void selectAffineTrans(int idx) {
        if (idx >= 0 && idx < affineArray.length && affineArray[idx] != null) {
            affine.set(affineArray[idx]);
        }
    }
    public final int getScaleX() { return scaleX; }
    public final int getScaleY() { return scaleY; }
    public final void setScale(int sx, int sy) { this.scaleX = sx; this.scaleY = sy; }
    public final int getCenterX() { return centerX; }
    public final int getCenterY() { return centerY; }
    public final void setCenter(int cx, int cy) { this.centerX = cx; this.centerY = cy; }
    public final int getParallelWidth() { return parallelWidth; }
    public final int getParallelHeight() { return parallelHeight; }
    public final void setParallelSize(int w, int h) {
        this.parallelWidth = Math.max(1, w);
        this.parallelHeight = Math.max(1, h);
        this.isPerspective = false;
    }
    public final void setParallelScale(int sx, int sy) { setScale(sx, sy); isPerspective = false; }
    public final void setPerspective(int zNear, int zFar, int angle) {
        this.nearZ = Math.max(1, zNear);
        this.farZ = Math.max(nearZ + 1, zFar);
        this.fovAngle = angle;
        this.isPerspective = true;
    }
    public final void setPerspective(int zNear, int zFar, int width, int height) {
        this.nearZ = Math.max(1, zNear);
        this.farZ = Math.max(nearZ + 1, zFar);
        this.parallelWidth = Math.max(1, width);
        this.parallelHeight = Math.max(1, height);
        this.isPerspective = true;
    }

    public boolean isPerspectiveMode() { return isPerspective; }
    public int getNearZ() { return nearZ; }
    public int getFarZ() { return farZ; }
    public int getFovAngle() { return fovAngle; }
}
