package com.nokia.mid.ui;

import com.example.j2me.runtime.J2meRuntimeHost;

public class DeviceControl {
    private DeviceControl() {}

    public static void setLights(int num, int level) {}

    public static void flashLights(long duration) {}

    public static void startVibra(int freq, long duration) {
        if (duration > 0) {
            J2meRuntimeHost.INSTANCE.vibrate((int) Math.min(2000L, duration));
        }
    }

    public static void stopVibra() {}
}
