package com.siemens.mp.game;

import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

public class ExtendedImage {
    private final Image image;

    public ExtendedImage(Image image) {
        if (image == null) throw new IllegalArgumentException("Image cannot be null");
        this.image = image;
    }

    public Image getImage() {
        return image;
    }

    public int getWidth() {
        return image.getWidth();
    }

    public int getHeight() {
        return image.getHeight();
    }

    public void clear(byte color) {
        if (!image.isMutable()) return;
        Graphics g = image.getGraphics();
        int c = (color == 0) ? 0xFFFFFFFF : 0xFF000000;
        g.setARGBColor(c);
        g.fillRect(0, 0, image.getWidth(), image.getHeight());
    }

    public int getPixel(int x, int y) {
        if (x < 0 || y < 0 || x >= image.getWidth() || y >= image.getHeight()) return 0;
        int[] px = new int[1];
        image.getRGB(px, 0, 1, x, y, 1, 1);
        return (px[0] & 0x00FFFFFF) == 0 ? 1 : 0;
    }

    public void setPixel(int x, int y, byte color) {
        if (!image.isMutable()) return;
        if (x < 0 || y < 0 || x >= image.getWidth() || y >= image.getHeight()) return;
        image.getBitmap().setPixel(x, y, color == 0 ? 0xFFFFFFFF : 0xFF000000);
    }

    public void setPixels(byte[] pixels, int x, int y, int width, int height) {
        if (!image.isMutable() || pixels == null || width <= 0 || height <= 0) return;
        int imgW = image.getWidth();
        int imgH = image.getHeight();
        int byteIdx = 0;
        for (int row = 0; row < height; row++) {
            int py = y + row;
            for (int col = 0; col < width; col += 8) {
                if (byteIdx >= pixels.length) return;
                int b = pixels[byteIdx++] & 0xFF;
                for (int bit = 0; bit < 8 && col + bit < width; bit++) {
                    int px = x + col + bit;
                    if (px >= 0 && py >= 0 && px < imgW && py < imgH) {
                        boolean on = ((b >> (7 - bit)) & 1) != 0;
                        image.getBitmap().setPixel(px, py, on ? 0xFF000000 : 0xFFFFFFFF);
                    }
                }
            }
        }
    }

    public void getPixelBytes(byte[] pixels, int x, int y, int width, int height) {
        if (pixels == null || width <= 0 || height <= 0) return;
        int idx = 0;
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col += 8) {
                int outByte = 0;
                for (int bit = 0; bit < 8 && col + bit < width; bit++) {
                    if (getPixel(x + col + bit, y + row) != 0) {
                        outByte |= (1 << (7 - bit));
                    }
                }
                if (idx < pixels.length) {
                    pixels[idx++] = (byte) outByte;
                }
            }
        }
    }

    public void blitToScreen(int x, int y) {
        // Rendered automatically when Graphics draws the underlying Image
    }
}
