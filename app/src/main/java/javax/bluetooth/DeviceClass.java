package javax.bluetooth;

public class DeviceClass {
    private final int record;

    public DeviceClass(int record) { this.record = record; }
    public int getServiceClasses() { return record & 0x00FFE000; }
    public int getMajorDeviceClass() { return record & 0x00001F00; }
    public int getMinorDeviceClass() { return record & 0x000000FC; }
}
