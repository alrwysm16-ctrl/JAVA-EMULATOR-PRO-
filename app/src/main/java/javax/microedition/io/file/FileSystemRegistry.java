package javax.microedition.io.file;

import java.util.Collections;
import java.util.Enumeration;
import java.util.Vector;

public class FileSystemRegistry {
    private FileSystemRegistry() {}

    public static boolean addFileSystemListener(FileSystemListener listener) {
        return true;
    }

    public static boolean removeFileSystemListener(FileSystemListener listener) {
        return true;
    }

    public static Enumeration<String> listRoots() {
        Vector<String> v = new Vector<>();
        v.add("root/");
        return v.elements();
    }
}
