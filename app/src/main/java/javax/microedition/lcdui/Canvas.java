package javax.microedition.lcdui;

import com.example.j2me.runtime.J2meRuntimeHost;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public abstract class Canvas extends Displayable {
    public static final int UP = 1;
    public static final int DOWN = 6;
    public static final int LEFT = 2;
    public static final int RIGHT = 5;
    public static final int FIRE = 8;

    public static final int GAME_A = 9;
    public static final int GAME_B = 10;
    public static final int GAME_C = 11;
    public static final int GAME_D = 12;

    public static final int KEY_NUM0 = 48;
    public static final int KEY_NUM1 = 49;
    public static final int KEY_NUM2 = 50;
    public static final int KEY_NUM3 = 51;
    public static final int KEY_NUM4 = 52;
    public static final int KEY_NUM5 = 53;
    public static final int KEY_NUM6 = 54;
    public static final int KEY_NUM7 = 55;
    public static final int KEY_NUM8 = 56;
    public static final int KEY_NUM9 = 57;
    public static final int KEY_STAR = 42;
    public static final int KEY_POUND = 35;

    public static final int UP_PRESSED = 1 << UP;
    public static final int DOWN_PRESSED = 1 << DOWN;
    public static final int LEFT_PRESSED = 1 << LEFT;
    public static final int RIGHT_PRESSED = 1 << RIGHT;
    public static final int FIRE_PRESSED = 1 << FIRE;
    public static final int GAME_A_PRESSED = 1 << GAME_A;
    public static final int GAME_B_PRESSED = 1 << GAME_B;
    public static final int GAME_C_PRESSED = 1 << GAME_C;
    public static final int GAME_D_PRESSED = 1 << GAME_D;

    private volatile boolean fullScreenMode = false;
    private final AtomicBoolean repaintPending = new AtomicBoolean(false);

    protected Canvas() {
    }

    public boolean isDoubleBuffered() {
        return true;
    }

    public boolean hasPointerEvents() {
        return true;
    }

    public boolean hasPointerMotionEvents() {
        return true;
    }

    public boolean hasRepeatEvents() {
        return true;
    }

    public void setFullScreenMode(boolean mode) {
        if (this.fullScreenMode != mode) {
            this.fullScreenMode = mode;
            sizeChanged(getWidth(), getHeight());
        }
    }

    public int getGameAction(int keyCode) {
        switch (keyCode) {
            case -1:
            case 1:
            case KEY_NUM2:
                return UP;
            case -2:
            case 6:
            case KEY_NUM8:
                return DOWN;
            case -3:
            case 2:
            case KEY_NUM4:
                return LEFT;
            case -4:
            case 5:
            case KEY_NUM6:
                return RIGHT;
            case -5:
            case 8:
            case 10:
            case 13:
            case 32:
            case KEY_NUM5:
                return FIRE;
            case KEY_NUM1:
            case 9:
                return GAME_A;
            case KEY_NUM3:
                return GAME_B;
            case KEY_NUM7:
                return GAME_C;
            case KEY_NUM9:
                return GAME_D;
            default:
                return 0;
        }
    }

    public int getKeyCode(int gameAction) {
        switch (gameAction) {
            case UP: return -1;
            case DOWN: return -2;
            case LEFT: return -3;
            case RIGHT: return -4;
            case FIRE: return -5;
            case GAME_A: return KEY_NUM1;
            case GAME_B: return KEY_NUM3;
            case GAME_C: return KEY_NUM7;
            case GAME_D: return KEY_NUM9;
            default: return 0;
        }
    }

    public String getKeyName(int keyCode) {
        switch (keyCode) {
            case -1: return "UP";
            case -2: return "DOWN";
            case -3: return "LEFT";
            case -4: return "RIGHT";
            case -5: return "SELECT";
            case -6: return "SOFT1";
            case -7: return "SOFT2";
            case KEY_STAR: return "*";
            case KEY_POUND: return "#";
            default:
                if (keyCode >= KEY_NUM0 && keyCode <= KEY_NUM9) {
                    return String.valueOf((char) keyCode);
                }
                return "KEY_" + keyCode;
        }
    }

    public final void repaint() {
        repaint(0, 0, getWidth(), getHeight());
    }

    public final void repaint(int x, int y, int width, int height) {
        if (repaintPending.compareAndSet(false, true)) {
            J2meRuntimeHost.INSTANCE.postEvent(() -> {
                repaintPending.set(false);
                if (!J2meRuntimeHost.INSTANCE.isStopped().get() &&
                    !J2meRuntimeHost.INSTANCE.isPaused().get() &&
                    J2meRuntimeHost.INSTANCE.currentDisplayable() == this) {
                    J2meRuntimeHost.INSTANCE.renderDisplayableImmediate(this);
                }
            });
        }
    }

    public final void serviceRepaints() {
        if (J2meRuntimeHost.INSTANCE.isStopped().get() ||
            J2meRuntimeHost.INSTANCE.isPaused().get() ||
            J2meRuntimeHost.INSTANCE.currentDisplayable() != this) {
            return;
        }
        String tName = Thread.currentThread().getName();
        if (tName.startsWith("J2ME-ART-EventLoop")) {
            if (repaintPending.compareAndSet(true, false)) {
                J2meRuntimeHost.INSTANCE.renderDisplayableImmediate(this);
            }
            return;
        }
        CountDownLatch latch = new CountDownLatch(1);
        repaintPending.set(false);
        J2meRuntimeHost.INSTANCE.postEvent(() -> {
            try {
                if (!J2meRuntimeHost.INSTANCE.isStopped().get() &&
                    !J2meRuntimeHost.INSTANCE.isPaused().get() &&
                    J2meRuntimeHost.INSTANCE.currentDisplayable() == this) {
                    J2meRuntimeHost.INSTANCE.renderDisplayableImmediate(this);
                }
            } finally {
                latch.countDown();
            }
        });
        try {
            latch.await(60, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    protected abstract void paint(Graphics g);

    protected void keyPressed(int keyCode) {}
    protected void keyRepeated(int keyCode) {}
    protected void keyReleased(int keyCode) {}
    protected void pointerPressed(int x, int y) {}
    protected void pointerDragged(int x, int y) {}
    protected void pointerReleased(int x, int y) {}
    protected void showNotify() {}
    protected void hideNotify() {}

    @Override
    public void _hostRender(Graphics g, int width, int height) {
        J2meRuntimeHost.INSTANCE.setLastActiveTrace(getClass().getName() + ".paint");
        paint(g);
        if (!fullScreenMode && !commands.isEmpty()) {
            drawCommandBar(g, width, height);
        }
    }

    @Override
    public void _hostKeyPressed(int keyCode) {
        if ((keyCode == -6 || keyCode == -7) && !fullScreenMode && handleSoftKeyCommands(keyCode)) {
            return;
        }
        keyPressed(keyCode);
    }

    @Override
    public void _hostKeyRepeated(int keyCode) {
        keyRepeated(keyCode);
    }

    @Override
    public void _hostKeyReleased(int keyCode) {
        keyReleased(keyCode);
    }

    @Override
    public void _hostPointerPressed(int x, int y) {
        pointerPressed(x, y);
    }

    @Override
    public void _hostPointerDragged(int x, int y) {
        pointerDragged(x, y);
    }

    @Override
    public void _hostPointerReleased(int x, int y) {
        pointerReleased(x, y);
    }

    @Override
    public void _hostShowNotify() {
        showNotify();
    }

    @Override
    public void _hostHideNotify() {
        hideNotify();
    }
}
