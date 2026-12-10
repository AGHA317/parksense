package parksense.transport;

import java.io.IOException;

/**
 * Line-based link to the Arduino. Implementations: USB serial, wokwi.com bridge, built-in sim.
 * The controller only talks to this interface, so it doesn't care which one is used.
 */
public interface Transport {

    /** Called from the reader thread, not the EDT. */
    interface Listener {
        void onLine(String line);

        void onDisconnected(String reason);
    }

    /** Connects and starts delivering lines to the listener. @throws IOException with a message the user can read */
    void open(Listener listener) throws IOException;

    /** Appends the '\n'. */
    void send(String line) throws IOException;

    /** Idempotent, doesn't fire onDisconnected. */
    void close();

    boolean isOpen();

    /** Short text for the status bar, e.g. "COM3". */
    String description();
}
