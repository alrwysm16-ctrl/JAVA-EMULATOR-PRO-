package javax.microedition.io;

import java.io.IOException;

public interface HttpsConnection extends HttpConnection {
    javax.microedition.pki.Certificate getSecurityInfo() throws IOException;
}
