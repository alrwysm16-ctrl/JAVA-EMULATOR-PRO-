package com.nokia.mid.sound;

import android.media.MediaPlayer;
import com.example.j2me.runtime.J2meRuntimeHost;
import com.example.j2me.runtime.MmapiAudioManager;

public class Sound {
    public static final int FORMAT_TONE = 1;
    public static final int FORMAT_WAV = 5;
    public static final int SOUND_PLAYING = 0;
    public static final int SOUND_STOPPED = 1;
    public static final int SOUND_UNINITIALIZED = 3;

    private int state = SOUND_STOPPED;
    private int gain = 255;
    private SoundListener listener;
    private MediaPlayer player;
    private int toneFreq = 440;
    private long toneDuration = 120L;

    public Sound(byte[] data, int type) {
        init(data, type);
    }

    public Sound(int freq, long duration) {
        init(freq, duration);
    }

    public void init(byte[] data, int type) {
        release();
        MmapiAudioManager mgr = J2meRuntimeHost.INSTANCE.getAudioManager();
        if (mgr != null && data != null && data.length > 0) {
            player = mgr.createMediaPlayerForBytes(data, type == FORMAT_WAV ? "audio/x-wav" : "audio/midi");
        }
        state = SOUND_STOPPED;
    }

    public void init(int freq, long duration) {
        release();
        this.toneFreq = freq;
        this.toneDuration = duration;
        state = SOUND_STOPPED;
    }

    public int getState() { return state; }
    public static int getConcurrentSoundCount(int type) { return 4; }
    public static int[] getSupportedFormats() { return new int[]{ FORMAT_TONE, FORMAT_WAV }; }
    public int getGain() { return gain; }
    public void setGain(int gain) {
        this.gain = Math.max(0, Math.min(255, gain));
        MmapiAudioManager mgr = J2meRuntimeHost.INSTANCE.getAudioManager();
        if (mgr != null && player != null) {
            mgr.applyGlobalVolume(player, (this.gain * 100) / 255);
        }
    }

    public void setSoundListener(SoundListener listener) {
        this.listener = listener;
    }

    public void play(int loop) {
        state = SOUND_PLAYING;
        if (player != null) {
            try {
                player.setLooping(loop == 0);
                player.seekTo(0);
                player.start();
            } catch (Throwable ignored) {}
        } else {
            MmapiAudioManager mgr = J2meRuntimeHost.INSTANCE.getAudioManager();
            if (mgr != null) {
                int midi = freqToMidi(toneFreq);
                mgr.getTonePlayer().playTone(midi, (int) Math.min(1000L, Math.max(20L, toneDuration)), (gain * 100) / 255);
            }
        }
        if (listener != null) listener.soundStateChanged(this, SOUND_PLAYING);
    }

    public void resume() {
        if (player != null) {
            try {
                player.start();
                state = SOUND_PLAYING;
            } catch (Throwable ignored) {}
        }
    }

    public void stop() {
        if (player != null) {
            try {
                if (player.isPlaying()) player.pause();
            } catch (Throwable ignored) {}
        }
        state = SOUND_STOPPED;
        if (listener != null) listener.soundStateChanged(this, SOUND_STOPPED);
    }

    public void release() {
        MmapiAudioManager mgr = J2meRuntimeHost.INSTANCE.getAudioManager();
        if (mgr != null && player != null) {
            mgr.releasePlayer(player);
        }
        player = null;
        state = SOUND_UNINITIALIZED;
    }

    private static int freqToMidi(int freq) {
        if (freq <= 0) return 69;
        return Math.max(24, Math.min(108, (int) Math.round(69.0 + 12.0 * (Math.log(freq / 440.0) / Math.log(2.0)))));
    }
}
