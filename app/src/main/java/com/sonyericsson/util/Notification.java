package com.sonyericsson.util;

import com.example.j2me.runtime.J2meRuntimeHost;

public class Notification {
    public static boolean isSupported() {
        return true;
    }

    public static void startVibra(int durationMs) {
        J2meRuntimeHost.INSTANCE.vibrate(durationMs);
    }

    public static void stopVibra() {}
}
