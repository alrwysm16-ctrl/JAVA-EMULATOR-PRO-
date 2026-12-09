package javax.microedition.rms;

import com.example.j2me.runtime.J2meRuntimeHost;
import com.example.j2me.runtime.RecordStoreInstance;
import com.example.j2me.runtime.RecordStoreManager;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class RecordStore {
    public static final int AUTHMODE_PRIVATE = 0;
    public static final int AUTHMODE_ANY = 1;

    private final RecordStoreInstance instance;
    private final List<RecordListener> listeners = Collections.synchronizedList(new ArrayList<>());
    private volatile boolean open = true;
    private volatile int version = 1;
    private volatile long lastModified = System.currentTimeMillis();

    private RecordStore(RecordStoreInstance instance) {
        this.instance = instance;
    }

    private static RecordStoreManager requireManager() {
        RecordStoreManager mgr = J2meRuntimeHost.INSTANCE.getRmsManager();
        if (mgr == null) {
            mgr = new RecordStoreManager(new File("rms_fallback"));
        }
        return mgr;
    }

    public static RecordStore openRecordStore(String recordStoreName, boolean createIfNecessary)
        throws RecordStoreException {
        if (recordStoreName == null || recordStoreName.isEmpty()) {
            throw new IllegalArgumentException("Empty recordStoreName");
        }
        RecordStoreInstance inst = requireManager().open(recordStoreName, createIfNecessary);
        if (inst == null) {
            throw new RecordStoreNotFoundException(recordStoreName);
        }
        return new RecordStore(inst);
    }

    public static RecordStore openRecordStore(
        String recordStoreName, boolean createIfNecessary, int authmode, boolean writable
    ) throws RecordStoreException {
        return openRecordStore(recordStoreName, createIfNecessary);
    }

    public static RecordStore openRecordStore(
        String recordStoreName, String vendorName, String suiteName
    ) throws RecordStoreException {
        return openRecordStore(recordStoreName, false);
    }

    public static void deleteRecordStore(String recordStoreName) throws RecordStoreException {
        if (recordStoreName == null || recordStoreName.isEmpty()) {
            throw new RecordStoreNotFoundException("Empty name");
        }
        if (!requireManager().delete(recordStoreName)) {
            throw new RecordStoreNotFoundException(recordStoreName);
        }
    }

    public static String[] listRecordStores() {
        String[] arr = requireManager().listStores();
        return (arr == null || arr.length == 0) ? null : arr;
    }

    private void ensureOpen() throws RecordStoreNotOpenException {
        if (!open) throw new RecordStoreNotOpenException("RecordStore closed");
    }

    public void closeRecordStore() throws RecordStoreException {
        open = false;
    }

    public String getName() throws RecordStoreNotOpenException {
        ensureOpen();
        return instance.getName();
    }

    public int getVersion() throws RecordStoreNotOpenException {
        ensureOpen();
        return version;
    }

    public int getNumRecords() throws RecordStoreNotOpenException {
        ensureOpen();
        return instance.getNumRecords();
    }

    public int getSize() throws RecordStoreNotOpenException {
        ensureOpen();
        return instance.getSize();
    }

    public int getSizeAvailable() throws RecordStoreNotOpenException {
        ensureOpen();
        return 4 * 1024 * 1024;
    }

    public long getLastModified() throws RecordStoreNotOpenException {
        ensureOpen();
        return lastModified;
    }

    public int getNextRecordID() throws RecordStoreException {
        ensureOpen();
        return instance.getNextRecordId();
    }

    public int addRecord(byte[] data, int offset, int numBytes) throws RecordStoreException {
        ensureOpen();
        int id = instance.addRecord(data, offset, numBytes);
        version++;
        lastModified = System.currentTimeMillis();
        synchronized (listeners) {
            for (RecordListener l : listeners) l.recordAdded(this, id);
        }
        return id;
    }

    public void deleteRecord(int recordId) throws RecordStoreException {
        ensureOpen();
        if (!instance.deleteRecord(recordId)) {
            throw new InvalidRecordIDException("No record " + recordId);
        }
        version++;
        lastModified = System.currentTimeMillis();
        synchronized (listeners) {
            for (RecordListener l : listeners) l.recordDeleted(this, recordId);
        }
    }

    public int getRecordSize(int recordId) throws RecordStoreException {
        ensureOpen();
        int sz = instance.getRecordSize(recordId);
        if (sz < 0) throw new InvalidRecordIDException("No record " + recordId);
        return sz;
    }

    public int getRecord(int recordId, byte[] buffer, int offset) throws RecordStoreException {
        ensureOpen();
        byte[] data = instance.getRecord(recordId);
        if (data == null) throw new InvalidRecordIDException("No record " + recordId);
        System.arraycopy(data, 0, buffer, offset, data.length);
        return data.length;
    }

    public byte[] getRecord(int recordId) throws RecordStoreException {
        ensureOpen();
        byte[] data = instance.getRecord(recordId);
        if (data == null) throw new InvalidRecordIDException("No record " + recordId);
        return data;
    }

    public void setRecord(int recordId, byte[] newData, int offset, int numBytes) throws RecordStoreException {
        ensureOpen();
        if (!instance.hasRecord(recordId)) {
            throw new InvalidRecordIDException("No record " + recordId);
        }
        instance.setRecord(recordId, newData, offset, numBytes);
        version++;
        lastModified = System.currentTimeMillis();
        synchronized (listeners) {
            for (RecordListener l : listeners) l.recordChanged(this, recordId);
        }
    }

    public void setMode(int authmode, boolean writable) throws RecordStoreException {
        ensureOpen();
    }

    public void addRecordListener(RecordListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeRecordListener(RecordListener listener) {
        listeners.remove(listener);
    }

    public RecordEnumeration enumerateRecords(
        RecordFilter filter, RecordComparator comparator, boolean keepUpdated
    ) throws RecordStoreNotOpenException {
        ensureOpen();
        return new RecordEnumerationImpl(this, filter, comparator, keepUpdated);
    }

    private static final class RecordEnumerationImpl implements RecordEnumeration {
        private final RecordStore store;
        private final RecordFilter filter;
        private final RecordComparator comparator;
        private boolean keepUpdated;
        private int[] ids = new int[0];
        private int cursor = 0;

        RecordEnumerationImpl(
            RecordStore store, RecordFilter filter, RecordComparator comparator, boolean keepUpdated
        ) {
            this.store = store;
            this.filter = filter;
            this.comparator = comparator;
            this.keepUpdated = keepUpdated;
            rebuild();
        }

        @Override
        public int numRecords() {
            return ids.length;
        }

        @Override
        public boolean hasNextElement() {
            return cursor < ids.length;
        }

        @Override
        public boolean hasPreviousElement() {
            return cursor > 0;
        }

        @Override
        public int nextRecordId() throws InvalidRecordIDException {
            if (!hasNextElement()) throw new InvalidRecordIDException();
            return ids[cursor++];
        }

        @Override
        public byte[] nextRecord() throws RecordStoreException {
            int id = nextRecordId();
            return store.getRecord(id);
        }

        @Override
        public int previousRecordId() throws InvalidRecordIDException {
            if (!hasPreviousElement()) throw new InvalidRecordIDException();
            return ids[--cursor];
        }

        @Override
        public byte[] previousRecord() throws RecordStoreException {
            int id = previousRecordId();
            return store.getRecord(id);
        }

        @Override
        public void reset() {
            cursor = 0;
        }

        @Override
        public void rebuild() {
            int[] rawIds = store.instance.getRecordIds();
            Arrays.sort(rawIds);
            List<Integer> matched = new ArrayList<>();
            for (int id : rawIds) {
                byte[] rec = store.instance.getRecord(id);
                if (rec == null) continue;
                if (filter == null || filter.matches(rec)) {
                    matched.add(id);
                }
            }
            if (comparator != null && matched.size() > 1) {
                Collections.sort(matched, (a, b) -> {
                    byte[] ra = store.instance.getRecord(a);
                    byte[] rb = store.instance.getRecord(b);
                    return comparator.compare(ra != null ? ra : new byte[0], rb != null ? rb : new byte[0]);
                });
            }
            ids = new int[matched.size()];
            for (int i = 0; i < matched.size(); i++) ids[i] = matched.get(i);
            cursor = 0;
        }

        @Override
        public void keepUpdated(boolean keepUpdated) {
            this.keepUpdated = keepUpdated;
        }

        @Override
        public boolean isKeptUpdated() {
            return keepUpdated;
        }

        @Override
        public void destroy() {
            ids = new int[0];
        }
    }
}
