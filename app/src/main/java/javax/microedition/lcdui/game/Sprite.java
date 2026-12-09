package javax.microedition.lcdui.game;

import android.graphics.Matrix;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

public class Sprite extends Layer {
    public static final int TRANS_NONE = 0;
    public static final int TRANS_MIRROR_ROT180 = 1;
    public static final int TRANS_MIRROR = 2;
    public static final int TRANS_ROT180 = 3;
    public static final int TRANS_MIRROR_ROT270 = 4;
    public static final int TRANS_ROT90 = 5;
    public static final int TRANS_ROT270 = 6;
    public static final int TRANS_MIRROR_ROT90 = 7;

    private Image sourceImage;
    private int frameWidth;
    private int frameHeight;
    private int rawFrameCount;
    private int cols;
    private int[] sequence;
    private int sequenceIndex = 0;
    private int transform = TRANS_NONE;
    private int refPixelX = 0;
    private int refPixelY = 0;
    private int collX = 0;
    private int collY = 0;
    private int collW;
    private int collH;

    public Sprite(Image image) {
        this(image, image.getWidth(), image.getHeight());
    }

    public Sprite(Image image, int frameWidth, int frameHeight) {
        super(frameWidth, frameHeight);
        setImage(image, frameWidth, frameHeight);
    }

    public Sprite(Sprite s) {
        super(s.getWidth(), s.getHeight());
        this.sourceImage = s.sourceImage;
        this.frameWidth = s.frameWidth;
        this.frameHeight = s.frameHeight;
        this.rawFrameCount = s.rawFrameCount;
        this.cols = s.cols;
        this.sequence = s.sequence != null ? s.sequence.clone() : null;
        this.sequenceIndex = s.sequenceIndex;
        this.transform = s.transform;
        this.refPixelX = s.refPixelX;
        this.refPixelY = s.refPixelY;
        this.collX = s.collX;
        this.collY = s.collY;
        this.collW = s.collW;
        this.collH = s.collH;
        setPosition(s.getX(), s.getY());
        setVisible(s.isVisible());
    }

    public static Matrix matrixForTransform(int transform, int w, int h) {
        Matrix m = new Matrix();
        switch (transform) {
            case TRANS_MIRROR_ROT180:
                m.setScale(1f, -1f, w / 2f, h / 2f);
                break;
            case TRANS_MIRROR:
                m.setScale(-1f, 1f, w / 2f, h / 2f);
                break;
            case TRANS_ROT180:
                m.setRotate(180f, w / 2f, h / 2f);
                break;
            case TRANS_MIRROR_ROT270:
                m.setScale(-1f, 1f, w / 2f, h / 2f);
                m.postRotate(270f, w / 2f, h / 2f);
                break;
            case TRANS_ROT90:
                m.setRotate(90f, w / 2f, h / 2f);
                break;
            case TRANS_ROT270:
                m.setRotate(270f, w / 2f, h / 2f);
                break;
            case TRANS_MIRROR_ROT90:
                m.setScale(-1f, 1f, w / 2f, h / 2f);
                m.postRotate(90f, w / 2f, h / 2f);
                break;
            default:
                break;
        }
        return m;
    }

    public void setImage(Image img, int frameWidth, int frameHeight) {
        if (img == null) throw new NullPointerException();
        this.sourceImage = img;
        this.frameWidth = Math.max(1, frameWidth);
        this.frameHeight = Math.max(1, frameHeight);
        this.cols = Math.max(1, img.getWidth() / this.frameWidth);
        int rows = Math.max(1, img.getHeight() / this.frameHeight);
        this.rawFrameCount = this.cols * rows;
        this.sequence = new int[this.rawFrameCount];
        for (int i = 0; i < this.rawFrameCount; i++) this.sequence[i] = i;
        this.sequenceIndex = 0;
        setSize(this.frameWidth, this.frameHeight);
        defineCollisionRectangle(0, 0, this.frameWidth, this.frameHeight);
    }

    public void defineReferencePixel(int x, int y) {
        this.refPixelX = x;
        this.refPixelY = y;
    }

    public void setRefPixelPosition(int x, int y) {
        setPosition(x - refPixelX, y - refPixelY);
    }

