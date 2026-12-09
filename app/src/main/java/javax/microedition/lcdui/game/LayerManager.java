package javax.microedition.lcdui.game;

import javax.microedition.lcdui.Graphics;
import java.util.ArrayList;

public class LayerManager {
    private final ArrayList<Layer> layers = new ArrayList<>();
    private int viewX = 0;
    private int viewY = 0;
    private int viewW = Integer.MAX_VALUE;
    private int viewH = Integer.MAX_VALUE;

    public LayerManager() {}

    public void append(Layer l) {
        if (l == null) throw new NullPointerException();
        layers.remove(l);
        layers.add(l);
    }

    public void insert(Layer l, int index) {
        if (l == null) throw new NullPointerException();
        layers.remove(l);
        layers.add(Math.max(0, Math.min(index, layers.size())), l);
    }

    public Layer getLayerAt(int index) {
        return layers.get(index);
    }

    public int getSize() {
        return layers.size();
    }

    public void remove(Layer l) {
        layers.remove(l);
    }

    public void setViewWindow(int x, int y, int width, int height) {
        this.viewX = x;
        this.viewY = y;
        this.viewW = Math.max(0, width);
        this.viewH = Math.max(0, height);
    }

    public void paint(Graphics g, int x, int y) {
        int oldClipX = g.getClipX();
        int oldClipY = g.getClipY();
        int oldClipW = g.getClipWidth();
        int oldClipH = g.getClipHeight();
        g.translate(x - viewX, y - viewY);
        if (viewW != Integer.MAX_VALUE && viewH != Integer.MAX_VALUE) {
            g.clipRect(viewX, viewY, viewW, viewH);
        }
        for (int i = layers.size() - 1; i >= 0; i--) {
            Layer l = layers.get(i);
            if (l.isVisible()) {
                l.paint(g);
            }
        }
        g.translate(-(x - viewX), -(y - viewY));
        g.setClip(oldClipX, oldClipY, oldClipW, oldClipH);
    }
}
