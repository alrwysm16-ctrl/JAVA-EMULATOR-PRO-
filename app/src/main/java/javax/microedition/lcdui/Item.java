package javax.microedition.lcdui;

import com.example.j2me.runtime.J2meRuntimeHost;
import java.util.ArrayList;
import java.util.List;

public abstract class Item {
    public static final int LAYOUT_DEFAULT = 0;
    public static final int LAYOUT_LEFT = 1;
    public static final int LAYOUT_RIGHT = 2;
    public static final int LAYOUT_CENTER = 3;
    public static final int LAYOUT_TOP = 0x10;
    public static final int LAYOUT_BOTTOM = 0x20;
    public static final int LAYOUT_VCENTER = 0x30;
    public static final int LAYOUT_NEWLINE_BEFORE = 0x100;
    public static final int LAYOUT_NEWLINE_AFTER = 0x200;
    public static final int LAYOUT_SHRINK = 0x400;
    public static final int LAYOUT_EXPAND = 0x800;
    public static final int LAYOUT_VSHRINK = 0x1000;
    public static final int LAYOUT_VEXPAND = 0x2000;
    public static final int LAYOUT_2 = 0x4000;

    public static final int PLAIN = 0;
    public static final int HYPERLINK = 1;
    public static final int BUTTON = 2;

    private String label;
    private int layout = LAYOUT_DEFAULT;
    private int preferredWidth = -1;
    private int preferredHeight = -1;
    private Command defaultCommand;
    private ItemCommandListener itemCommandListener;
    private final List<Command> itemCommands = new ArrayList<>();
    private Form owner;

    protected Item(String label) {
        this.label = label;
    }

    public void setLabel(String label) {
        this.label = label;
        repaintOwner();
    }

    public String getLabel() { return label; }
    public int getLayout() { return layout; }
    public void setLayout(int layout) { this.layout = layout; }
    public void setPreferredSize(int width, int height) {
        this.preferredWidth = width;
        this.preferredHeight = height;
    }
    public int getPreferredWidth() { return preferredWidth; }
    public int getPreferredHeight() { return preferredHeight; }
    public int getMinimumWidth() { return 48; }
    public int getMinimumHeight() { return 20; }

    public void addCommand(Command cmd) {
        if (cmd != null && !itemCommands.contains(cmd)) itemCommands.add(cmd);
    }

    public void removeCommand(Command cmd) {
        itemCommands.remove(cmd);
    }

    public void setDefaultCommand(Command cmd) {
        this.defaultCommand = cmd;
        if (cmd != null) addCommand(cmd);
    }

    public void setItemCommandListener(ItemCommandListener l) {
        this.itemCommandListener = l;
    }

    public void notifyStateChanged() {
        if (owner != null) {
            owner._notifyItemStateChanged(this);
        }
    }

    protected void repaintOwner() {
        if (owner != null) {
            J2meRuntimeHost.INSTANCE.requestRepaint(owner);
        }
    }

    public Form getOwner() { return owner; }
    public void setOwner(Form owner) { this.owner = owner; }

    public boolean handleFireKey() {
        if (itemCommandListener != null && defaultCommand != null) {
            itemCommandListener.commandAction(defaultCommand, this);
            return true;
        }
        return false;
    }

    public String renderSummary() {
        return label != null ? label : "";
    }
}
