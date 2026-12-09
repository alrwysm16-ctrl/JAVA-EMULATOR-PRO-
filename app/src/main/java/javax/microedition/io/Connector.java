package javax.microedition.io;

import com.example.j2me.engine.DiagnosticLogLevel;
import com.example.j2me.runtime.J2meRuntimeHost;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Vector;
import javax.microedition.io.file.FileConnection;

public class Connector {
    public static final int READ = 1;
    public static final int WRITE = 2;
    public static final int READ_WRITE = 3;

    private Connector() {}

    public static Connection open(String name) throws IOException {
        return open(name, READ_WRITE, false);
    }

    public static Connection open(String name, int mode) throws IOException {
        return open(name, mode, false);
    }

    public static Connection open(String name, int mode, boolean timeouts) throws IOException {
        if (name == null || name.isEmpty()) throw new IllegalArgumentException("Empty URL");
        if (name.startsWith("file://")) {
            return new SandboxedFileConnection(name);
        }
        if (name.startsWith("http://") || name.startsWith("https://")) {
            return new MidpHttpConnection(name);
        }
        if (name.startsWith("resource://")) {
            String path = name.substring("resource://".length());
            return new ResourceStreamConnection(path);
        }
        String scheme = name.contains(":") ? name.substring(0, name.indexOf(':')) : name;
        J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.io.Connector", "open(" + scheme + ")", "Stub connection opened for " + name);
        return new ResourceStreamConnection("");
    }

    public static InputStream openInputStream(String name) throws IOException {
        Connection c = open(name, READ, false);
        if (c instanceof InputConnection) {
            return ((InputConnection) c).openInputStream();
        }
        return new ByteArrayInputStream(new byte[0]);
    }

    public static DataInputStream openDataInputStream(String name) throws IOException {
        return new DataInputStream(openInputStream(name));
    }

    public static OutputStream openOutputStream(String name) throws IOException {
        Connection c = open(name, WRITE, false);
        if (c instanceof OutputConnection) {
            return ((OutputConnection) c).openOutputStream();
        }
        return new ByteArrayOutputStream();
    }

    public static DataOutputStream openDataOutputStream(String name) throws IOException {
        return new DataOutputStream(openOutputStream(name));
    }

    private static final class ResourceStreamConnection implements ContentConnection {
        private final byte[] bytes;

        ResourceStreamConnection(String resourcePath) {
            byte[] found = (resourcePath != null && !resourcePath.isEmpty())
                ? J2meRuntimeHost.INSTANCE.readResourceBytes(resourcePath, null)
                : null;
            this.bytes = found != null ? found : new byte[0];
        }

        @Override public InputStream openInputStream() { return new ByteArrayInputStream(bytes); }
        @Override public DataInputStream openDataInputStream() { return new DataInputStream(openInputStream()); }
        @Override public OutputStream openOutputStream() { return new ByteArrayOutputStream(); }
        @Override public DataOutputStream openDataOutputStream() { return new DataOutputStream(openOutputStream()); }
        @Override public String getType() { return "application/octet-stream"; }
        @Override public String getEncoding() { return null; }
        @Override public long getLength() { return bytes.length; }
        @Override public void close() {}
    }

    private static final class MidpHttpConnection implements HttpsConnection {
        private final String urlStr;
        private final URL url;
        private String method = GET;
        private final Map<String, String> reqHeaders = new LinkedHashMap<>();
        private final ByteArrayOutputStream reqBody = new ByteArrayOutputStream();
        private HttpURLConnection conn;
        private boolean executed = false;

        MidpHttpConnection(String urlStr) throws IOException {
            this.urlStr = urlStr;
            this.url = new URL(urlStr);
        }

        private void ensureConnected() throws IOException {
            if (executed) return;
            executed = true;
            if (!J2meRuntimeHost.INSTANCE.getActiveConfig().getAllowNetworking()) {
                J2meRuntimeHost.INSTANCE.log("HTTP", "Networking blocked by sandbox config: " + urlStr, DiagnosticLogLevel.WARN);
                return;
            }
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            for (Map.Entry<String, String> e : reqHeaders.entrySet()) {
                conn.setRequestProperty(e.getKey(), e.getValue());
            }
            if (reqBody.size() > 0 && ("POST".equals(method))) {
                conn.setDoOutput(true);
                try (OutputStream os = conn.getOutputStream()) {
                    reqBody.writeTo(os);
                }
            }
        }

