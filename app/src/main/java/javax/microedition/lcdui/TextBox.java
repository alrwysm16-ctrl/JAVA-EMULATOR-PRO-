package javax.microedition.lcdui;

import com.example.j2me.runtime.J2meRuntimeHost;

public class TextBox extends Screen {
    private final StringBuilder buffer = new StringBuilder();
    private int maxSize;
    private int constraints;

    public TextBox(String title, String text, int maxSize, int constraints) {
        setTitle(title);
        this.maxSize = Math.max(1, maxSize);
        this.constraints = constraints;
        if (text != null) setString(text);
    }

    public String getString() { return buffer.toString(); }

    public void setString(String text) {
        buffer.setLength(0);
        if (text != null) {
            buffer.append(text.length() > maxSize ? text.substring(0, maxSize) : text);
        }
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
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
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }

    public void delete(int offset, int length) {
        int start = Math.max(0, Math.min(offset, buffer.length()));
        int end = Math.max(start, Math.min(start + length, buffer.length()));
        buffer.delete(start, end);
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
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
    public void _hostKeyPressed(int keyCode) {
        if (keyCode >= 32 && keyCode <= 126 && buffer.length() < maxSize) {
            buffer.append((char) keyCode);
            J2meRuntimeHost.INSTANCE.requestRepaint(this);
            return;
        }
        if ((keyCode == 8 || keyCode == -8) && buffer.length() > 0) {
            buffer.deleteCharAt(buffer.length() - 1);
            J2meRuntimeHost.INSTANCE.requestRepaint(this);
            return;
        }
        super._hostKeyPressed(keyCode);
    }

    @Override
    public void _hostRender(Graphics g, int width, int height) {
        g.setColor(0x120A24);
        g.fillRect(0, 0, width, height);
        g.setColor(0x5A189A);
        g.fillRect(0, 0, width, 24);
        g.setColor(0xFFFFFF);
        g.setFont(Font.getFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_MEDIUM));
        g.drawString(getTitle() != null ? getTitle() : "Input", 8, 4, Graphics.TOP | Graphics.LEFT);

        g.setColor(0x1E1538);
        g.fillRect(8, 34, width - 16, Math.max(36, height - 68));
        g.setColor(0x00F5D4);
        g.drawRect(8, 34, width - 16, Math.max(36, height - 68));
        g.setColor(0xFFFFFF);
        g.setFont(Font.getDefaultFont());
        g.drawString(buffer.toString() + "_", 14, 42, Graphics.TOP | Graphics.LEFT);
        drawCommandBar(g, width, height);
    }
}
