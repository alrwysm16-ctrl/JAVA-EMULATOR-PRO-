package com.siemens.mp.game;

import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;
import javax.microedition.lcdui.game.Sprite;

public class TiledBackground extends GraphicObject {
    private final Image tilePixels;
    private final byte[] map;
    private final int widthInTiles;
    private final int heightInTiles;
    private int posX = 0;
    private int posY = 0;

    public TiledBackground(byte[] tilePixels, byte[] tileMask, byte[] map, int widthInTiles, int heightInTiles) {
        this.widthInTiles = Math.max(1, widthInTiles);
        this.heightInTiles = Math.max(1, heightInTiles);
        this.map = map != null ? map : new byte[this.widthInTiles * this.heightInTiles];
        int tileCount = Math.max(1, tilePixels != null ? Math.max(1, tilePixels.length / 8) : 1);
        Image img = Image.createImage(8, 8 * tileCount);
        if (tilePixels != null) {
            new ExtendedImage(img).setPixels(tilePixels, 0, 0, 8, 8 * tileCount);
        }
        this.tilePixels = img;
    }

    public TiledBackground(ExtendedImage tilePixels, ExtendedImage tileMask, byte[] map, int widthInTiles, int heightInTiles) {
        this(tilePixels != null ? tilePixels.getImage() : null,
             tileMask != null ? tileMask.getImage() : null,
             map, widthInTiles, heightInTiles);
    }

    public TiledBackground(Image tilePixels, Image tileMask, byte[] map, int widthInTiles, int heightInTiles) {
        this.tilePixels = tilePixels;
        this.widthInTiles = Math.max(1, widthInTiles);
        this.heightInTiles = Math.max(1, heightInTiles);
        this.map = map != null ? map : new byte[this.widthInTiles * this.heightInTiles];
    }

    public void setCell(int col, int row, int tileIndex) {
        if (col < 0 || row < 0 || col >= widthInTiles || row >= heightInTiles) return;
        int idx = row * widthInTiles + col;
        if (idx < map.length) map[idx] = (byte) tileIndex;
    }

    public int getCell(int col, int row) {
        if (col < 0 || row < 0 || col >= widthInTiles || row >= heightInTiles) return 0;
        int idx = row * widthInTiles + col;
        return idx < map.length ? (map[idx] & 0xFF) : 0;
    }

    public void setPositionInMap(int x, int y) {
        this.posX = x;
        this.posY = y;
    }

    @Override
    protected void paint(Graphics g, int x, int y) {
        if (!visible || tilePixels == null) return;
        int tileW = Math.min(8, tilePixels.getWidth());
        for (int row = 0; row < heightInTiles; row++) {
            for (int col = 0; col < widthInTiles; col++) {
                int tile = getCell(col, row);
                if (tile <= 0) continue;
                int sy = (tile - 1) * 8;
                if (sy >= 0 && sy + 8 <= tilePixels.getHeight()) {
                    g.drawRegion(
                        tilePixels, 0, sy, tileW, 8,
                        Sprite.TRANS_NONE,
                        col * 8 - posX - x,
                        row * 8 - posY - y,
                        Graphics.TOP | Graphics.LEFT
                    );
                }
            }
        }
    }
}
