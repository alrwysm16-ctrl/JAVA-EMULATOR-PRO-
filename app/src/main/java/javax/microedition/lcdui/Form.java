package javax.microedition.lcdui;

import com.example.j2me.runtime.J2meRuntimeHost;
import java.util.ArrayList;

public class Form extends Screen {
    private final ArrayList<Item> items = new ArrayList<>();
    private ItemStateListener itemStateListener;
    private int focusedIndex = 0;

    public Form(String title) {
        setTitle(title);
    }

    public Form(String title, Item[] items) {
        setTitle(title);
        if (items != null) {
            for (Item it : items) {
                if (it != null) append(it);
            }
        }
    }

    public int append(Item item) {
        if (item == null) throw new NullPointerException("item is null");
        item.setOwner(this);
        items.add(item);
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
        return items.size() - 1;
    }

    public int append(String str) {
        return append(new StringItem(null, str));
    }

    public int append(Image img) {
        return append(new ImageItem(null, img, Item.LAYOUT_DEFAULT, null));
    }

    public void insert(int itemNum, Item item) {
        if (item == null) throw new NullPointerException("item is null");
        item.setOwner(this);
        items.add(itemNum, item);
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }

    public void delete(int itemNum) {
        Item removed = items.remove(itemNum);
        if (removed != null) removed.setOwner(null);
        if (focusedIndex >= items.size()) focusedIndex = Math.max(0, items.size() - 1);
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }

    public void deleteAll() {
        for (Item it : items) it.setOwner(null);
        items.clear();
        focusedIndex = 0;
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }

    public void set(int itemNum, Item item) {
        if (item == null) throw new NullPointerException("item is null");
        Item old = items.get(itemNum);
        if (old != null) old.setOwner(null);
        item.setOwner(this);
        items.set(itemNum, item);
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }

    public Item get(int itemNum) { return items.get(itemNum); }
    public int size() { return items.size(); }

    public void setItemStateListener(ItemStateListener iListener) {
        this.itemStateListener = iListener;
    }

    public void _notifyItemStateChanged(Item item) {
        if (itemStateListener != null) {
            itemStateListener.itemStateChanged(item);
        }
    }

    @Override
    public void _hostKeyPressed(int keyCode) {
        if ((keyCode == -1 || keyCode == Canvas.KEY_NUM2) && !items.isEmpty()) {
            focusedIndex = (focusedIndex - 1 + items.size()) % items.size();
            J2meRuntimeHost.INSTANCE.requestRepaint(this);
            return;
        }
        if ((keyCode == -2 || keyCode == Canvas.KEY_NUM8) && !items.isEmpty()) {
            focusedIndex = (focusedIndex + 1) % items.size();
            J2meRuntimeHost.INSTANCE.requestRepaint(this);
            return;
        }
        if ((keyCode == -5 || keyCode == Canvas.KEY_NUM5) && focusedIndex >= 0 && focusedIndex < items.size()) {
            Item cur = items.get(focusedIndex);
            if (cur instanceof ChoiceGroup) {
                ChoiceGroup cg = (ChoiceGroup) cur;
                int sz = cg.size();
                if (sz > 0) {
                    int next = (cg.getSelectedIndex() + 1) % sz;
                    cg.setSelectedIndex(next, true);
                    return;
                }
            }
            if (cur.handleFireKey()) return;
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
        g.drawString(getTitle() != null ? getTitle() : "Form", 8, 4, Graphics.TOP | Graphics.LEFT);

        int y = 28;
        int rowH = 24;
        g.setFont(Font.getDefaultFont());
        for (int i = 0; i < items.size() && y + rowH < height - 24; i++) {
            Item it = items.get(i);
            if (it instanceof Spacer) {
                y += 8;
                continue;
            }
            if (i == focusedIndex) {
                g.setColor(0x2D1B54);
                g.fillRect(4, y, width - 8, rowH - 2);
            }
            if (it instanceof ImageItem && ((ImageItem) it).getImage() != null) {
                Image img = ((ImageItem) it).getImage();
                g.drawImage(img, 8, y, Graphics.TOP | Graphics.LEFT);
                y += img.getHeight() + 4;
                continue;
            }
            g.setColor(i == focusedIndex ? 0x00F5D4 : 0xE2D4FF);
            g.drawString(it.renderSummary(), 8, y + 4, Graphics.TOP | Graphics.LEFT);
            y += rowH;
        }
        drawCommandBar(g, width, height);
    }
}
