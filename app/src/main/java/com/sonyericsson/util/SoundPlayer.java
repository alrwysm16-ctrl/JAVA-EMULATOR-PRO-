package com.sonyericsson.util;

import com.example.j2me.runtime.J2meRuntimeHost;
import com.example.j2me.runtime.MmapiAudioManager;

public class SoundPlayer {
    public static boolean isSupported() {
        return true;
    }

    public static void play(int note, int durationMs) {
        MmapiAudioManager mgr = J2meRuntimeHost.INSTANCE.getAudioManager();
        if (mgr != null) {
            mgr.getTonePlayer().playTone(note, durationMs, 75);
        }
    }

    public static void stop() {}
}
