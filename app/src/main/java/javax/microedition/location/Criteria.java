package javax.microedition.location;

public class Criteria {
    public static final int NO_REQUIREMENT = 0;
    public static final int POWER_USAGE_LOW = 1;
    public static final int POWER_USAGE_MEDIUM = 2;
    public static final int POWER_USAGE_HIGH = 3;

    private int horizontalAccuracy = NO_REQUIREMENT;
    private int verticalAccuracy = NO_REQUIREMENT;
    private int preferredPowerConsumption = NO_REQUIREMENT;

    public int getHorizontalAccuracy() { return horizontalAccuracy; }
    public void setHorizontalAccuracy(int accuracy) { this.horizontalAccuracy = accuracy; }
    public int getVerticalAccuracy() { return verticalAccuracy; }
    public void setVerticalAccuracy(int accuracy) { this.verticalAccuracy = accuracy; }
    public int getPreferredPowerConsumption() { return preferredPowerConsumption; }
    public void setPreferredPowerConsumption(int level) { this.preferredPowerConsumption = level; }
    public void setCostAllowed(boolean costAllowed) {}
    public boolean isAllowedToCost() { return false; }
    public void setSpeedAndCourseRequired(boolean required) {}
    public void setAltitudeRequired(boolean required) {}
    public void setAddressInfoRequired(boolean required) {}
}
