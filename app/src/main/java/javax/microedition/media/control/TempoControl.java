package javax.microedition.media.control;

import javax.microedition.media.Control;

public interface TempoControl extends Control {
    int getTempo();
    int setTempo(int millitempo);
}
