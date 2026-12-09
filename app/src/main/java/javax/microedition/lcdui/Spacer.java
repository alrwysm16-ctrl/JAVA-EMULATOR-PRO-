package javax.microedition.lcdui;

public class Spacer extends Item {
    private int minWidth;
    private int minHeight;

    public Spacer(int minWidth, int minHeight) {
        super(null);
        this.minWidth = minWidth;
        this.minHeight = minHeight;
    }

    public void setMinimumSize(int minWidth, int minHeight) {
        this.minWidth = minWidth;
        this.minHeight = minHeight;
    }

    @Override
    public int getMinimumWidth() { return minWidth; }
    @Override
    public int getMinimumHeight() { return minHeight; }
}
