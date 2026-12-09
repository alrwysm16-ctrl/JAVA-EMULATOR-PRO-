package javax.microedition.lcdui;

import java.util.Date;
import java.util.TimeZone;

public class DateField extends Item {
    public static final int DATE = 1;
    public static final int TIME = 2;
    public static final int DATE_TIME = 3;

    private Date date;
    private int inputMode;

    public DateField(String label, int mode) {
        this(label, mode, null);
    }

    public DateField(String label, int mode, TimeZone timeZone) {
        super(label);
        this.inputMode = mode;
    }

    public Date getDate() { return date; }
    public void setDate(Date date) { this.date = date; repaintOwner(); }
    public int getInputMode() { return inputMode; }
    public void setInputMode(int mode) { this.inputMode = mode; }
}
