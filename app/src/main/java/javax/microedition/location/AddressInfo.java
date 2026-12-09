package javax.microedition.location;

public class AddressInfo {
    public static final int EXTENSION = 1;
    public static final int STREET = 2;
    public static final int POSTAL_CODE = 3;
    public static final int CITY = 4;
    public static final int COUNTY = 5;
    public static final int STATE = 6;
    public static final int COUNTRY = 7;

    private final String[] fields = new String[20];
    public String getField(int field) { return (field >= 0 && field < fields.length) ? fields[field] : null; }
    public void setField(int field, String value) { if (field >= 0 && field < fields.length) fields[field] = value; }
}
