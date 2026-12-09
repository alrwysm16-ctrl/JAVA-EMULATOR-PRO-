package javax.microedition.location;

import com.example.j2me.engine.DiagnosticLogLevel;
import com.example.j2me.runtime.J2meRuntimeHost;

public class LocationProvider {
    public static final int AVAILABLE = 1;
    public static final int TEMPORARILY_UNAVAILABLE = 2;
    public static final int OUT_OF_SERVICE = 3;

    private static final LocationProvider INSTANCE = new LocationProvider();

    protected LocationProvider() {}

    public static LocationProvider getInstance(Criteria criteria) throws LocationException {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.location.LocationProvider", "getInstance", "JSR-179 GPS provider stubbed");
        return INSTANCE;
    }

    public static Location getLastKnownLocation() {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.location.LocationProvider", "getLastKnownLocation", "JSR-179 fallback location");
        return new Location();
    }
    public Location getLocation(int timeout) throws LocationException, InterruptedException {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.location.LocationProvider", "getLocation", "JSR-179 fallback location");
        return new Location();
    }
    public int getState() { return TEMPORARILY_UNAVAILABLE; }
    public void setLocationListener(LocationListener listener, int interval, int timeout, int maxAge) {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.location.LocationProvider", "setLocationListener", "JSR-179 listener stubbed");
    }
    public void reset() {}
}
