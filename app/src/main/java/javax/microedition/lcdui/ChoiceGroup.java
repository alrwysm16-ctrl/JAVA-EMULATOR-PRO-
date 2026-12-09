package javax.microedition.lcdui;

import java.util.ArrayList;

public class ChoiceGroup extends Item implements Choice {
    private final int choiceType;
    private final ArrayList<String> items = new ArrayList<>();
    private final ArrayList<Image> images = new ArrayList<>();
    private final ArrayList<Boolean> selectedFlags = new ArrayList<>();
    private final ArrayList<Font> fonts = new ArrayList<>();
    private int fitPolicy = TEXT_WRAP_DEFAULT;

    public ChoiceGroup(String label, int choiceType) {
        super(label);
        this.choiceType = choiceType;
    }

    public ChoiceGroup(String label, int choiceType, String[] stringElements, Image[] imageElements) {
        this(label, choiceType);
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
        selectedFlags.add(items.size() == 1 && choiceType != MULTIPLE);
        fonts.add(Font.getDefaultFont());
        repaintOwner();
        return items.size() - 1;
    }

    public void insert(int elementNum, String stringPart, Image imagePart) {
        items.add(elementNum, stringPart != null ? stringPart : "");
        images.add(elementNum, imagePart);
        selectedFlags.add(elementNum, false);
        fonts.add(elementNum, Font.getDefaultFont());
        repaintOwner();
    }

    public void delete(int elementNum) {
        items.remove(elementNum);
        images.remove(elementNum);
        selectedFlags.remove(elementNum);
        fonts.remove(elementNum);
        repaintOwner();
    }

    public void deleteAll() {
        items.clear();
        images.clear();
        selectedFlags.clear();
        fonts.clear();
        repaintOwner();
    }

    public void set(int elementNum, String stringPart, Image imagePart) {
        items.set(elementNum, stringPart != null ? stringPart : "");
        images.set(elementNum, imagePart);
        repaintOwner();
    }

    public boolean isSelected(int elementNum) {
        return elementNum >= 0 && elementNum < selectedFlags.size() && selectedFlags.get(elementNum);
    }

    public int getSelectedIndex() {
        for (int i = 0; i < selectedFlags.size(); i++) {
            if (selectedFlags.get(i)) return i;
        }
        return items.isEmpty() ? -1 : 0;
    }

    public int getSelectedFlags(boolean[] selectedArray_return) {
        int count = 0;
        for (int i = 0; i < selectedFlags.size() && i < selectedArray_return.length; i++) {
            selectedArray_return[i] = selectedFlags.get(i);
            if (selectedArray_return[i]) count++;
        }
        return count;
    }

    public void setSelectedIndex(int elementNum, boolean selected) {
        if (elementNum < 0 || elementNum >= selectedFlags.size()) return;
        if (choiceType != MULTIPLE && selected) {
            for (int i = 0; i < selectedFlags.size(); i++) selectedFlags.set(i, false);
        }
        selectedFlags.set(elementNum, selected);
        notifyStateChanged();
        repaintOwner();
    }

    public void setSelectedFlags(boolean[] selectedArray) {
        for (int i = 0; i < selectedFlags.size() && i < selectedArray.length; i++) {
            selectedFlags.set(i, selectedArray[i]);
        }
        repaintOwner();
    }

    public void setFitPolicy(int fitPolicy) { this.fitPolicy = fitPolicy; }
    public int getFitPolicy() { return fitPolicy; }
    public void setFont(int elementNum, Font font) { fonts.set(elementNum, font); }
    public Font getFont(int elementNum) { return fonts.get(elementNum); }

    @Override
    public String renderSummary() {
        int idx = getSelectedIndex();
        String sel = (idx >= 0 && idx < items.size()) ? items.get(idx) : "";
        String l = getLabel();
        return (l != null && !l.isEmpty()) ? (l + ": " + sel) : sel;
    }
}
