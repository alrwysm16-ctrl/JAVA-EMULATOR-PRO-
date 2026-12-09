package javax.microedition.pim;

public interface PIMItem {
    int BINARY = 0;
    int BOOLEAN = 1;
    int DATE = 2;
    int INT = 3;
    int STRING = 4;
    int STRING_ARRAY = 5;
    int ATTR_NONE = 0;

    PIMList getPIMList();
    void commit() throws PIMException;
    boolean isModified();
    int[] getFields();
    int getAttributes(int field, int index);
    void addString(int field, int attributes, String value);
    String getString(int field, int index);
    int countValues(int field);
    void removeValue(int field, int index);
}
