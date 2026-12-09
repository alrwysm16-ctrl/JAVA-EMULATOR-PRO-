package javax.bluetooth;

import com.example.j2me.engine.DiagnosticLogLevel;
import com.example.j2me.runtime.J2meRuntimeHost;

public class LocalDevice {
    private static final LocalDevice INSTANCE = new LocalDevice();
    private final DiscoveryAgent agent = new DiscoveryAgent();
    private int discoverable = DiscoveryAgent.NOT_DISCOVERABLE;

    private LocalDevice() {}

    public static LocalDevice getLocalDevice() throws BluetoothStateException {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.bluetooth.LocalDevice", "getLocalDevice", "Bluetooth radio stubbed");
        return INSTANCE;
    }

    public static boolean isPowerOn() { return false; }
    public DiscoveryAgent getDiscoveryAgent() { return agent; }
    public String getFriendlyName() { return "JAVA_EMU_BT"; }
    public DeviceClass getDeviceClass() { return new DeviceClass(0); }
    public boolean setDiscoverable(int mode) throws BluetoothStateException {
        this.discoverable = mode;
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.bluetooth.LocalDevice", "setDiscoverable", "Bluetooth advertising unavailable");
        return false;
    }
    public int getDiscoverable() { return discoverable; }
    public static String getProperty(String property) {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.bluetooth.LocalDevice", "getProperty(" + property + ")", "Bluetooth property unavailable");
        return null;
    }
    public String getBluetoothAddress() { return "001122334455"; }
    public ServiceRecord getRecord(javax.microedition.io.Connection notifier) {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.bluetooth.LocalDevice", "getRecord", "Bluetooth SDP record unavailable");
        return null;
    }
    public void updateRecord(ServiceRecord srvRecord) throws javax.bluetooth.BluetoothStateException {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.bluetooth.LocalDevice", "updateRecord", "Bluetooth SDP update stubbed");
    }
}
