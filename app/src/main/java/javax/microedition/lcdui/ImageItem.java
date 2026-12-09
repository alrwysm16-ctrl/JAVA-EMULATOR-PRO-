package javax.microedition.lcdui;

public class ImageItem extends Item {
    public static final int LAYOUT_DEFAULT = Item.LAYOUT_DEFAULT;
    public static final int LAYOUT_LEFT = Item.LAYOUT_LEFT;
    public static final int LAYOUT_RIGHT = Item.LAYOUT_RIGHT;
    public static final int LAYOUT_CENTER = Item.LAYOUT_CENTER;
    public static final int LAYOUT_NEWLINE_BEFORE = Item.LAYOUT_NEWLINE_BEFORE;
    public static final int LAYOUT_NEWLINE_AFTER = Item.LAYOUT_NEWLINE_AFTER;

    private Image img;
    private String altText;
    private int appearanceMode;

    public ImageItem(String label, Image img, int layout, String altText) {
        this(label, img, layout, altText, PLAIN);
    }

    public ImageItem(String label, Image image, int layout, String altText, int appearanceMode) {
        super(label);
        this.img = image;
        setLayout(layout);
        this.altText = altText;
        this.appearanceMode = appearanceMode;
    }

    public Image getImage() { return img; }
    public void setImage(Image img) {
        this.img = img;
        repaintOwner();
    }
    public String getAltText() { return altText; }
    public void setAltText(String text) { this.altText = text; }
    public int getAppearanceMode() { return appearanceMode; }

    @Override
    public String renderSummary() {
        String l = getLabel();
        if (l != null && !l.isEmpty()) return l;
        return altText != null ? altText : "[Image]";
    }
}
