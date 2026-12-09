package javax.microedition.lcdui;

public class AlertType {
    public static final AlertType INFO = new AlertType("INFO");
    public static final AlertType WARNING = new AlertType("WARNING");
    public static final AlertType ERROR = new AlertType("ERROR");
    public static final AlertType ALARM = new AlertType("ALARM");
    public static final AlertType CONFIRMATION = new AlertType("CONFIRMATION");

    private final String name;

    protected AlertType(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    public boolean playSound(Display display) {
        return display != null;
    }
}
