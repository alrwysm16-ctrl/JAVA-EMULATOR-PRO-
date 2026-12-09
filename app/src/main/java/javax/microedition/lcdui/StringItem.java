package javax.microedition.lcdui;

public class StringItem extends Item {
    private String text;
    private int appearanceMode;
    private Font font = Font.getDefaultFont();

    public StringItem(String label, String text) {
        this(label, text, PLAIN);
    }

    public StringItem(String label, String text, int appearanceMode) {
        super(label);
        this.text = text;
        this.appearanceMode = appearanceMode;
    }

    public String getText() { return text; }
    public void setText(String text) {
        this.text = text;
        repaintOwner();
    }
    public int getAppearanceMode() { return appearanceMode; }
    public void setFont(Font font) { this.font = font != null ? font : Font.getDefaultFont(); }
    public Font getFont() { return font; }

    @Override
    public String renderSummary() {
        String l = getLabel();
        String t = text != null ? text : "";
        return (l != null && !l.isEmpty()) ? (l + ": " + t) : t;
    }
}
