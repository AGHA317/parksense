package parksense.app;

import parksense.protocol.Commands;
import parksense.protocol.DeviceState;
import parksense.protocol.Message;
import parksense.transport.Transport;

import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * The middle layer between the window and the Arduino: connects, parses every incoming line
 * into DeviceState, sends commands, pings every 2 s and reconnects when the link drops.
 * Listener callbacks run on the EDT, so the GUI can update directly.
 */
public final class ParkSenseController {

    public static final int HEARTBEAT_MS = 2000;
    public static final int STALE_AFTER_MS = 3000;
    public static final int RECONNECT_DELAY_MS = 3000;

    public enum Status { DISCONNECTED, CONNECTING, CONNECTED, NO_DATA, RECONNECTING }

    public enum Direction { IN, OUT, INFO, ERROR }

    /** Implemented by MainFrame. */
    public interface Listener {
        void onStatus(Status status, String detail);

        void onState(DeviceState state);

        /** Called for each DIST message: {@code cm} is null when the sensor has no echo. */
        void onDistance(long timeMs, Integer cm);

        void onLog(Direction direction, String text);
    }

    private final List<Listener> listeners = new ArrayList<>();
    // open/send/close can block, so they run here and never freeze the GUI
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "parksense-io");
        t.setDaemon(true);
        return t;
    });
    private final Timer heartbeat = new Timer(HEARTBEAT_MS, e -> onHeartbeat());
    private final Timer reconnectTimer = new Timer(RECONNECT_DELAY_MS, e -> reconnect());

    private DeviceState state = new DeviceState();
    private Supplier<Transport> factory;
    private Transport transport;
    private Status status = Status.DISCONNECTED;
    private boolean autoReconnect = true;
    private boolean handshakeDone;     // first line received -> we know the sketch is running
    private long lastRxMs;
    private long pingSentMs = -1;
    private long rttMs = -1;           // round trip of the last PING/PONG
    private long rxCount;
    private long txCount;
    private long errCount;

    public ParkSenseController() {
        reconnectTimer.setRepeats(false);
    }

    public void addListener(Listener l) {
        listeners.add(l);
    }

    public void setAutoReconnect(boolean on) {
        autoReconnect = on;
        if (!on && status == Status.RECONNECTING) {
            reconnectTimer.stop();
            setStatus(Status.DISCONNECTED, "Auto-reconnect turned off.");
        }
    }

    /** The factory is kept so the same connection can be rebuilt on reconnect. */
    public void connect(Supplier<Transport> factory) {
        disconnect();
        this.factory = factory;
        openTransport(false);
    }

    private void openTransport(boolean isRetry) {
        Transport t = factory.get();
        transport = t;
        state = new DeviceState();
        handshakeDone = false;
        rttMs = -1;
        pingSentMs = -1;
        setStatus(isRetry ? Status.RECONNECTING : Status.CONNECTING, "Opening " + t.description() + "...");
        fireState();

        io.execute(() -> {
            try {
                // transport threads -> hop over to the EDT
                t.open(new Transport.Listener() {
                    @Override
                    public void onLine(String line) {
                        SwingUtilities.invokeLater(() -> handleLine(t, line));
                    }

                    @Override
                    public void onDisconnected(String reason) {
                        SwingUtilities.invokeLater(() -> handleLinkLost(t, reason));
                    }
                });
                SwingUtilities.invokeLater(() -> {
                    if (transport != t) {   // user disconnected while we were opening
                        t.close();
                        return;
                    }
                    lastRxMs = System.currentTimeMillis();
                    log(Direction.INFO, "Port open: " + t.description() + ". Waiting for the Arduino...");
                    heartbeat.start();
                });
            } catch (IOException | RuntimeException ex) {
                SwingUtilities.invokeLater(() -> {
                    if (transport != t) return;
                    transport = null;
                    errCount++;
                    log(Direction.ERROR, ex.getMessage());
                    if (isRetry && autoReconnect) {
                        setStatus(Status.RECONNECTING, "Retrying in " + RECONNECT_DELAY_MS / 1000 + " s...");
                        reconnectTimer.restart();
                    } else {
                        setStatus(Status.DISCONNECTED, ex.getMessage());
                    }
                });
            }
        });
    }

    /** Closes the link on purpose. Never triggers auto-reconnect. */
    public void disconnect() {
        reconnectTimer.stop();
        heartbeat.stop();
        Transport t = transport;
        transport = null;
        if (t != null) {
            io.execute(t::close);
            log(Direction.INFO, "Disconnected from " + t.description() + ".");
        }
        if (status != Status.DISCONNECTED) setStatus(Status.DISCONNECTED, "Not connected.");
    }

    private void reconnect() {
        if (factory == null || transport != null) return;
        openTransport(true);
    }

    private void handleLinkLost(Transport t, String reason) {
        if (transport != t) return;
        transport = null;
        heartbeat.stop();
        errCount++;
        log(Direction.ERROR, reason);
        if (autoReconnect && factory != null) {
            setStatus(Status.RECONNECTING, reason + " Reconnecting...");
            reconnectTimer.restart();
        } else {
            setStatus(Status.DISCONNECTED, reason);
        }
    }

    // every line from the Arduino ends up here (on the EDT)
    private void handleLine(Transport t, String line) {
        if (transport != t) return;   // late line from a closed connection
        long now = System.currentTimeMillis();
        lastRxMs = now;
        rxCount++;

        Message m = Message.parse(line);
        if (m == null) {
            log(Direction.IN, line + "    (ignored: not a protocol message)");
            return;
        }
        boolean known = state.apply(m);
        if (!known) {
            errCount++;
            log(Direction.ERROR, "Unrecognised message from Arduino: " + line);
            return;
        }

        switch (m.key()) {
            case "DIST":
                fireDistance(now, state.distanceCm());
                break;   // 5x/s, would flood the log
            case "PONG":
                if (pingSentMs > 0) rttMs = now - pingSentMs;
                pingSentMs = -1;
                break;
            case "ERR":
                errCount++;
                log(Direction.ERROR, "Arduino rejected a command: " + m.value() + " (" + explainError(m.value()) + ")");
                break;
            case "STATUS":
                log(Direction.IN, line);
                if ("READY".equals(m.value())) log(Direction.INFO, "Arduino booted.");
                if ("HOST_TIMEOUT".equals(m.value())) {
                    log(Direction.INFO, "Arduino heard nothing for 10 s and returned to AUTO (fail-safe).");
                }
                break;
            default:
                log(Direction.IN, line);
        }

        // first valid message: board is alive, ask for the full state once
        if (!handshakeDone) {
            handshakeDone = true;
            setStatus(Status.CONNECTED, "Connected to " + t.description());
            send(Commands.getState());
        } else if (status == Status.NO_DATA) {
            setStatus(Status.CONNECTED, "Data flowing again.");
        }
        fireState();
    }

    static String explainError(String code) {
        switch (code) {
            case "NOT_MANUAL":
                return "switch to MANUAL mode first";
            case "BAD_VALUE":
                return "value not allowed for this command";
            case "OUT_OF_RANGE":
                return "danger >= 5 cm, warning <= 300 cm, warning >= danger + 5 cm";
            case "UNKNOWN_CMD":
                return "the Arduino does not know this command";
            case "TOO_LONG":
                return "command longer than 31 characters";
            default:
                return "see docs/protocol.md";
        }
    }

    // every HEARTBEAT_MS: check that data still arrives, then PING (also keeps the
    // Arduino's 10 s watchdog from dropping MANUAL mode)
    private void onHeartbeat() {
        if (transport == null) return;
        long now = System.currentTimeMillis();
        if (now - lastRxMs > STALE_AFTER_MS) {
            if (status == Status.CONNECTED) {
                setStatus(Status.NO_DATA, "No data for " + (now - lastRxMs) / 1000
                        + " s. Is the simulator paused or the board stuck?");
            } else if (status == Status.CONNECTING || status == Status.RECONNECTING) {
                setStatus(Status.NO_DATA, "Port is open but nothing was received."
                        + " Wrong port, or the ParkSense sketch is not uploaded?");
                log(Direction.ERROR, "No messages from " + transport.description()
                        + ". Check the port and that parksense.ino is running.");
            }
        }
        pingSentMs = now;
        sendQuietly(Commands.ping());
    }

    /** Sends a command and logs it. Errors are logged, never thrown at the GUI. */
    public void send(Message m) {
        log(Direction.OUT, m.toLine());
        sendQuietly(m);
    }

    /** Raw command from the log box, sent as typed (upper-cased). */
    public void sendRaw(String text) {
        String line = text.trim().toUpperCase();
        if (line.isEmpty()) return;
        if (line.length() > 31) {
            log(Direction.ERROR, "Not sent: commands are at most 31 characters.");
            return;
        }
        log(Direction.OUT, line);
        sendLine(line);
    }

    private void sendQuietly(Message m) {
        sendLine(m.toLine());
    }

    // queued on the io thread, so a slow port never blocks the GUI
    private void sendLine(String line) {
        Transport t = transport;
        if (t == null) {
            log(Direction.ERROR, "Not connected: \"" + line + "\" was not sent.");
            return;
        }
        txCount++;
        io.execute(() -> {
            try {
                t.send(line);
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> {
                    errCount++;
                    log(Direction.ERROR, "Send failed: " + ex.getMessage());
                });
            }
        });
    }

    public boolean isConnected() {
        return transport != null && (status == Status.CONNECTED || status == Status.NO_DATA);
    }

    public DeviceState state() {
        return state;
    }

    public Status status() {
        return status;
    }

    public long rttMs() {
        return rttMs;
    }

    public long rxCount() {
        return rxCount;
    }

    public long txCount() {
        return txCount;
    }

    public long errCount() {
        return errCount;
    }

    public void shutdown() {
        disconnect();
        io.shutdown();
    }

    private void setStatus(Status s, String detail) {
        status = s;
        for (Listener l : listeners) l.onStatus(s, detail);
    }

    private void fireState() {
        for (Listener l : listeners) l.onState(state);
    }

    private void fireDistance(long t, Integer cm) {
        for (Listener l : listeners) l.onDistance(t, cm);
    }

    private void log(Direction d, String text) {
        for (Listener l : listeners) l.onLog(d, text);
    }
}
