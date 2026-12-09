package com.motorola.multimedia;

import com.example.j2me.runtime.J2meRuntimeHost;

public class Lighting {
    public static boolean isSupported() { return true; }
    public static void backlightOn() {
        J2meRuntimeHost.INSTANCE.recordMissingApi("com.motorola.multimedia.Lighting", "backlightOn", "Hardware backlight no-op");
    }
    public static void backlightOff() {}
    public static void keypadOn() {}
    public static void keypadOff() {}
}
