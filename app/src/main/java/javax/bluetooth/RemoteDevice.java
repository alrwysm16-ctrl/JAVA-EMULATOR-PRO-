package javax.bluetooth;

public class RemoteDevice {
    private final String address;

    protected RemoteDevice(String address) {
        this.address = address != null ? address : "000000000000";
    }

    public String getBluetoothAddress() { return address; }
    public String getFriendlyName(boolean alwaysAsk) { return "RemoteDevice"; }
    public boolean authenticate() { return false; }
    public boolean authorize(javax.microedition.io.Connection conn) { return false; }
    public boolean encrypt(javax.microedition.io.Connection conn, boolean on) { return false; }
    public boolean isAuthenticated() { return false; }
    public boolean isAuthorized(javax.microedition.io.Connection conn) { return false; }
    public boolean isEncrypted() { return false; }
    public boolean isTrustedDevice() { return false; }
}
