package javax.microedition.pim;

import java.util.Collections;
import java.util.Enumeration;

public interface PIMList {
    String getName();
    void close() throws PIMException;
    Enumeration items() throws PIMException;
    Enumeration items(PIMItem matchingItem) throws PIMException;
    Enumeration items(String matchingValue) throws PIMException;
    boolean isSupportedField(int field);
    int[] getSupportedFields();
    String[] getCategories() throws PIMException;
}
