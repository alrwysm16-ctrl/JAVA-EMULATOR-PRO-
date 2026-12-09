package javax.microedition.media.control;

import javax.microedition.media.Control;

public interface MIDIControl extends Control {
    int NOTE_ON = 0x90;
    int CONTROL_CHANGE = 0xB0;

    int[] getBankList(boolean custom);
    int getChannelVolume(int channel);
    int[] getProgram(int channel);
    int[] getProgramList(int bank);
    String getProgramName(int bank, int prog);
    String getKeyName(int bank, int prog, int key);
    boolean isBankQuerySupported();
    int longMidiEvent(byte[] data, int offset, int length);
    void setChannelVolume(int channel, int volume);
    void setProgram(int channel, int bank, int program);
    void shortMidiEvent(int type, int data1, int data2);
}
