package com.samsung.util;

import com.example.j2me.runtime.J2meRuntimeHost;

public class LCDLight {
    public static boolean isSupported() {
        return true;
    }

    public static void on(int duration) {
        J2meRuntimeHost.INSTANCE.recordMissingApi("com.samsung.util.LCDLight", "on", "Backlight hardware control no-op");
    }

    public static void off() {}
}
