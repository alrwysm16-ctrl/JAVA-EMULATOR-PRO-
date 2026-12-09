package javax.bluetooth;

import com.example.j2me.engine.DiagnosticLogLevel;
import com.example.j2me.runtime.J2meRuntimeHost;

public class DiscoveryAgent {
    public static final int NOT_DISCOVERABLE = 0;
    public static final int GIAC = 0x9E8B33;
    public static final int LIAC = 0x9E8B00;
    public static final int CACHED = 0x00;
    public static final int PREKNOWN = 0x01;

    DiscoveryAgent() {}

    public RemoteDevice[] retrieveDevices(int option) {
        return new RemoteDevice[0];
    }

    public boolean startInquiry(int accessCode, DiscoveryListener listener) throws BluetoothStateException {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.bluetooth.DiscoveryAgent", "startInquiry", "Bluetooth device scan stubbed");
        if (listener != null) {
            listener.inquiryCompleted(DiscoveryListener.INQUIRY_COMPLETED);
        }
        return false;
    }

    public boolean cancelInquiry(DiscoveryListener listener) {
        return true;
    }

    public int searchServices(int[] attrSet, UUID[] uuidSet, RemoteDevice btDev, DiscoveryListener discListener) throws BluetoothStateException {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.bluetooth.DiscoveryAgent", "searchServices", "Bluetooth service discovery stubbed");
        if (discListener != null) {
            discListener.serviceSearchCompleted(1, DiscoveryListener.SERVICE_SEARCH_NO_RECORDS);
        }
        return 1;
    }

    public boolean cancelServiceSearch(int transID) { return true; }
    public String selectService(UUID uuid, int security, boolean master) throws BluetoothStateException {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.bluetooth.DiscoveryAgent", "selectService", "Bluetooth selectService unavailable");
        return null;
    }
}
