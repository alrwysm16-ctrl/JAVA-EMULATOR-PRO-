package javax.bluetooth;

import com.example.j2me.engine.DiagnosticLogLevel;
import com.example.j2me.runtime.J2meRuntimeHost;

public class DataElement {
    public static final int NULL = 0x0000;
    public static final int U_INT_1 = 0x0008;
    public static final int U_INT_2 = 0x0009;
    public static final int U_INT_4 = 0x000A;
    public static final int U_INT_8 = 0x000B;
    public static final int INT_1 = 0x0010;
    public static final int INT_2 = 0x0011;
    public static final int INT_4 = 0x0012;
    public static final int INT_8 = 0x0013;
    public static final int UUID = 0x0018;
    public static final int STRING = 0x0020;
    public static final int BOOL = 0x0028;
    public static final int DATSEQ = 0x0030;
    public static final int DATALT = 0x0038;
    public static final int URL = 0x0040;

    private final int type;
    private Object value;

    public DataElement(int valueType) { this.type = valueType; }
    public DataElement(boolean bool) { this.type = BOOL; this.value = bool; }
    public DataElement(int valueType, long value) { this.type = valueType; this.value = value; }
    public DataElement(int valueType, Object value) { this.type = valueType; this.value = value; }

    public int getDataType() { return type; }
    public Object getValue() { return value; }
    public boolean getBoolean() { return value instanceof Boolean ? (Boolean) value : false; }
    public long getLong() { return value instanceof Number ? ((Number) value).longValue() : 0L; }
    public void addElement(DataElement elem) {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.bluetooth.DataElement", "addElement", "Bluetooth data element stubbed");
    }
}
