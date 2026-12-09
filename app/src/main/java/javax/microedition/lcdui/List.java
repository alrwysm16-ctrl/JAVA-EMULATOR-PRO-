package javax.microedition.lcdui;

import com.example.j2me.runtime.J2meRuntimeHost;
import java.util.ArrayList;

public class List extends Screen implements Choice {
    public static final Command SELECT_COMMAND = new Command("", Command.SCREEN, 0);

    private final int listType;
    private final ArrayList<String> items = new ArrayList<>();
    private final ArrayList<Image> images = new ArrayList<>();
    private final ArrayList<Boolean> selectedFlags = new ArrayList<>();
    private final ArrayList<Font> fonts = new ArrayList<>();
    private Command selectCommand = SELECT_COMMAND;
    private int highlightedIndex = 0;
    private int fitPolicy = TEXT_WRAP_DEFAULT;

    public List(String title, int listType) {
        setTitle(title);
        this.listType = listType;
    }

    public List(String title, int listType, String[] stringElements, Image[] imageElements) {
        this(title, listType);
        if (stringElements != null) {
            for (int i = 0; i < stringElements.length; i++) {
                Image img = (imageElements != null && i < imageElements.length) ? imageElements[i] : null;
                append(stringElements[i], img);
            }
        }
    }

    public int size() { return items.size(); }
    public String getString(int elementNum) { return items.get(elementNum); }
    public Image getImage(int elementNum) { return images.get(elementNum); }

    public int append(String stringPart, Image imagePart) {
        items.add(stringPart != null ? stringPart : "");
        images.add(imagePart);
        selectedFlags.add(items.size() == 1 && listType == IMPLICIT);
        fonts.add(Font.getDefaultFont());
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
        return items.size() - 1;
    }

    public void insert(int elementNum, String stringPart, Image imagePart) {
        items.add(elementNum, stringPart != null ? stringPart : "");
        images.add(elementNum, imagePart);
        selectedFlags.add(elementNum, false);
        fonts.add(elementNum, Font.getDefaultFont());
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }

    public void delete(int elementNum) {
        items.remove(elementNum);
        images.remove(elementNum);
        selectedFlags.remove(elementNum);
        fonts.remove(elementNum);
        if (highlightedIndex >= items.size()) highlightedIndex = Math.max(0, items.size() - 1);
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }

    public void deleteAll() {
        items.clear();
        images.clear();
        selectedFlags.clear();
        fonts.clear();
        highlightedIndex = 0;
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }

    public void set(int elementNum, String stringPart, Image imagePart) {
        items.set(elementNum, stringPart != null ? stringPart : "");
        images.set(elementNum, imagePart);
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }

    public boolean isSelected(int elementNum) {
        return elementNum >= 0 && elementNum < selectedFlags.size() && selectedFlags.get(elementNum);
    }

    public int getSelectedIndex() {
        if (listType == MULTIPLE) return -1;
        for (int i = 0; i < selectedFlags.size(); i++) {
            if (selectedFlags.get(i)) return i;
        }
        return items.isEmpty() ? -1 : highlightedIndex;
    }

    public int getSelectedFlags(boolean[] out) {
        int count = 0;
        for (int i = 0; i < selectedFlags.size() && i < out.length; i++) {
            out[i] = selectedFlags.get(i);
            if (out[i]) count++;
        }
        return count;
    }

    public void setSelectedIndex(int elementNum, boolean selected) {
        if (elementNum < 0 || elementNum >= selectedFlags.size()) return;
        if (listType != MULTIPLE && selected) {
            for (int i = 0; i < selectedFlags.size(); i++) selectedFlags.set(i, false);
            highlightedIndex = elementNum;
        }
        selectedFlags.set(elementNum, selected);
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }

    public void setSelectedFlags(boolean[] selectedArray) {
        for (int i = 0; i < selectedFlags.size() && i < selectedArray.length; i++) {
            selectedFlags.set(i, selectedArray[i]);
        }
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }

    public void setSelectCommand(Command command) { this.selectCommand = command; }
    public void setFitPolicy(int fitPolicy) { this.fitPolicy = fitPolicy; }
    public int getFitPolicy() { return fitPolicy; }
    public void setFont(int elementNum, Font font) { fonts.set(elementNum, font); }
    public Font getFont(int elementNum) { return fonts.get(elementNum); }

    @Override
    public void _hostKeyPressed(int keyCode) {
        if ((keyCode == -1 || keyCode == Canvas.KEY_NUM2) && !items.isEmpty()) {
            highlightedIndex = (highlightedIndex - 1 + items.size()) % items.size();
            if (listType == IMPLICIT) setSelectedIndex(highlightedIndex, true);
            J2meRuntimeHost.INSTANCE.requestRepaint(this);
            return;
        }
        if ((keyCode == -2 || keyCode == Canvas.KEY_NUM8) && !items.isEmpty()) {
            highlightedIndex = (highlightedIndex + 1) % items.size();
            if (listType == IMPLICIT) setSelectedIndex(highlightedIndex, true);
            J2meRuntimeHost.INSTANCE.requestRepaint(this);
            return;
        }
        if (keyCode == -5 || keyCode == Canvas.KEY_NUM5 || keyCode == 10) {
            if (!items.isEmpty()) {
                if (listType == MULTIPLE) {
                    setSelectedIndex(highlightedIndex, !isSelected(highlightedIndex));
                } else {
                    setSelectedIndex(highlightedIndex, true);
                }
                if (listType == IMPLICIT && commandListener != null && selectCommand != null) {
                    commandListener.commandAction(selectCommand, this);
                    return;
                }
            }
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
        g.drawString(getTitle() != null ? getTitle() : "Menu", 8, 4, Graphics.TOP | Graphics.LEFT);

        int y = 28;
        int rowH = 22;
        int maxRows = Math.max(1, (height - 54) / rowH);
        int start = Math.max(0, highlightedIndex - maxRows + 1);
        g.setFont(Font.getDefaultFont());
        for (int i = start; i < items.size() && i < start + maxRows; i++) {
            boolean isH = (i == highlightedIndex);
            if (isH) {
                g.setColor(0x7B2CBF);
                g.fillRect(4, y, width - 8, rowH - 2);
            }
            g.setColor(isH ? 0xFFFFFF : 0xD8CEF0);
            String prefix = (listType == MULTIPLE) ? (isSelected(i) ? "[x] " : "[ ] ") : "";
            g.drawString(prefix + items.get(i), 10, y + 3, Graphics.TOP | Graphics.LEFT);
            y += rowH;
        }
        drawCommandBar(g, width, height);
    }
}
