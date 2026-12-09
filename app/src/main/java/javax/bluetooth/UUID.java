package javax.bluetooth;

public class UUID {
    private final String value;

    public UUID(long uuidValue) {
        this.value = Long.toHexString(uuidValue);
    }

    public UUID(String uuidValue, boolean shortUUID) {
        if (uuidValue == null) throw new NullPointerException("uuidValue");
        this.value = uuidValue;
    }

    @Override
    public String toString() { return value; }
}
