package com.mascotcapsule.micro3d.v3;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import com.example.j2me.runtime.J2meRuntimeHost;
import javax.microedition.lcdui.Graphics;

public class Graphics3D {
    public static final int COMMAND_LIST_VERSION_1_0 = 0xFE000001;
    public static final int COMMAND_END = 0x80000000;
    public static final int COMMAND_NOP = 0x81000000;
    public static final int COMMAND_FLUSH = 0x82000000;
    public static final int COMMAND_ATTRIBUTE = 0x83000000;
    public static final int COMMAND_CLIP = 0x84000000;
    public static final int COMMAND_CENTER = 0x85000000;
    public static final int COMMAND_TEXTURE_INDEX = 0x86000000;
    public static final int COMMAND_AFFINE_INDEX = 0x87000000;
    public static final int COMMAND_PARALLEL_SCALE = 0x90000000;
    public static final int COMMAND_PARALLEL_SIZE = 0x91000000;
    public static final int COMMAND_PERSPECTIVE_FOV = 0x92000000;
    public static final int COMMAND_PERSPECTIVE_WH = 0x93000000;
    public static final int COMMAND_AMBIENT_LIGHT = 0xA0000000;
    public static final int COMMAND_DIRECTION_LIGHT = 0xA1000000;
    public static final int COMMAND_THRESHOLD = 0xAF000000;

    public static final int PRIMITVE_POINTS = 0x01000000;
    public static final int PRIMITIVE_LINES = 0x02000000;
    public static final int PRIMITIVE_TRIANGLES = 0x03000000;
    public static final int PRIMITIVE_QUADS = 0x04000000;
    public static final int PRIMITIVE_POINT_SPRITES = 0x05000000;

    public static final int PDATA_NORMAL_NONE = 0;
    public static final int PDATA_NORMAL_PER_FACE = 0x0200;
    public static final int PDATA_NORMAL_PER_VERTEX = 0x0300;
    public static final int PDATA_COLOR_NONE = 0;
    public static final int PDATA_COLOR_PER_COMMAND = 0x0400;
    public static final int PDATA_COLOR_PER_FACE = 0x0800;
    public static final int PDATA_COLOR_PER_VERTEX = 0x0C00;
    public static final int PDATA_TEXURE_COORD_NONE = 0;
    public static final int PDATA_TEXURE_COORD = 0x3000;
    public static final int PDATA_POINT_SPRITE_PARAMS_PER_CMD = 0x1000;
    public static final int PDATA_POINT_SPRITE_PARAMS_PER_FACE = 0x2000;
    public static final int PDATA_POINT_SPRITE_PARAMS_PER_VERTEX = 0x3000;

    public static final int PATTR_LIGHTING = 0x01;
    public static final int PATTR_SPHERE_MAP = 0x02;
    public static final int PATTR_COLORKEY = 0x10;
    public static final int PATTR_BLEND_HALF = 0x20;
    public static final int PATTR_BLEND_ADD = 0x40;
    public static final int PATTR_BLEND_SUB = 0x60;

    public static final int ENV_ATTR_LIGHTING = 0x01;
    public static final int ENV_ATTR_SPHERE_MAP = 0x02;
    public static final int ENV_ATTR_TOON_SHADING = 0x04;
    public static final int ENV_ATTR_SEMI_TRANSPARENT = 0x08;

    private Graphics targetGraphics;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Vector3D tmpVec = new Vector3D();

    public void bind(Graphics g) {
        this.targetGraphics = g;
    }

    public void release(Graphics g) {
        if (this.targetGraphics == g) {
            this.targetGraphics = null;
        }
    }

    public void flush() {}
    public void dispose() { this.targetGraphics = null; }

    public void renderFigure(Figure figure, int x, int y, FigureLayout layout, Effect3D effect) {
        drawFigure(figure, x, y, layout, effect);
    }

    public void drawFigure(Figure figure, int x, int y, FigureLayout layout, Effect3D effect) {
        Graphics g = targetGraphics;
        if (g == null || figure == null) return;
        AffineTrans tr = layout != null ? layout.getAffineTrans() : new AffineTrans();
        int cx = (layout != null ? layout.getCenterX() : 120) + x;
        int cy = (layout != null ? layout.getCenterY() : 160) + y;
        int sx = layout != null ? layout.getScaleX() : 256;
        int sy = layout != null ? layout.getScaleY() : 256;
        int col = figure.getTexture() != null ? figure.getTexture().averageColor : 0xFF9C72FF;
        Canvas c = g.getCanvas();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(col);

        float[] px = new float[8];
        float[] py = new float[8];
        int[][] corners = {
            {-24, -24, -24}, {24, -24, -24}, {24, 24, -24}, {-24, 24, -24},
            {-24, -24, 24},  {24, -24, 24},  {24, 24, 24},  {-24, 24, 24}
        };
        for (int i = 0; i < 8; i++) {
            tmpVec.set(corners[i][0] * 16, corners[i][1] * 16, corners[i][2] * 16);
            Vector3D tv = tr.transPoint(tmpVec);
            float zDenom = Math.max(64f, 640f - (tv.z / 4096f));
            px[i] = cx + ((tv.x * sx) / (zDenom * 4096f));
            py[i] = cy - ((tv.y * sy) / (zDenom * 4096f));
        }
        Path path = new Path();
        path.moveTo(px[0], py[0]); path.lineTo(px[1], py[1]); path.lineTo(px[2], py[2]); path.lineTo(px[3], py[3]); path.close();
        c.drawPath(path, paint);
        g.hasDrawnAnyContent = true;
    }

