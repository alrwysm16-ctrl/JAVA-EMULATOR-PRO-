package javax.microedition.pim;

import com.example.j2me.engine.DiagnosticLogLevel;
import com.example.j2me.runtime.J2meRuntimeHost;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Collections;
import java.util.Enumeration;

public class PIM {
    public static final int CONTACT_LIST = 1;
    public static final int EVENT_LIST = 2;
    public static final int TODO_LIST = 3;
    public static final int READ_ONLY = 1;
    public static final int WRITE_ONLY = 2;
    public static final int READ_WRITE = 3;

    private static final PIM INSTANCE = new PIM();

    protected PIM() {}

    public static PIM getInstance() {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.pim.PIM", "getInstance", "JSR-75 PIM contacts/events stubbed");
        return INSTANCE;
    }

    public PIMList openPIMList(int pimListType, int mode) throws PIMException {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.pim.PIM", "openPIMList", "Empty PIM list stubbed");
        return new StubPimList("Default");
    }

    public PIMList openPIMList(int pimListType, int mode, String name) throws PIMException {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.pim.PIM", "openPIMList", "Empty PIM list stubbed");
        return new StubPimList(name != null ? name : "Default");
    }

    public String[] listPIMLists(int pimListType) {
        return new String[0];
    }

    public PIMItem[] fromSerialFormat(InputStream is, String enc) throws PIMException {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.pim.PIM", "fromSerialFormat", "PIM serialization stubbed");
        return new PIMItem[0];
    }

    public void toSerialFormat(PIMItem item, OutputStream os, String enc, String dataFormat) throws PIMException {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.pim.PIM", "toSerialFormat", "PIM serialization stubbed");
    }

    public String[] supportedSerialFormats(int pimListType) {
        return new String[0];
    }

    private static class StubPimList implements PIMList {
        private final String name;
        StubPimList(String name) { this.name = name; }
        @Override public String getName() { return name; }
        @Override public void close() {}
        @Override public Enumeration items() { return Collections.emptyEnumeration(); }
        @Override public Enumeration items(PIMItem matchingItem) { return Collections.emptyEnumeration(); }
        @Override public Enumeration items(String matchingValue) { return Collections.emptyEnumeration(); }
        @Override public boolean isSupportedField(int field) { return false; }
        @Override public int[] getSupportedFields() { return new int[0]; }
        @Override public String[] getCategories() { return new String[0]; }
    }
}
