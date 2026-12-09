package javax.microedition.midlet;

import com.example.j2me.runtime.J2meRuntimeHost;

public abstract class MIDlet {

    protected MIDlet() {
        J2meRuntimeHost.INSTANCE.setActiveMidlet(this);
    }

    protected abstract void startApp() throws MIDletStateChangeException;

    protected abstract void pauseApp();

    protected abstract void destroyApp(boolean unconditional) throws MIDletStateChangeException;

    public final void notifyDestroyed() {
        J2meRuntimeHost.INSTANCE.notifyMidletExited("notifyDestroyed()");
    }

    public final void notifyPaused() {
        J2meRuntimeHost.INSTANCE.isPaused().set(true);
    }

    public final String getAppProperty(String key) {
        if (key == null) return null;
        return J2meRuntimeHost.INSTANCE.getAppProperty(key);
    }

    public final void resumeRequest() {
        J2meRuntimeHost.INSTANCE.resumeSession();
    }

    public final boolean platformRequest(String URL) throws javax.microedition.io.ConnectionNotFoundException {
        if (URL == null || URL.isEmpty()) {
            throw new javax.microedition.io.ConnectionNotFoundException("Empty URL");
        }
        J2meRuntimeHost.INSTANCE.log("MIDLET", "platformRequest(" + URL + ")", com.example.j2me.engine.DiagnosticLogLevel.INFO);
        return false;
    }

    public final int checkPermission(String permission) {
        return 1; // Allowed in sandbox
    }

    public final void requestStartFromHost() throws MIDletStateChangeException {
        startApp();
    }

    public final void requestPauseFromHost() {
        pauseApp();
    }

    public final void requestDestroyFromHost() throws MIDletStateChangeException {
        destroyApp(true);
    }
}
