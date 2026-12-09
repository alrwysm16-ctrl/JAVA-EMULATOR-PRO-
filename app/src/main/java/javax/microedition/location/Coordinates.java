package javax.microedition.location;

public class Coordinates {
    private double latitude;
    private double longitude;
    private float altitude;

    public Coordinates(double latitude, double longitude, float altitude) {
        this.latitude = latitude;
        this.longitude = longitude;
        this.altitude = altitude;
    }

    public double getLatitude() { return latitude; }
    public double getLongitude() { return longitude; }
    public float getAltitude() { return altitude; }
    public void setLatitude(double lat) { this.latitude = lat; }
    public void setLongitude(double lon) { this.longitude = lon; }
    public void setAltitude(float alt) { this.altitude = alt; }

    public float distance(Coordinates to) {
        if (to == null) return 0f;
        double dLat = Math.toRadians(to.latitude - latitude);
        double dLon = Math.toRadians(to.longitude - longitude);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(latitude)) * Math.cos(Math.toRadians(to.latitude)) *
            Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return (float) (6371000.0 * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a)));
    }
}
