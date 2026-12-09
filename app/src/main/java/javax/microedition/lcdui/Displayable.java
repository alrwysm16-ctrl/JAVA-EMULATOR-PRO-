package javax.microedition.lcdui;

import com.example.j2me.runtime.J2meRuntimeHost;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public abstract class Displayable {
    private String title;
    private Ticker ticker;
    protected final List<Command> commands = Collections.synchronizedList(new ArrayList<>());
    protected CommandListener commandListener;

    public String getTitle() { return title; }

    public void setTitle(String s) {
        this.title = s;
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }

    public Ticker getTicker() { return ticker; }

    public void setTicker(Ticker ticker) {
        this.ticker = ticker;
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }

    public int getWidth() {
        return J2meRuntimeHost.INSTANCE.getScreenWidth();
    }

    public int getHeight() {
        return J2meRuntimeHost.INSTANCE.getScreenHeight();
    }

    public boolean isShown() {
        return J2meRuntimeHost.INSTANCE.currentDisplayable() == this;
    }

    public void addCommand(Command cmd) {
        if (cmd == null) return;
        synchronized (commands) {
            if (!commands.contains(cmd)) {
                commands.add(cmd);
            }
        }
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }

    public void removeCommand(Command cmd) {
        if (cmd == null) return;
        commands.remove(cmd);
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }

    public void setCommandListener(CommandListener l) {
        this.commandListener = l;
    }

    protected void sizeChanged(int w, int h) {
    }

    public void _hostSizeChanged(int w, int h) {
        sizeChanged(w, h);
    }

    public void _hostShowNotify() {
    }

    public void _hostHideNotify() {
    }

    public void _hostKeyPressed(int keyCode) {
        handleSoftKeyCommands(keyCode);
    }

    public void _hostKeyRepeated(int keyCode) {
    }

    public void _hostKeyReleased(int keyCode) {
    }

    public void _hostPointerPressed(int x, int y) {
    }

    public void _hostPointerDragged(int x, int y) {
    }

    public void _hostPointerReleased(int x, int y) {
    }

    public abstract void _hostRender(Graphics g, int width, int height);

    protected boolean handleSoftKeyCommands(int keyCode) {
        CommandListener l = this.commandListener;
        if (l == null) return false;
        List<Command> snapshot;
        synchronized (commands) {
            snapshot = new ArrayList<>(commands);
        }
        if (snapshot.isEmpty()) return false;
        Command target = null;
        if (keyCode == -6) { // Left Soft Key -> positive / OK / SCREEN
            for (Command c : snapshot) {
                int t = c.getCommandType();
                if (t == Command.OK || t == Command.SCREEN || t == Command.ITEM) {
                    target = c;
                    break;
                }
            }
            if (target == null) target = snapshot.get(0);
        } else if (keyCode == -7) { // Right Soft Key -> BACK / CANCEL / EXIT / STOP
            for (Command c : snapshot) {
                int t = c.getCommandType();
                if (t == Command.BACK || t == Command.CANCEL || t == Command.EXIT || t == Command.STOP) {
                    target = c;
                    break;
                }
            }
            if (target == null && snapshot.size() > 1) target = snapshot.get(snapshot.size() - 1);
            else if (target == null) target = snapshot.get(0);
        }
        if (target != null) {
            l.commandAction(target, this);
            return true;
        }
        return false;
    }

    protected void drawCommandBar(Graphics g, int width, int height) {
        List<Command> snapshot;
        synchronized (commands) {
            if (commands.isEmpty()) return;
            snapshot = new ArrayList<>(commands);
        }
        Command left = null;
        Command right = null;
        for (Command c : snapshot) {
            int t = c.getCommandType();
            if (t == Command.BACK || t == Command.CANCEL || t == Command.EXIT || t == Command.STOP) {
                if (right == null) right = c;
            } else {
                if (left == null) left = c;
            }
        }
        if (left == null && right == null) left = snapshot.get(0);
        int barH = 22;
        int y = height - barH;
        g.setColor(0x1E1238);
        g.fillRect(0, y, width, barH);
        g.setColor(0x7B2CBF);
        g.drawLine(0, y, width, y);
        g.setFont(Font.getFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_SMALL));
        g.setColor(0xFFFFFF);
        if (left != null) {
            g.drawString(left.getLabel(), 6, y + 4, Graphics.TOP | Graphics.LEFT);
        }
        if (right != null) {
            g.drawString(right.getLabel(), width - 6, y + 4, Graphics.TOP | Graphics.RIGHT);
        }
    }
}
