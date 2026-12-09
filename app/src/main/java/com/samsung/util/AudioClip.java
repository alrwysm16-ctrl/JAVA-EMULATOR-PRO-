package com.samsung.util;

import android.media.MediaPlayer;
import com.example.j2me.runtime.J2meRuntimeHost;
import com.example.j2me.runtime.MmapiAudioManager;
import java.io.IOException;

public class AudioClip {
    public static final int TYPE_MMF = 1;
    public static final int TYPE_MP3 = 2;
    public static final int TYPE_MIDI = 3;

    private final int type;
    private byte[] data;
    private MediaPlayer player;

    public AudioClip(int type, String filename) throws IOException {
        this.type = type;
        this.data = filename != null ? J2meRuntimeHost.INSTANCE.readResourceBytes(filename, null) : null;
    }

    public AudioClip(int type, byte[] audioData, int audioOffset, int audioLength) {
        this.type = type;
        if (audioData != null && audioLength > 0 && audioOffset >= 0 && audioOffset + audioLength <= audioData.length) {
            this.data = new byte[audioLength];
            System.arraycopy(audioData, audioOffset, this.data, 0, audioLength);
        }
    }

    public static boolean isSupported() {
        return true;
    }

    public void play(int loop, int volume) {
        MmapiAudioManager mgr = J2meRuntimeHost.INSTANCE.getAudioManager();
        if (mgr == null) return;
        if (data != null && data.length > 0 && type != TYPE_MMF) {
            stop();
            String mime = type == TYPE_MP3 ? "audio/mpeg" : "audio/midi";
            player = mgr.createMediaPlayerForBytes(data, mime);
            if (player != null) {
                player.setLooping(loop == 0 || loop > 1);
                mgr.applyGlobalVolume(player, Math.max(0, Math.min(5, volume)) * 20);
                player.start();
                return;
            }
        }
        mgr.getTonePlayer().playTone(72, 120, Math.max(20, Math.min(100, volume * 20)));
    }

    public void stop() {
        MmapiAudioManager mgr = J2meRuntimeHost.INSTANCE.getAudioManager();
        if (player != null && mgr != null) {
            mgr.releasePlayer(player);
            player = null;
        }
    }

    public void pause() {
        try {
            if (player != null && player.isPlaying()) player.pause();
        } catch (Throwable ignored) {}
    }

    public void resume() {
        try {
            if (player != null) player.start();
        } catch (Throwable ignored) {}
    }
}
