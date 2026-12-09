package javax.microedition.lcdui;

import android.graphics.Paint;
import android.graphics.Typeface;

public final class Font {
    public static final int STYLE_PLAIN = 0;
    public static final int STYLE_BOLD = 1;
    public static final int STYLE_ITALIC = 2;
    public static final int STYLE_UNDERLINED = 4;

    public static final int SIZE_SMALL = 8;
    public static final int SIZE_MEDIUM = 0;
    public static final int SIZE_LARGE = 16;

    public static final int FACE_SYSTEM = 0;
    public static final int FACE_MONOSPACE = 32;
    public static final int FACE_PROPORTIONAL = 64;

    public static final int FONT_STATIC_TEXT = 0;
    public static final int FONT_INPUT_TEXT = 1;

    private static final Font DEFAULT_FONT = new Font(FACE_SYSTEM, STYLE_PLAIN, SIZE_MEDIUM);

    private final int face;
    private final int style;
    private final int size;
    private final Paint paint;

    private Font(int face, int style, int size) {
        this.face = face;
        this.style = style;
        this.size = size;
        this.paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float pxSize;
        if (size == SIZE_SMALL) pxSize = 11f;
        else if (size == SIZE_LARGE) pxSize = 17f;
        else pxSize = 13.5f;
        this.paint.setTextSize(pxSize);

        int tfStyle = Typeface.NORMAL;
        if ((style & STYLE_BOLD) != 0 && (style & STYLE_ITALIC) != 0) tfStyle = Typeface.BOLD_ITALIC;
        else if ((style & STYLE_BOLD) != 0) tfStyle = Typeface.BOLD;
        else if ((style & STYLE_ITALIC) != 0) tfStyle = Typeface.ITALIC;

        Typeface baseTf = (face == FACE_MONOSPACE) ? Typeface.MONOSPACE : Typeface.SANS_SERIF;
        this.paint.setTypeface(Typeface.create(baseTf, tfStyle));
        if ((style & STYLE_UNDERLINED) != 0) {
            this.paint.setUnderlineText(true);
        }
    }

    public static Font getDefaultFont() {
        return DEFAULT_FONT;
    }

    public static Font getFont(int fontSpecifier) {
        return DEFAULT_FONT;
    }

    public static Font getFont(int face, int style, int size) {
        if (face == FACE_SYSTEM && style == STYLE_PLAIN && size == SIZE_MEDIUM) {
            return DEFAULT_FONT;
        }
        return new Font(face, style, size);
    }

    public int getFace() { return face; }
    public int getStyle() { return style; }
    public int getSize() { return size; }
    public boolean isPlain() { return style == STYLE_PLAIN; }
    public boolean isBold() { return (style & STYLE_BOLD) != 0; }
    public boolean isItalic() { return (style & STYLE_ITALIC) != 0; }
    public boolean isUnderlined() { return (style & STYLE_UNDERLINED) != 0; }

    public int getHeight() {
        Paint.FontMetrics fm = paint.getFontMetrics();
        return Math.max(10, Math.round(fm.descent - fm.ascent + 2f));
    }

    public int getBaselinePosition() {
        return Math.max(8, Math.round(-paint.getFontMetrics().ascent));
    }

    public int charWidth(char ch) {
        return Math.max(1, Math.round(paint.measureText(String.valueOf(ch))));
    }

    public int charsWidth(char[] ch, int offset, int length) {
        if (ch == null || length <= 0 || offset < 0 || offset + length > ch.length) return 0;
        return Math.round(paint.measureText(ch, offset, length));
    }

    public int stringWidth(String str) {
        if (str == null || str.isEmpty()) return 0;
        return Math.round(paint.measureText(str));
    }

    public int substringWidth(String str, int offset, int len) {
        if (str == null || len <= 0 || offset < 0 || offset + len > str.length()) return 0;
        return Math.round(paint.measureText(str, offset, offset + len));
    }

    public Paint getPaint() {
        return paint;
    }
}
