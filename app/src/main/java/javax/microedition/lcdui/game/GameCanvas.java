package javax.microedition.lcdui.game;

import android.graphics.Bitmap;
import android.graphics.Color;
import com.example.j2me.runtime.J2meRuntimeHost;
import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Graphics;

public abstract class GameCanvas extends Canvas {
    public static final int UP_PRESSED = Canvas.UP_PRESSED;
    public static final int DOWN_PRESSED = Canvas.DOWN_PRESSED;
    public static final int LEFT_PRESSED = Canvas.LEFT_PRESSED;
    public static final int RIGHT_PRESSED = Canvas.RIGHT_PRESSED;
    public static final int FIRE_PRESSED = Canvas.FIRE_PRESSED;
    public static final int GAME_A_PRESSED = Canvas.GAME_A_PRESSED;
    public static final int GAME_B_PRESSED = Canvas.GAME_B_PRESSED;
    public static final int GAME_C_PRESSED = Canvas.GAME_C_PRESSED;
    public static final int GAME_D_PRESSED = Canvas.GAME_D_PRESSED;

    private Bitmap offscreenBitmap;
    private Graphics offscreenGraphics;

    protected GameCanvas(boolean suppressKeyEvents) {
        super();
        ensureOffscreenBuffer();
    }

    private synchronized void ensureOffscreenBuffer() {
        int w = Math.max(1, getWidth());
        int h = Math.max(1, getHeight());
        if (offscreenBitmap == null || offscreenBitmap.isRecycled() || offscreenBitmap.getWidth() != w || offscreenBitmap.getHeight() != h) {
            offscreenBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            offscreenBitmap.eraseColor(Color.BLACK);
            offscreenGraphics = new Graphics(offscreenBitmap);
        }
    }

    protected Graphics getGraphics() {
        ensureOffscreenBuffer();
        return offscreenGraphics;
    }

    public void flushGraphics() {
        flushGraphics(0, 0, getWidth(), getHeight());
    }

    public void flushGraphics(int x, int y, int width, int height) {
        ensureOffscreenBuffer();
        if (offscreenBitmap != null && !offscreenBitmap.isRecycled() &&
            !J2meRuntimeHost.INSTANCE.isStopped().get() &&
            !J2meRuntimeHost.INSTANCE.isPaused().get()
        ) {
            J2meRuntimeHost.INSTANCE.setLastActiveTrace(getClass().getName() + ".flushGraphics");
            J2meRuntimeHost.INSTANCE.presentBitmap(offscreenBitmap);
        }
    }

    public int getKeyStates() {
        return J2meRuntimeHost.INSTANCE.getKeyStatesBitmask();
    }

    public synchronized void disposeOffscreenBuffer() {
        offscreenGraphics = null;
        if (offscreenBitmap != null && !offscreenBitmap.isRecycled()) {
            offscreenBitmap.recycle();
        }
        offscreenBitmap = null;
    }

    @Override
    public void paint(Graphics g) {
        ensureOffscreenBuffer();
        if (offscreenBitmap != null && !offscreenBitmap.isRecycled() && g != null) {
            android.graphics.Canvas c = new android.graphics.Canvas(g.getBitmap());
            c.drawBitmap(offscreenBitmap, 0f, 0f, null);
            if (offscreenGraphics != null && offscreenGraphics.hasDrawnAnyContent) {
                g.hasDrawnAnyContent = true;
            }
        }
    }
}
