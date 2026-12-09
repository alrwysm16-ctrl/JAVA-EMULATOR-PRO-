package javax.microedition.lcdui;

import com.example.j2me.runtime.J2meRuntimeHost;
import javax.microedition.midlet.MIDlet;

public class Display {
    public static final int LIST_ELEMENT = 1;
    public static final int CHOICE_GROUP_ELEMENT = 2;
    public static final int ALERT = 3;

    public static final int COLOR_BACKGROUND = 0;
    public static final int COLOR_FOREGROUND = 1;
    public static final int COLOR_HIGHLIGHTED_BACKGROUND = 2;
    public static final int COLOR_HIGHLIGHTED_FOREGROUND = 3;
    public static final int COLOR_BORDER = 4;
    public static final int COLOR_HIGHLIGHTED_BORDER = 5;

    private final MIDlet midlet;
    private volatile Displayable current;

    public Display(MIDlet midlet) {
        this.midlet = midlet;
    }

    public static Display getDisplay(MIDlet m) {
        if (m == null) {
            throw new NullPointerException("MIDlet is null");
        }
        return J2meRuntimeHost.INSTANCE.getOrCreateDisplay(m);
    }

    public Displayable getCurrent() {
        return current;
    }

    public void setCurrent(Displayable nextDisplayable) {
        Displayable prev = this.current;
        if (prev != null && prev != nextDisplayable) {
            try { prev._hostHideNotify(); } catch (Throwable ignored) {}
        }
        this.current = nextDisplayable;
        if (nextDisplayable != null) {
            if (nextDisplayable instanceof Alert) {
                ((Alert) nextDisplayable).setNextDisplayable(prev);
            }
            try { nextDisplayable._hostShowNotify(); } catch (Throwable ignored) {}
        }
        J2meRuntimeHost.INSTANCE.notifyDisplayableChanged(nextDisplayable);
    }

    public void setCurrent(Alert alert, Displayable nextDisplayable) {
        if (alert == null || nextDisplayable == null) {
            throw new NullPointerException("Alert or nextDisplayable is null");
        }
        alert.setNextDisplayable(nextDisplayable);
        setCurrent(alert);
    }

    public void setCurrentItem(Item item) {
        if (item != null && item.getOwner() != null) {
            setCurrent(item.getOwner());
        }
    }

    public void callSerially(Runnable r) {
        if (r != null) {
            J2meRuntimeHost.INSTANCE.postEvent(r);
        }
    }

    public boolean flashBacklight(int duration) {
        return duration >= 0;
    }

    public boolean vibrate(int duration) {
        if (duration < 0) throw new IllegalArgumentException("Negative duration");
        return J2meRuntimeHost.INSTANCE.vibrate(duration);
    }

    public boolean isColor() { return true; }
    public int numColors() { return 16777216; }
    public int numAlphaLevels() { return 256; }

    public int getColor(int colorSpecifier) {
        switch (colorSpecifier) {
            case COLOR_BACKGROUND: return 0x0F0820;
            case COLOR_FOREGROUND: return 0xFFFFFF;
            case COLOR_HIGHLIGHTED_BACKGROUND: return 0x7B2CBF;
            case COLOR_HIGHLIGHTED_FOREGROUND: return 0xFFFFFF;
            case COLOR_BORDER: return 0x4A2574;
            case COLOR_HIGHLIGHTED_BORDER: return 0x00F5D4;
            default: return 0xFFFFFF;
        }
    }

    public int getBestImageWidth(int imageType) { return 48; }
    public int getBestImageHeight(int imageType) { return 48; }
}
