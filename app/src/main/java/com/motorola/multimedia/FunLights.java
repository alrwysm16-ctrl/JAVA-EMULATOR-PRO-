package com.motorola.multimedia;

import com.example.j2me.runtime.J2meRuntimeHost;

public class FunLights {
    public static final int NORMAL_EVENT = 0;
    public static final int ALERT_EVENT = 1;

    public static boolean isSupported() { return true; }
    public static void setColor(byte r, byte g, byte b) {
        J2meRuntimeHost.INSTANCE.recordMissingApi("com.motorola.multimedia.FunLights", "setColor", "Hardware fun-lights LED no-op");
    }
    public static void setColor(int rgb) {
        J2meRuntimeHost.INSTANCE.recordMissingApi("com.motorola.multimedia.FunLights", "setColor", "Hardware fun-lights LED no-op");
    }
    public static int getControl() { return 1; }
    public static void releaseControl() {}
}
