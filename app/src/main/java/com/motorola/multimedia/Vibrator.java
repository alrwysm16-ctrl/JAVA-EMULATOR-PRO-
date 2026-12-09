package com.motorola.multimedia;

import com.example.j2me.runtime.J2meRuntimeHost;

public class Vibrator {
    public static void vibrateFor(int timeInMs) {
        J2meRuntimeHost.INSTANCE.vibrate(timeInMs);
    }

    public static void vibrateOn() {
        J2meRuntimeHost.INSTANCE.vibrate(150);
    }

    public static void vibrateOff() {}
}
