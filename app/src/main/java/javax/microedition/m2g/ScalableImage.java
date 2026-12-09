package javax.microedition.m2g;

import com.example.j2me.engine.DiagnosticLogLevel;
import com.example.j2me.runtime.J2meRuntimeHost;
import java.io.IOException;
import java.io.InputStream;

public class ScalableImage {
    private int width = 240;
    private int height = 320;

    protected ScalableImage() {}

    public static ScalableImage createImage(InputStream stream, ExternalResourceHandler handler) throws IOException {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.m2g.ScalableImage", "createImage", "JSR-226 SVG image stubbed");
        return new ScalableImage();
    }

    public static ScalableImage createImage(String url, ExternalResourceHandler handler) throws IOException {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.m2g.ScalableImage", "createImage", "JSR-226 SVG image stubbed");
        return new ScalableImage();
    }

    public void setViewportWidth(int width) { this.width = Math.max(1, width); }
    public void setViewportHeight(int height) { this.height = Math.max(1, height); }
    public int getViewportWidth() { return width; }
    public int getViewportHeight() { return height; }
    public void requestCompleted(String URI, InputStream resourceData) throws IOException {}
}
