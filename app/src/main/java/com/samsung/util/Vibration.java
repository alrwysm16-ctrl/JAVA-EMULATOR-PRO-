package com.samsung.util;

import com.example.j2me.runtime.J2meRuntimeHost;

public class Vibration {
    public static boolean isSupported() {
        return true;
    }

    public static void start(int count, int duration) {
        int ms = Math.max(20, Math.min(2000, duration));
        J2meRuntimeHost.INSTANCE.vibrate(ms);
    }

    public static void stop() {}
}
