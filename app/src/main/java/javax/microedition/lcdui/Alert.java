package javax.microedition.lcdui;

import com.example.j2me.runtime.J2meRuntimeHost;

public class Alert extends Screen {
    public static final int FOREVER = -2;
    public static final Command DISMISS_COMMAND = new Command("OK", Command.OK, 0);

    private AlertType type;
    private String alertText;
    private Image alertImage;
    private int timeout = 3000;
    private Gauge indicator;
    private Displayable nextDisplayable;

    public Alert(String title) {
        this(title, null, null, null);
    }

    public Alert(String title, String alertText, Image alertImage, AlertType alertType) {
        setTitle(title);
        this.alertText = alertText;
        this.alertImage = alertImage;
        this.type = alertType;
        addCommand(DISMISS_COMMAND);
    }

    public int getDefaultTimeout() { return 3000; }
    public int getTimeout() { return timeout; }
    public void setTimeout(int time) { this.timeout = time; }
    public AlertType getType() { return type; }
    public void setType(AlertType type) { this.type = type; }
    public String getString() { return alertText; }
    public void setString(String str) {
        this.alertText = str;
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }
    public Image getImage() { return alertImage; }
    public void setImage(Image img) {
        this.alertImage = img;
        J2meRuntimeHost.INSTANCE.requestRepaint(this);
    }
    public void setIndicator(Gauge indicator) { this.indicator = indicator; }
    public Gauge getIndicator() { return indicator; }

    public void setNextDisplayable(Displayable next) {
        if (next != this) {
            this.nextDisplayable = next;
        }
    }

    private void dismiss() {
        if (commandListener != null) {
            commandListener.commandAction(DISMISS_COMMAND, this);
            return;
        }
        if (nextDisplayable != null && J2meRuntimeHost.INSTANCE.getActiveMidlet() != null) {
            Display.getDisplay(J2meRuntimeHost.INSTANCE.getActiveMidlet()).setCurrent(nextDisplayable);
        }
    }

    @Override
    public void _hostKeyPressed(int keyCode) {
        if (keyCode == -5 || keyCode == -6 || keyCode == Canvas.KEY_NUM5 || keyCode == 10) {
            dismiss();
        } else {
            super._hostKeyPressed(keyCode);
        }
    }

    @Override
    public void _hostRender(Graphics g, int width, int height) {
        g.setColor(0x140B29);
        g.fillRect(0, 0, width, height);
        g.setColor(0x7B2CBF);
        g.fillRect(0, 0, width, 24);
        g.setColor(0xFFFFFF);
        g.setFont(Font.getFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_MEDIUM));
        g.drawString(getTitle() != null ? getTitle() : "Alert", 8, 4, Graphics.TOP | Graphics.LEFT);

        int y = 34;
        if (alertImage != null) {
            g.drawImage(alertImage, width / 2, y, Graphics.TOP | Graphics.HCENTER);
            y += alertImage.getHeight() + 8;
        }
        g.setFont(Font.getDefaultFont());
        g.setColor(0xE2D4FF);
        if (alertText != null) {
            g.drawString(alertText, 10, y, Graphics.TOP | Graphics.LEFT);
        }
        drawCommandBar(g, width, height);
    }
}
