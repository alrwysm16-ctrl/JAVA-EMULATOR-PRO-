package com.siemens.mp.game;

import com.example.j2me.runtime.J2meRuntimeHost;

public class Light {
    public static void setLightOn() {
        J2meRuntimeHost.INSTANCE.recordMissingApi("com.siemens.mp.game.Light", "setLightOn", "Hardware backlight no-op");
    }
    public static void setLightOff() {}
}