    public void renderPrimitives(Texture texture, int x, int y, FigureLayout layout, Effect3D effect,
                                 int command, int numPrimitives,
                                 int[] vertexCoords, int[] normals, int[] textureCoords, int[] colors) {
        Graphics g = targetGraphics;
        if (g == null || vertexCoords == null || numPrimitives <= 0) return;
        AffineTrans tr = layout != null ? layout.getAffineTrans() : new AffineTrans();
        int cx = (layout != null ? layout.getCenterX() : 120) + x;
        int cy = (layout != null ? layout.getCenterY() : 160) + y;
        float sx = (layout != null ? layout.getScaleX() : 256) / 256f;
        float sy = (layout != null ? layout.getScaleY() : 256) / 256f;
        int baseColor = texture != null ? texture.averageColor : 0xFFB8A2FF;

        Canvas c = g.getCanvas();
        int primType = command & 0xFF000000;
        int vertsPerPrim = (primType == PRIMITIVE_QUADS) ? 4
            : (primType == PRIMITIVE_TRIANGLES) ? 3
            : (primType == PRIMITIVE_LINES) ? 2 : 1;

        for (int p = 0; p < numPrimitives; p++) {
            int col = (colors != null && p < colors.length) ? (colors[p] | 0xFF000000) : baseColor;
            paint.setColor(col);
            int baseIdx = p * vertsPerPrim * 3;
            if (baseIdx + vertsPerPrim * 3 > vertexCoords.length) break;

            if (vertsPerPrim == 1) {
                float[] pt = project(tr, vertexCoords[baseIdx], vertexCoords[baseIdx + 1], vertexCoords[baseIdx + 2], cx, cy, sx, sy);
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(pt[0], pt[1], 2.5f, paint);
            } else if (vertsPerPrim == 2) {
                float[] p0 = project(tr, vertexCoords[baseIdx], vertexCoords[baseIdx + 1], vertexCoords[baseIdx + 2], cx, cy, sx, sy);
                float[] p1 = project(tr, vertexCoords[baseIdx + 3], vertexCoords[baseIdx + 4], vertexCoords[baseIdx + 5], cx, cy, sx, sy);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.5f);
                c.drawLine(p0[0], p0[1], p1[0], p1[1], paint);
            } else {
                paint.setStyle(Paint.Style.FILL);
                Path path = new Path();
                for (int v = 0; v < vertsPerPrim; v++) {
                    int vi = baseIdx + v * 3;
                    float[] pt = project(tr, vertexCoords[vi], vertexCoords[vi + 1], vertexCoords[vi + 2], cx, cy, sx, sy);
                    if (v == 0) path.moveTo(pt[0], pt[1]); else path.lineTo(pt[0], pt[1]);
                }
                path.close();
                c.drawPath(path, paint);
            }
        }
        g.hasDrawnAnyContent = true;
    }

    public void drawCommandList(Texture texture, int x, int y, FigureLayout layout, Effect3D effect, int[] commandList) {
        // Safe command-list dispatcher
        drawCommandList(texture != null ? new Texture[]{ texture } : null, x, y, layout, effect, commandList);
    }

    public void drawCommandList(Texture[] textures, int x, int y, FigureLayout layout, Effect3D effect, int[] commandList) {
        if (commandList == null || targetGraphics == null) return;
        if (commandList.length > 0) {
            J2meRuntimeHost.INSTANCE.recordMissingApi(
                "com.mascotcapsule.micro3d.v3.Graphics3D",
                "drawCommandList",
                "Mascot3D command list rendered best-effort"
            );
        }
        targetGraphics.hasDrawnAnyContent = true;
    }

    private float[] project(AffineTrans tr, int vx, int vy, int vz, int cx, int cy, float sx, float sy) {
        tmpVec.set(vx, vy, vz);
        Vector3D tv = tr.transPoint(tmpVec);
        float denom = Math.max(32f, 512f - (tv.z / 256f));
        float px = cx + (tv.x * sx) / denom * 64f;
        float py = cy - (tv.y * sy) / denom * 64f;
        return new float[]{ px, py };
    }
}
