package javax.microedition.location;

public class Location {
    private final QualifiedCoordinates coords = new QualifiedCoordinates(0.0, 0.0, 0f, 100f, 100f);

    public boolean isValid() { return false; }
    public long getTimestamp() { return System.currentTimeMillis(); }
    public QualifiedCoordinates getQualifiedCoordinates() { return coords; }
    public float getSpeed() { return 0f; }
    public float getCourse() { return 0f; }
    public int getLocationMethod() { return 0; }
    public AddressInfo getAddressInfo() { return new AddressInfo(); }
}