        @Override public String getURL() { return urlStr; }
        @Override public String getProtocol() { return url.getProtocol(); }
        @Override public String getHost() { return url.getHost(); }
        @Override public String getFile() { return url.getFile(); }
        @Override public String getRef() { return url.getRef(); }
        @Override public String getQuery() { return url.getQuery(); }
        @Override public int getPort() { return url.getPort() > 0 ? url.getPort() : ("https".equals(url.getProtocol()) ? 443 : 80); }
        @Override public String getRequestMethod() { return method; }
        @Override public void setRequestMethod(String method) { if (method != null) this.method = method; }
        @Override public String getRequestProperty(String key) { return reqHeaders.get(key); }
        @Override public void setRequestProperty(String key, String value) { if (key != null && value != null) reqHeaders.put(key, value); }

        @Override
        public int getResponseCode() throws IOException {
            ensureConnected();
            return conn != null ? conn.getResponseCode() : HTTP_FORBIDDEN;
        }

        @Override
        public String getResponseMessage() throws IOException {
            ensureConnected();
            return conn != null ? conn.getResponseMessage() : "Networking Disabled in Sandbox";
        }

        @Override public long getExpiration() throws IOException { ensureConnected(); return conn != null ? conn.getExpiration() : 0L; }
        @Override public long getDate() throws IOException { ensureConnected(); return conn != null ? conn.getDate() : 0L; }
        @Override public long getLastModified() throws IOException { ensureConnected(); return conn != null ? conn.getLastModified() : 0L; }
        @Override public String getHeaderField(String name) throws IOException { ensureConnected(); return conn != null ? conn.getHeaderField(name) : null; }
        @Override public int getHeaderFieldInt(String name, int def) throws IOException { ensureConnected(); return conn != null ? conn.getHeaderFieldInt(name, def) : def; }
        @Override public long getHeaderFieldDate(String name, long def) throws IOException { ensureConnected(); return conn != null ? conn.getHeaderFieldDate(name, def) : def; }
        @Override public String getHeaderField(int n) throws IOException { ensureConnected(); return conn != null ? conn.getHeaderField(n) : null; }
        @Override public String getHeaderFieldKey(int n) throws IOException { ensureConnected(); return conn != null ? conn.getHeaderFieldKey(n) : null; }
        @Override public String getType() { return conn != null ? conn.getContentType() : "application/octet-stream"; }
        @Override public String getEncoding() { return conn != null ? conn.getContentEncoding() : null; }
        @Override public long getLength() { return conn != null ? conn.getContentLength() : 0L; }

        @Override
        public InputStream openInputStream() throws IOException {
            ensureConnected();
            if (conn == null) return new ByteArrayInputStream(new byte[0]);
            try {
                return conn.getInputStream();
            } catch (IOException e) {
                InputStream err = conn.getErrorStream();
                return err != null ? err : new ByteArrayInputStream(new byte[0]);
            }
        }

        @Override public DataInputStream openDataInputStream() throws IOException { return new DataInputStream(openInputStream()); }
        @Override public OutputStream openOutputStream() { return reqBody; }
        @Override public DataOutputStream openDataOutputStream() { return new DataOutputStream(reqBody); }

        @Override
        public javax.microedition.pki.Certificate getSecurityInfo() {
            J2meRuntimeHost.INSTANCE.recordMissingApi("javax.microedition.io.HttpsConnection", "getSecurityInfo", "Certificate metadata stubbed");
            return null;
        }

        @Override
        public void close() {
            if (conn != null) {
                conn.disconnect();
                conn = null;
            }
        }
    }

    private static final class SandboxedFileConnection implements FileConnection {
        private final File rootDir;
        private File targetFile;
        private boolean open = true;

        SandboxedFileConnection(String rawUrl) throws IOException {
            File canonicalRoot = J2meRuntimeHost.INSTANCE.getJ2meFsRoot().getCanonicalFile();
            if (!canonicalRoot.exists()) canonicalRoot.mkdirs();
            this.rootDir = canonicalRoot;
            this.targetFile = resolveSafe(rawUrl);
        }

