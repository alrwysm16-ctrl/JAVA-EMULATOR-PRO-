package javax.microedition.io;

public interface Datagram {
    byte[] getData();
    int getLength();
    int getOffset();
    void setData(byte[] buffer, int offset, int len);
    void setLength(int len);
    String getAddress();
    void setAddress(String addr);
    void setAddress(Datagram reference);
    void reset();
}
