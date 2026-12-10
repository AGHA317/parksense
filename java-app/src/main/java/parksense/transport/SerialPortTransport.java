package parksense.transport;

import com.fazecast.jSerialComm.SerialPort;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** A real USB serial (COM) port, using the jSerialComm library. */
public final class SerialPortTransport implements Transport {

    public static final int BAUD = 115200;

    private final String portName;
    private volatile SerialPort port;
    private volatile boolean closing;   // set by close() so the reader knows the stop was on purpose
    private Thread reader;

    public SerialPortTransport(String portName) {
        this.portName = portName;
    }

    public static List<PortInfo> listPorts() {
        List<PortInfo> out = new ArrayList<>();
        for (SerialPort p : SerialPort.getCommPorts()) {
            out.add(new PortInfo(p.getSystemPortName(), p.getPortDescription()));
        }
        return out;
    }

    public static final class PortInfo {
        public final String name;
        public final String description;

        PortInfo(String name, String description) {
            this.name = name;
            this.description = description;
        }

        @Override
        public String toString() {
            return description == null || description.isEmpty() ? name : name + " - " + description;
        }
    }

    @Override
    public void open(Listener listener) throws IOException {
        if (portName == null || portName.isEmpty()) {
            throw new IOException("No serial port selected. Plug in the Arduino and press Refresh.");
        }
        SerialPort p = SerialPort.getCommPort(portName);
        p.setComPortParameters(BAUD, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
        // readBytes() waits up to 200 ms for data, then returns what it has
        p.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, 200, 0);
        if (!p.openPort()) {
            throw new IOException("Could not open " + portName
                    + ". Check that it is the Arduino's port and that the Arduino IDE Serial Monitor is closed.");
        }
        port = p;
        closing = false;

        LineAssembler lines = new LineAssembler(listener::onLine);
        reader = new Thread(() -> readLoop(p, lines, listener), "serial-reader-" + portName);
        reader.setDaemon(true);
        reader.start();
    }

    // background thread: bytes -> LineAssembler -> listener.onLine()
    private void readLoop(SerialPort p, LineAssembler lines, Listener listener) {
        byte[] buf = new byte[256];
        while (!closing) {
            int n = p.readBytes(buf, buf.length);
            if (n < 0 || !p.isOpen()) {   // cable pulled
                if (!closing) {
                    closeQuietly();
                    listener.onDisconnected("Serial port " + portName + " was disconnected.");
                }
                return;
            }
            lines.feed(buf, 0, n);
        }
    }

    @Override
    public void send(String line) throws IOException {
        SerialPort p = port;
        if (p == null || !p.isOpen()) throw new IOException("Not connected.");
        byte[] data = (line + "\n").getBytes(StandardCharsets.US_ASCII);
        synchronized (this) {   // heartbeat and GUI may send at the same time
            int written = p.writeBytes(data, data.length);
            if (written != data.length) throw new IOException("Write to " + portName + " failed.");
        }
    }

    @Override
    public void close() {
        closing = true;
        closeQuietly();
    }

    private void closeQuietly() {
        SerialPort p = port;
        port = null;
        if (p != null) p.closePort();
    }

    @Override
    public boolean isOpen() {
        SerialPort p = port;
        return p != null && p.isOpen();
    }

    @Override
    public String description() {
        return portName + " @ " + BAUD + " baud";
    }
}
