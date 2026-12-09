package com.siemens.mp.game;

public class MelodyComposer {
    private int bpm = 120;
    private int firstNote = 69;

    public MelodyComposer() {}
    public MelodyComposer(int[] notes, int bpm) {
        this.bpm = bpm;
        if (notes != null && notes.length > 0) this.firstNote = notes[0];
    }

    public void setBPM(int bpm) { this.bpm = bpm; }
    public int length() { return 1; }
    public void appendNote(int note, int length) { this.firstNote = note; }
    public void resetMelody() {}
    public Melody getMelody() { return new Melody(firstNote, Math.max(60, 60000 / Math.max(40, bpm))); }
}
