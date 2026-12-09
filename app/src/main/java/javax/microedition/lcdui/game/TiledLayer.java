package javax.microedition.lcdui.game;

import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;
import java.util.ArrayList;

public class TiledLayer extends Layer {
    private Image sourceImage;
    private final int columns;
    private final int rows;
    private int cellWidth;
    private int cellHeight;
    private int tileCols;
    private int staticTileCount;
    private final int[][] grid;
    private final ArrayList<Integer> animatedTiles = new ArrayList<>();

    public TiledLayer(int columns, int rows, Image image, int tileWidth, int tileHeight) {
        super(columns * tileWidth, rows * tileHeight);
        this.columns = Math.max(1, columns);
        this.rows = Math.max(1, rows);
        this.grid = new int[this.rows][this.columns];
        setStaticTileSet(image, tileWidth, tileHeight);
    }

    public final int getColumns() { return columns; }
    public final int getRows() { return rows; }
    public final int getCellWidth() { return cellWidth; }
    public final int getCellHeight() { return cellHeight; }

    public void setStaticTileSet(Image image, int tileWidth, int tileHeight) {
        if (image == null) throw new NullPointerException();
        this.sourceImage = image;
        this.cellWidth = Math.max(1, tileWidth);
        this.cellHeight = Math.max(1, tileHeight);
        this.tileCols = Math.max(1, image.getWidth() / this.cellWidth);
        int tileRows = Math.max(1, image.getHeight() / this.cellHeight);
        this.staticTileCount = this.tileCols * tileRows;
        setSize(columns * this.cellWidth, rows * this.cellHeight);
    }

    public int createAnimatedTile(int staticTileIndex) {
        animatedTiles.add(staticTileIndex);
        return -animatedTiles.size();
    }

    public void setAnimatedTile(int animatedTileIndex, int staticTileIndex) {
        int idx = -animatedTileIndex - 1;
        if (idx >= 0 && idx < animatedTiles.size()) {
            animatedTiles.set(idx, staticTileIndex);
        }
    }

    public int getAnimatedTile(int animatedTileIndex) {
        int idx = -animatedTileIndex - 1;
        if (idx >= 0 && idx < animatedTiles.size()) {
            return animatedTiles.get(idx);
        }
        return 0;
    }

    public void setCell(int col, int row, int tileIndex) {
        if (col >= 0 && col < columns && row >= 0 && row < rows) {
            grid[row][col] = tileIndex;
        }
    }

    public int getCell(int col, int row) {
        if (col >= 0 && col < columns && row >= 0 && row < rows) {
            return grid[row][col];
        }
        return 0;
    }

    public void fillCells(int col, int row, int numCols, int numRows, int tileIndex) {
        for (int r = row; r < row + numRows; r++) {
            for (int c = col; c < col + numCols; c++) {
                setCell(c, r, tileIndex);
            }
        }
    }

    @Override
    public final void paint(Graphics g) {
        if (!isVisible() || sourceImage == null) return;
        int baseX = getX();
        int baseY = getY();
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < columns; c++) {
                int tile = grid[r][c];
                if (tile == 0) continue;
                if (tile < 0) tile = getAnimatedTile(tile);
                if (tile <= 0 || tile > staticTileCount) continue;
                int zeroBased = tile - 1;
                int sx = (zeroBased % tileCols) * cellWidth;
                int sy = (zeroBased / tileCols) * cellHeight;
                g.drawRegion(
                    sourceImage, sx, sy, cellWidth, cellHeight,
                    Sprite.TRANS_NONE, baseX + c * cellWidth, baseY + r * cellHeight,
                    Graphics.TOP | Graphics.LEFT
                );
            }
        }
    }
}