        private File resolveSafe(String rawUrl) throws IOException {
            String rel = rawUrl.replaceFirst("^file:///?", "");
            rel = rel.replaceFirst("^root/", "");
            File candidate = new File(rootDir, rel).getCanonicalFile();
            String rootPath = rootDir.getPath();
            String candPath = candidate.getPath();
            if (!candPath.equals(rootPath) && !candPath.startsWith(rootPath + File.separator)) {
                throw new SecurityException("JSR-75 Sandbox blocked path traversal: " + rawUrl);
            }
            return candidate;
        }

        @Override public boolean isOpen() { return open; }
        @Override public void open() { open = true; }
        @Override public long availableSize() { return rootDir.getUsableSpace(); }
        @Override public long totalSize() { return rootDir.getTotalSpace(); }
        @Override public long usedSize() { return fileSize(); }
        @Override public long directorySize(boolean includeSubDirs) { return 0L; }
        @Override public long fileSize() { return targetFile.isFile() ? targetFile.length() : 0L; }
        @Override public boolean canRead() { return targetFile.canRead(); }
        @Override public boolean canWrite() { return targetFile.canWrite(); }
        @Override public boolean isHidden() { return false; }
        @Override public void setReadable(boolean readable) {}
        @Override public void setWritable(boolean writable) {}
        @Override public void setHidden(boolean hidden) {}

        @Override
        public Enumeration<String> list() {
            return list(null, false);
        }

        @Override
        public Enumeration<String> list(String filter, boolean includeHidden) {
            Vector<String> out = new Vector<>();
            File[] children = targetFile.listFiles();
            if (children != null) {
                for (File f : children) {
                    String n = f.isDirectory() ? (f.getName() + "/") : f.getName();
                    out.add(n);
                }
            }
            return out.elements();
        }

        @Override
        public void create() throws IOException {
            File parent = targetFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            if (!targetFile.exists()) targetFile.createNewFile();
        }

        @Override
        public void mkdir() throws IOException {
            if (!targetFile.exists()) targetFile.mkdirs();
        }

        @Override public boolean exists() { return targetFile.exists(); }
        @Override public boolean isDirectory() { return targetFile.isDirectory(); }

        @Override
        public void delete() {
            if (targetFile.exists()) targetFile.delete();
        }

        @Override
        public void rename(String newName) throws IOException {
            if (newName == null || newName.contains("..")) throw new IOException("Invalid name");
            File dest = new File(targetFile.getParentFile(), newName).getCanonicalFile();
            if (dest.getPath().startsWith(rootDir.getPath() + File.separator)) {
                targetFile.renameTo(dest);
                targetFile = dest;
            }
        }

        @Override
        public void truncate(long byteOffset) throws IOException {
            if (targetFile.isFile()) {
                try (RandomAccessFile raf = new RandomAccessFile(targetFile, "rw")) {
                    raf.setLength(Math.max(0L, byteOffset));
                }
            }
        }

        @Override
        public void setFileConnection(String fileName) throws IOException {
            if ("..".equals(fileName)) {
                File p = targetFile.getParentFile();
                if (p != null && p.getPath().startsWith(rootDir.getPath())) targetFile = p;
            } else if (fileName != null) {
                File next = new File(targetFile, fileName).getCanonicalFile();
                if (!next.getPath().startsWith(rootDir.getPath())) throw new SecurityException("Sandbox violation");
                targetFile = next;
            }
        }

        @Override public String getName() { return targetFile.getName(); }
        @Override public String getPath() { return "/" + targetFile.getPath().substring(rootDir.getPath().length()).replace('\\', '/').replaceFirst("^/", ""); }
        @Override public String getURL() { return "file:///root" + getPath(); }
        @Override public long lastModified() { return targetFile.lastModified(); }
        @Override public InputStream openInputStream() throws IOException { return new FileInputStream(targetFile); }
        @Override public DataInputStream openDataInputStream() throws IOException { return new DataInputStream(openInputStream()); }
        @Override public OutputStream openOutputStream() throws IOException { create(); return new FileOutputStream(targetFile); }
        @Override public DataOutputStream openDataOutputStream() throws IOException { return new DataOutputStream(openOutputStream()); }
        @Override public void close() { open = false; }
    }
}
