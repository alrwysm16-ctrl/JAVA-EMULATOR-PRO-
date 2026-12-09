package javax.microedition.m2g;

import com.example.j2me.engine.DiagnosticLogLevel;
import com.example.j2me.runtime.J2meRuntimeHost;

public class SVGImage extends ScalableImage {
    protected SVGImage() {}

    public static SVGImage createEmptyImage(ExternalResourceHandler handler) {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.m2g.SVGImage", "createEmptyImage", "JSR-226 SVG stubbed");
        return new SVGImage();
    }

    public void dispatchMouseEvent(String type, int x, int y) {}
    public void activate() {}
    public void focusOn(Object element) {}
    public void incrementTime(float seconds) {}
}
