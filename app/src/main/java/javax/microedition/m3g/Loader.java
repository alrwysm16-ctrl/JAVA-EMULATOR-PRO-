package javax.microedition.m3g;

import com.example.j2me.m3g.M3gLoader;
import com.example.j2me.m3g.M3gObject3D;
import com.example.j2me.runtime.J2meRuntimeHost;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import kotlin.jvm.functions.Function1;

public class Loader {
    private Loader() {}

    public static Object3D[] load(byte[] data, int offset) throws IOException {
        if (data == null) throw new NullPointerException("data is null");
        Function1<String, byte[]> resolver = path ->
            J2meRuntimeHost.INSTANCE.readResourceBytes(path, null);
        List<M3gObject3D> loaded = M3gLoader.INSTANCE.load(data, offset, resolver, "");
        return wrapList(loaded);
    }

    public static Object3D[] load(String name) throws IOException {
        if (name == null) throw new NullPointerException("name is null");
        J2meRuntimeHost.INSTANCE.setLastActiveTrace("m3g.Loader.load(" + name + ")");
        byte[] data = J2meRuntimeHost.INSTANCE.readResourceBytes(name, null);
        if (data == null || data.length == 0) {
            throw new IOException("M3G resource not found: " + name);
        }
        Function1<String, byte[]> resolver = path ->
            J2meRuntimeHost.INSTANCE.readResourceBytes(path, null);
        List<M3gObject3D> loaded = M3gLoader.INSTANCE.load(data, 0, resolver, name);
        return wrapList(loaded);
    }

    private static Object3D[] wrapList(List<M3gObject3D> loaded) {
        List<Object3D> out = new ArrayList<>(loaded.size());
        for (M3gObject3D obj : loaded) {
            Object3D wrapped = Object3D.wrap(obj);
            if (wrapped != null) out.add(wrapped);
        }
        return out.toArray(new Object3D[0]);
    }
}
