package com.siemens.mp.game;

import com.example.j2me.runtime.J2meRuntimeHost;
import com.example.j2me.runtime.MmapiAudioManager;

public class Melody {
    private final int note;
    private final int durationMs;

    public Melody() {
        this(69, 100);
    }

    public Melody(int note, int durationMs) {
        this.note = note;
        this.durationMs = durationMs;
    }

    public void play() {
        MmapiAudioManager mgr = J2meRuntimeHost.INSTANCE.getAudioManager();
        if (mgr != null) {
            mgr.getTonePlayer().playTone(note, durationMs, 75);
        }
    }

    public static void stop() {}
}
