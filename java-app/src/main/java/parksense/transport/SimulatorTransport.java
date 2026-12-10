package parksense.transport;

import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Runs VirtualArduino in-process, for testing without a board or browser. */
public final class SimulatorTransport implements Transport {

    private static final long TICK_MS = 20;

    private volatile VirtualArduino board;
    private ScheduledExecutorService loop;   // plays the role of Arduino's loop(), every TICK_MS
    private volatile int initialDistance = 120;
    private volatile long startMs;

    /** Like Arduino's millis(): time since the virtual board was powered on. */
    private long millis() {
        return System.currentTimeMillis() - startMs;
    }

    public void setSensorDistance(int cm) {
        initialDistance = cm;
        VirtualArduino b = board;
        if (b != null) b.setSensorDistance(cm);
    }

    @Override
    public synchronized void open(Listener listener) {
        close();
        VirtualArduino b = new VirtualArduino(listener::onLine);
        b.setSensorDistance(initialDistance);
        board = b;
        loop = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "virtual-arduino");
            t.setDaemon(true);
            return t;
        });
        // fake the Uno's reset-on-connect (shorter than the real ~1.5 s)
        startMs = System.currentTimeMillis();
        loop.scheduleAtFixedRate(() -> b.tick(millis()), 300, TICK_MS, TimeUnit.MILLISECONDS);
    }

    @Override
    public void send(String line) throws IOException {
        VirtualArduino b = board;
        ScheduledExecutorService l = loop;
        if (b == null || l == null) throw new IOException("Not connected.");
        l.execute(() -> b.handleLine(line, millis()));   // run on the board thread, like real serial input
    }

    @Override
    public synchronized void close() {
        if (loop != null) loop.shutdownNow();
        loop = null;
        board = null;
    }

    @Override
    public boolean isOpen() {
        return board != null;
    }

    @Override
    public String description() {
        return "Built-in simulator";
    }
}