    public int getRefPixelX() { return getX() + refPixelX; }
    public int getRefPixelY() { return getY() + refPixelY; }

    public void setFrame(int sequenceIndex) {
        if (sequence != null && sequenceIndex >= 0 && sequenceIndex < sequence.length) {
            this.sequenceIndex = sequenceIndex;
        }
    }

    public final int getFrame() { return sequenceIndex; }
    public int getRawFrameCount() { return rawFrameCount; }
    public int getFrameSequenceLength() { return sequence != null ? sequence.length : rawFrameCount; }

    public void nextFrame() {
        int len = getFrameSequenceLength();
        if (len > 0) sequenceIndex = (sequenceIndex + 1) % len;
    }

    public void prevFrame() {
        int len = getFrameSequenceLength();
        if (len > 0) sequenceIndex = (sequenceIndex - 1 + len) % len;
    }

    public void setFrameSequence(int[] sequence) {
        if (sequence == null) {
            this.sequence = new int[rawFrameCount];
            for (int i = 0; i < rawFrameCount; i++) this.sequence[i] = i;
        } else {
            this.sequence = sequence.clone();
        }
        this.sequenceIndex = 0;
    }

    public void setTransform(int transform) {
        this.transform = transform;
        boolean rotated = (transform >= 4 && transform <= 7);
        setSize(rotated ? frameHeight : frameWidth, rotated ? frameWidth : frameHeight);
    }

    public void defineCollisionRectangle(int x, int y, int width, int height) {
        this.collX = x;
        this.collY = y;
        this.collW = Math.max(0, width);
        this.collH = Math.max(0, height);
    }

    public final boolean collidesWith(Sprite s, boolean pixelLevel) {
        if (s == null || !isVisible() || !s.isVisible()) return false;
        int ax1 = getX() + collX;
        int ay1 = getY() + collY;
        int ax2 = ax1 + collW;
        int ay2 = ay1 + collH;

        int bx1 = s.getX() + s.collX;
        int by1 = s.getY() + s.collY;
        int bx2 = bx1 + s.collW;
        int by2 = by1 + s.collH;

        return ax1 < bx2 && ax2 > bx1 && ay1 < by2 && ay2 > by1;
    }

    public final boolean collidesWith(TiledLayer t, boolean pixelLevel) {
        if (t == null || !isVisible() || !t.isVisible()) return false;
        int ax1 = getX() + collX;
        int ay1 = getY() + collY;
        int ax2 = ax1 + collW;
        int ay2 = ay1 + collH;
        int cw = t.getCellWidth();
        int ch = t.getCellHeight();
        int c0 = Math.max(0, (ax1 - t.getX()) / cw);
        int c1 = Math.min(t.getColumns() - 1, (ax2 - 1 - t.getX()) / cw);
        int r0 = Math.max(0, (ay1 - t.getY()) / ch);
        int r1 = Math.min(t.getRows() - 1, (ay2 - 1 - t.getY()) / ch);
        for (int r = r0; r <= r1; r++) {
            for (int c = c0; c <= c1; c++) {
                if (t.getCell(c, r) != 0) return true;
            }
        }
        return false;
    }

    public final boolean collidesWith(Image image, int x, int y, boolean pixelLevel) {
        if (image == null || !isVisible()) return false;
        int ax1 = getX() + collX;
        int ay1 = getY() + collY;
        int ax2 = ax1 + collW;
        int ay2 = ay1 + collH;
        return ax1 < x + image.getWidth() && ax2 > x && ay1 < y + image.getHeight() && ay2 > y;
    }

    @Override
    public final void paint(Graphics g) {
        if (!isVisible() || sourceImage == null) return;
        int rawFrame = (sequence != null && sequenceIndex < sequence.length) ? sequence[sequenceIndex] : 0;
        int sx = (rawFrame % cols) * frameWidth;
        int sy = (rawFrame / cols) * frameHeight;
        g.drawRegion(
            sourceImage, sx, sy, frameWidth, frameHeight,
            transform, getX(), getY(), Graphics.TOP | Graphics.LEFT
        );
    }
}
