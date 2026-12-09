package javax.microedition.m2g;

import com.example.j2me.engine.DiagnosticLogLevel;
import com.example.j2me.runtime.J2meRuntimeHost;

public class ScalableGraphics {
    public static final int RENDERING_QUALITY_LOW = 1;
    public static final int RENDERING_QUALITY_HIGH = 2;

    private Object target;
    private float transparency = 1.0f;

    private ScalableGraphics() {}

    public static ScalableGraphics createInstance() {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.m2g.ScalableGraphics", "createInstance", "JSR-226 SVG graphics stubbed");
        return new ScalableGraphics();
    }

    public void bindTarget(Object target) { this.target = target; }
    public void releaseTarget() { this.target = null; }
    public void render(int x, int y, ScalableImage image) {
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.m2g.ScalableGraphics", "render", "JSR-226 SVG render stubbed");
    }
    public void setRenderingQuality(int mode) {}
    public void setTransparency(float alpha) { this.transparency = alpha; }
}
