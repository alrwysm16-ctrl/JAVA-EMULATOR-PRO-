package com.siemens.mp.game;

import com.example.j2me.runtime.J2meRuntimeHost;

public class Vibrator {
    public static void triggerVibrator(int duration) {
        J2meRuntimeHost.INSTANCE.vibrate(Math.max(10, Math.min(duration, 2000)));
    }
}
