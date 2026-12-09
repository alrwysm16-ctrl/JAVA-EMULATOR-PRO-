package com.mascotcapsule.micro3d.v3;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import com.example.j2me.runtime.J2meRuntimeHost;
import java.io.IOException;

public class Texture {
    public Bitmap bitmap;
    public int averageColor = 0xFFB0A8D8;
    public final boolean isForModel;

    public Texture(byte[] data, boolean isForModel) {
        this.isForModel = isForModel;
        if (data != null && data.length > 0) {
            decodeBytes(data);
        }
    }

    public Texture(String name, boolean isForModel) throws IOException {
        this.isForModel = isForModel;
        if (name == null) throw new NullPointerException();
        byte[] data = J2meRuntimeHost.INSTANCE.readResourceBytes(name, null);
        if (data == null || data.length == 0) {
            throw new IOException("Texture resource not found: " + name);
        }
        decodeBytes(data);
    }

    private void decodeBytes(byte[] data) {
        Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length);
        if (bmp != null) {
            this.bitmap = bmp;
            int w = Math.max(1, bmp.getWidth());
            int h = Math.max(1, bmp.getHeight());
            this.averageColor = bmp.getPixel(w / 2, h / 2) | 0xFF000000;
        }
    }

    public void dispose() {
        if (bitmap != null && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
        bitmap = null;
    }
}
