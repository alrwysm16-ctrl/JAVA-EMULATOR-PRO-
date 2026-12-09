package javax.microedition.lcdui;

public class TextField extends Item {
    public static final int ANY = 0;
    public static final int EMAILADDR = 1;
    public static final int NUMERIC = 2;
    public static final int PHONENUMBER = 3;
    public static final int URL = 4;
    public static final int DECIMAL = 5;
    public static final int PASSWORD = 0x10000;
    public static final int UNEDITABLE = 0x20000;
    public static final int SENSITIVE = 0x40000;
    public static final int NON_PREDICTIVE = 0x80000;
    public static final int INITIAL_CAPS_WORD = 0x100000;
    public static final int INITIAL_CAPS_SENTENCE = 0x200000;

    private final StringBuilder buffer = new StringBuilder();
    private int maxSize;
    private int constraints;

    public TextField(String label, String text, int maxSize, int constraints) {
        super(label);
        this.maxSize = Math.max(1, maxSize);
        this.constraints = constraints;
        if (text != null) setString(text);
    }

    public String getString() { return buffer.toString(); }

    public void setString(String text) {
        buffer.setLength(0);
        if (text != null) buffer.append(text.length() > maxSize ? text.substring(0, maxSize) : text);
        repaintOwner();
    }

    public int getChars(char[] data) {
        int len = Math.min(data.length, buffer.length());
        buffer.getChars(0, len, data, 0);
        return len;
    }

    public void setChars(char[] data, int offset, int length) {
        if (data == null) setString("");
        else setString(new String(data, offset, length));
    }

    public void insert(String src, int position) {
        int pos = Math.max(0, Math.min(position, buffer.length()));
        if (src != null) buffer.insert(pos, src);
        if (buffer.length() > maxSize) buffer.setLength(maxSize);
        notifyStateChanged();
        repaintOwner();
    }

    public void delete(int offset, int length) {
        int start = Math.max(0, Math.min(offset, buffer.length()));
        int end = Math.max(start, Math.min(start + length, buffer.length()));
        buffer.delete(start, end);
        notifyStateChanged();
        repaintOwner();
    }

    public int getMaxSize() { return maxSize; }
    public int setMaxSize(int maxSize) {
        this.maxSize = Math.max(1, maxSize);
        if (buffer.length() > this.maxSize) buffer.setLength(this.maxSize);
        return this.maxSize;
    }

    public int size() { return buffer.length(); }
    public int getCaretPosition() { return buffer.length(); }
    public void setConstraints(int constraints) { this.constraints = constraints; }
    public int getConstraints() { return constraints; }
    public void setInitialInputMode(String characterSubset) {}

    @Override
    public String renderSummary() {
        String l = getLabel() != null ? getLabel() + ": " : "";
        return l + "[" + buffer.toString() + "]";
    }
}
