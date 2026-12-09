package javax.microedition.lcdui;

public class Gauge extends Item {
    public static final int INDEFINITE = -1;
    public static final int CONTINUOUS_IDLE = 0;
    public static final int INCREMENTAL_IDLE = 1;
    public static final int CONTINUOUS_RUNNING = 2;
    public static final int INCREMENTAL_UPDATING = 3;

    private final boolean interactive;
    private int maxValue;
    private int value;

    public Gauge(String label, boolean interactive, int maxValue, int initialValue) {
        super(label);
        this.interactive = interactive;
        this.maxValue = maxValue;
        this.value = Math.max(0, initialValue);
    }

    public boolean isInteractive() { return interactive; }
    public int getMaxValue() { return maxValue; }
    public void setMaxValue(int maxValue) { this.maxValue = maxValue; repaintOwner(); }
    public int getValue() { return value; }
    public void setValue(int value) { this.value = Math.max(0, value); repaintOwner(); }

    @Override
    public String renderSummary() {
        String l = getLabel() != null ? getLabel() + " " : "";
        return l + "[" + value + "/" + maxValue + "]";
    }
}
