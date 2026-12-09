package com.siemens.mp.game;

import java.util.ArrayList;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

public class GraphicObjectManager {
    private final ArrayList<GraphicObject> objects = new ArrayList<>();

    public void addObject(GraphicObject gobject) {
        if (gobject != null && !objects.contains(gobject)) {
            objects.add(gobject);
        }
    }

    public void insertObject(GraphicObject gobject, int position) {
        if (gobject == null) return;
        objects.remove(gobject);
        int idx = Math.max(0, Math.min(position, objects.size()));
        objects.add(idx, gobject);
    }

    public void deleteObject(GraphicObject gobject) {
        objects.remove(gobject);
    }

    public void deleteObject(int position) {
        if (position >= 0 && position < objects.size()) {
            objects.remove(position);
        }
    }

    public GraphicObject getObjectAt(int index) {
        if (index < 0 || index >= objects.size()) return null;
        return objects.get(index);
    }

    public int getObjectPosition(GraphicObject gobject) {
        return objects.indexOf(gobject);
    }

    public int getObjectCount() {
        return objects.size();
    }

    public static byte[] createTextureBits(int width, int height, byte[] texture) {
        int rowBytes = (width + 7) / 8;
        return new byte[rowBytes * Math.max(1, height)];
    }

    public void paint(ExtendedImage eimage, int x, int y) {
        if (eimage == null) return;
        paint(eimage.getImage(), x, y);
    }

    public void paint(Image image, int x, int y) {
        if (image == null || !image.isMutable()) return;
        Graphics g = image.getGraphics();
        for (int i = 0; i < objects.size(); i++) {
            GraphicObject obj = objects.get(i);
            if (obj.getVisible()) {
                obj.paint(g, x, y);
            }
        }
    }
}
