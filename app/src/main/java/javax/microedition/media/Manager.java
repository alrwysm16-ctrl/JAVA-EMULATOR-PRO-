package javax.microedition.media;

import android.media.MediaPlayer;
import com.example.j2me.engine.DiagnosticLogLevel;
import com.example.j2me.runtime.J2meRuntimeHost;
import com.example.j2me.runtime.MmapiAudioManager;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.microedition.media.control.MIDIControl;
import javax.microedition.media.control.TempoControl;
import javax.microedition.media.control.ToneControl;
import javax.microedition.media.control.VolumeControl;

public final class Manager {
    public static final String TONE_DEVICE_LOCATOR = "device://tone";
    public static final String MIDI_DEVICE_LOCATOR = "device://midi";

    private Manager() {}

    public static String[] getSupportedContentTypes(String protocol) {
        return new String[]{
            "audio/midi", "audio/mid", "audio/x-wav", "audio/wav",
            "audio/amr", "audio/mpeg", "audio/mp3", "audio/x-tone-seq"
        };
    }

    public static String[] getSupportedProtocols(String content_type) {
        return new String[]{"device", "resource", "http", "https", "file"};
    }

    public static void playTone(int note, int duration, int volume) throws MediaException {
        MmapiAudioManager mgr = J2meRuntimeHost.INSTANCE.getAudioManager();
        if (mgr != null) {
            mgr.getTonePlayer().playTone(note, duration, volume);
        }
    }

    public static Player createPlayer(String locator) throws IOException, MediaException {
        if (locator == null) throw new IllegalArgumentException("locator is null");
        if (TONE_DEVICE_LOCATOR.equals(locator) || MIDI_DEVICE_LOCATOR.equals(locator)) {
            return new MmapiPlayerImpl(new byte[0], "audio/x-tone-seq");
        }
        String clean = locator;
        if (clean.startsWith("resource://")) {
            clean = clean.substring("resource://".length());
        }
        byte[] bytes = J2meRuntimeHost.INSTANCE.readResourceBytes(clean, null);
        if (bytes == null) {
            J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.media.Manager", "createPlayer", "Audio resource missing: " + clean);
            bytes = new byte[0];
        }
        return new MmapiPlayerImpl(bytes, guessContentType(clean));
    }

