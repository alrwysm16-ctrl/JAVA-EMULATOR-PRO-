package com.mascotcapsule.micro3d.v3;

import com.example.j2me.runtime.J2meRuntimeHost;
import java.io.IOException;

public class ActionTable {
    private final byte[] rawData;
    private int numActions = 1;

    public ActionTable(byte[] data) {
        if (data == null) throw new NullPointerException();
        this.rawData = data.clone();
        parseHeader();
    }

    public ActionTable(String name) throws IOException {
        if (name == null) throw new NullPointerException();
        byte[] data = J2meRuntimeHost.INSTANCE.readResourceBytes(name, null);
        if (data == null || data.length == 0) {
            throw new IOException("ActionTable not found: " + name);
        }
        this.rawData = data;
        parseHeader();
    }

    private void parseHeader() {
        if (rawData.length >= 8 && rawData[0] == 'M' && rawData[1] == 'T') {
            int count = (rawData[6] & 0xFF) | ((rawData[7] & 0xFF) << 8);
            if (count > 0 && count < 256) numActions = count;
        }
    }

    public final int getNumAction() { return numActions; }
    public final int getNumActions() { return numActions; }
    public final int getNumFrame(int action) { return getNumFrames(action); }
    public final int getNumFrames(int action) { return 30; }
    public final void dispose() {}
}