    public static Player createPlayer(InputStream stream, String type) throws IOException, MediaException {
        if (stream == null) throw new IllegalArgumentException("stream is null");
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = stream.read(buf)) > 0) {
            baos.write(buf, 0, n);
        }
        return new MmapiPlayerImpl(baos.toByteArray(), type != null ? type : "audio/midi");
    }

    private static String guessContentType(String locator) {
        String lower = locator.toLowerCase();
        if (lower.endsWith(".wav")) return "audio/x-wav";
        if (lower.endsWith(".amr")) return "audio/amr";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        return "audio/midi";
    }

    private static final class MmapiPlayerImpl implements Player, VolumeControl, ToneControl, TempoControl, MIDIControl {
        private final byte[] data;
        private final String contentType;
        private final List<PlayerListener> listeners = Collections.synchronizedList(new ArrayList<>());
        private volatile int state = UNREALIZED;
        private volatile int loopCount = 1;
        private volatile int level = 100;
        private volatile boolean muted = false;
        private volatile int tempo = 120000;
        private MediaPlayer mediaPlayer;

        MmapiPlayerImpl(byte[] data, String contentType) {
            this.data = data != null ? data : new byte[0];
            this.contentType = contentType != null ? contentType : "audio/midi";
        }

        private void emit(String event, Object arg) {
            synchronized (listeners) {
                for (PlayerListener l : listeners) {
                    try {
                        l.playerUpdate(this, event, arg);
                    } catch (Throwable ignored) {}
                }
            }
        }

        @Override
        public synchronized void realize() throws MediaException {
            if (state == CLOSED) throw new IllegalStateException("Player closed");
            if (state < REALIZED) state = REALIZED;
        }

        @Override
        public synchronized void prefetch() throws MediaException {
            if (state == CLOSED) throw new IllegalStateException("Player closed");
            if (state < REALIZED) realize();
            if (mediaPlayer == null && data.length > 0) {
                MmapiAudioManager mgr = J2meRuntimeHost.INSTANCE.getAudioManager();
                if (mgr != null) {
                    mediaPlayer = mgr.createMediaPlayerForBytes(data, contentType);
                    if (mediaPlayer != null) {
                        mediaPlayer.setLooping(loopCount < 0);
                        mediaPlayer.setOnCompletionListener(mp -> {
                            state = PREFETCHED;
                            emit(PlayerListener.END_OF_MEDIA, getMediaTime());
                        });
                        applyVolume();
                    } else {
                        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.media.Player", "prefetch", "Audio playback fallback (" + contentType + ", " + data.length + " bytes)");
                    }
                }
            }
            if (state < PREFETCHED) state = PREFETCHED;
        }

        @Override
        public synchronized void start() throws MediaException {
            if (state == CLOSED) throw new IllegalStateException("Player closed");
            if (state < PREFETCHED) prefetch();
            state = STARTED;
            if (mediaPlayer != null) {
                try {
                    mediaPlayer.setLooping(loopCount < 0);
                    applyVolume();
                    if (!mediaPlayer.isPlaying()) {
                        mediaPlayer.start();
                    }
                } catch (Throwable t) {
                    J2meRuntimeHost.INSTANCE.log("MMAPI", "MediaPlayer start ignored: " + t.getMessage(), DiagnosticLogLevel.WARN);
                }
            }
            emit(PlayerListener.STARTED, getMediaTime());
        }

        @Override
        public synchronized void stop() throws MediaException {
            if (state == CLOSED) return;
            if (mediaPlayer != null) {
                try {
                    if (mediaPlayer.isPlaying()) mediaPlayer.pause();
                } catch (Throwable ignored) {}
            }
            state = PREFETCHED;
            emit(PlayerListener.STOPPED, getMediaTime());
        }

        @Override
        public synchronized void deallocate() {
            if (state == CLOSED) return;
            MmapiAudioManager mgr = J2meRuntimeHost.INSTANCE.getAudioManager();
            if (mgr != null && mediaPlayer != null) {
                mgr.releasePlayer(mediaPlayer);
            }
            mediaPlayer = null;
            state = REALIZED;
        }

        @Override
        public synchronized void close() {
            if (state == CLOSED) return;
            deallocate();
            state = CLOSED;
            emit(PlayerListener.CLOSED, null);
        }

        @Override
        public long setMediaTime(long now) throws MediaException {
            if (mediaPlayer != null) {
                try {
                    mediaPlayer.seekTo((int) Math.max(0, now / 1000L));
                } catch (Throwable ignored) {}
            }
            return now;
        }

        @Override
        public long getMediaTime() {
            if (mediaPlayer != null) {
                try {
                    return mediaPlayer.getCurrentPosition() * 1000L;
                } catch (Throwable ignored) {}
            }
            return 0L;
        }

        @Override
        public int getState() { return state; }

        @Override
        public long getDuration() {
            if (mediaPlayer != null) {
                try {
                    int dur = mediaPlayer.getDuration();
                    if (dur >= 0) return dur * 1000L;
                } catch (Throwable ignored) {}
            }
            return TIME_UNKNOWN;
        }

        @Override
        public String getContentType() { return contentType; }

        @Override
        public void setLoopCount(int count) {
            this.loopCount = count;
            if (mediaPlayer != null) {
                try { mediaPlayer.setLooping(count < 0); } catch (Throwable ignored) {}
            }
        }

        @Override
        public void addPlayerListener(PlayerListener playerListener) {
            if (playerListener != null && !listeners.contains(playerListener)) listeners.add(playerListener);
        }

        @Override
        public void removePlayerListener(PlayerListener playerListener) {
            listeners.remove(playerListener);
        }

        private void applyVolume() {
            MmapiAudioManager mgr = J2meRuntimeHost.INSTANCE.getAudioManager();
            if (mgr != null && mediaPlayer != null) {
                mgr.applyGlobalVolume(mediaPlayer, muted ? 0 : level);
            }
        }

        @Override
        public Control getControl(String controlType) {
            if (controlType == null) return null;
            if (controlType.contains("VolumeControl")) return this;
            if (controlType.contains("ToneControl")) return this;
            if (controlType.contains("MIDIControl")) return this;
            if (controlType.contains("TempoControl")) return this;
            J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.media.Player", "getControl(" + controlType + ")", "Unsupported MMAPI control");
            return null;
        }

        @Override
        public Control[] getControls() {
            return new Control[]{this};
        }

        @Override public int getLevel() { return level; }
        @Override public int setLevel(int level) {
            this.level = Math.max(0, Math.min(100, level));
            applyVolume();
            return this.level;
        }
        @Override public boolean isMuted() { return muted; }
        @Override public void setMute(boolean mute) { this.muted = mute; applyVolume(); }
        @Override public void setSequence(byte[] sequence) {}
        @Override public int getTempo() { return tempo; }
        @Override public int setTempo(int millitempo) { this.tempo = millitempo; return tempo; }
        @Override public int[] getBankList(boolean custom) { return new int[]{0}; }
        @Override public int getChannelVolume(int channel) { return level; }
        @Override public int[] getProgram(int channel) { return new int[]{0, 0}; }
        @Override public int[] getProgramList(int bank) { return new int[]{0}; }
        @Override public String getProgramName(int bank, int prog) { return "Piano"; }
        @Override public String getKeyName(int bank, int prog, int key) { return "C"; }
        @Override public boolean isBankQuerySupported() { return false; }
        @Override public int longMidiEvent(byte[] data, int offset, int length) { return length; }
        @Override public void setChannelVolume(int channel, int volume) {}
        @Override public void setProgram(int channel, int bank, int program) {}
        @Override public void shortMidiEvent(int type, int data1, int data2) {}
    }
}
