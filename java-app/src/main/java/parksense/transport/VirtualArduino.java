package parksense.transport;

import java.util.function.Consumer;

/** Java copy of parksense.ino for the built-in simulator. Keep in sync with the sketch. */
public final class VirtualArduino {

    static final long MEASURE_INTERVAL_MS = 100;
    static final long REPORT_INTERVAL_MS = 200;
    static final long HOST_TIMEOUT_MS = 10_000;
    static final int NO_READING = -1;

    private final Consumer<String> out;

    private String mode = "AUTO";
    private String light = "OFF";
    private String zone = "NONE";
    private boolean buzzerOn;
    private boolean muted;
    private int warnCm = 50;
    private int dangerCm = 20;
    private int distanceCm = NO_READING;
    private final int[] samples = {NO_READING, NO_READING, NO_READING};
    private int sampleIdx;

    private long lastMeasure;
    private long lastReport;
    private long lastHost;
    private boolean booted;

    /** Negative = no echo. */
    private volatile int sensorCm = 120;

    public VirtualArduino(Consumer<String> out) {
        this.out = out;
    }

    public void setSensorDistance(int cm) {
        sensorCm = cm;
    }

    public synchronized void boot(long now) {
        booted = true;
        lastHost = now;
        lastMeasure = now;
        lastReport = now;
        send("STATUS", "READY");
        reportState();
    }

    /** Same job as loop() in the sketch; called every 20 ms by SimulatorTransport. */
    public synchronized void tick(long now) {
        if (!booted) boot(now);
        if (now - lastMeasure >= MEASURE_INTERVAL_MS) {
            lastMeasure = now;
            measure();
        }
        if (now - lastReport >= REPORT_INTERVAL_MS) {
            lastReport = now;
            reportDistance();
        }
        if ("MANUAL".equals(mode) && now - lastHost > HOST_TIMEOUT_MS) {
            send("STATUS", "HOST_TIMEOUT");
            setMode("AUTO");
        }
    }

    /** Same as handleCommand() in the sketch. */
    public synchronized void handleLine(String raw, long now) {
        raw = raw.replaceAll("[^ -~]", "");   // same as the sketch
        if (raw.isEmpty()) return;
        if (raw.length() > 31) {
            send("ERR", "TOO_LONG");
            return;
        }
        lastHost = now;
        int colon = raw.indexOf(':');
        String cmd = colon < 0 ? raw : raw.substring(0, colon);
        String value = colon < 0 ? "" : raw.substring(colon + 1);

        switch (cmd) {
            case "PING":
                send("PONG", Long.toString(now & 0x7FFFFFFF));
                return;
            case "GET_STATE":
                ack(cmd);
                reportState();
                reportDistance();
                return;
            case "SET_MODE":
                if (!value.equals("AUTO") && !value.equals("MANUAL")) {
                    send("ERR", "BAD_VALUE");
                    return;
                }
                setMode(value);
                ack(cmd);
                return;
            case "SET_LIGHT":
                if (!"MANUAL".equals(mode)) {
                    send("ERR", "NOT_MANUAL");
                    return;
                }
                if (!value.matches("GREEN|YELLOW|RED|OFF")) {
                    send("ERR", "BAD_VALUE");
                    return;
                }
                setLight(value);
                ack(cmd);
                return;
            case "SET_BUZZER":
                if (!"MANUAL".equals(mode)) {
                    send("ERR", "NOT_MANUAL");
                    return;
                }
                if (!value.matches("ON|OFF")) {
                    send("ERR", "BAD_VALUE");
                    return;
                }
                setBuzzer(value.equals("ON"));
                ack(cmd);
                return;
            case "SET_MUTE":
                if (!value.matches("ON|OFF")) {
                    send("ERR", "BAD_VALUE");
                    return;
                }
                muted = value.equals("ON");
                send("MUTE", muted ? "ON" : "OFF");
                if ("AUTO".equals(mode)) applyAuto();
                ack(cmd);
                return;
            case "SET_WARN":
            case "SET_DANGER": {
                if (!value.matches("[0-9]{1,5}") || Integer.parseInt(value) > 10_000) {
                    send("ERR", "BAD_VALUE");
                    return;
                }
                int v = Integer.parseInt(value);
                boolean isWarn = cmd.equals("SET_WARN");
                int newWarn = isWarn ? v : warnCm;
                int newDanger = isWarn ? dangerCm : v;
                if (newDanger < 5 || newWarn > 300 || newWarn < newDanger + 5) {
                    send("ERR", "OUT_OF_RANGE");
                    return;
                }
                warnCm = newWarn;
                dangerCm = newDanger;
                if (isWarn) send("WARN", Integer.toString(warnCm));
                else send("DANGER", Integer.toString(dangerCm));
                zone = "NONE";
                ack(cmd);
                return;
            }
            default:
                send("ERR", "UNKNOWN_CMD");
        }
    }

    private void measure() {
        int s = sensorCm;
        samples[sampleIdx] = (s < 2 || s > 400) ? NO_READING : s;
        sampleIdx = (sampleIdx + 1) % 3;
        distanceCm = filtered();
        String z = zoneFor(distanceCm);
        if (!z.equals(zone)) {
            zone = z;
            send("ZONE", zone);
        }
        if ("AUTO".equals(mode)) applyAuto();
    }

    private int filtered() {
        int[] valid = new int[3];
        int n = 0;
        for (int v : samples) {
            if (v != NO_READING) valid[n++] = v;
        }
        if (n == 0) return NO_READING;
        if (n == 1) return valid[0];
        if (n == 2) return (valid[0] + valid[1]) / 2;
        int a = valid[0], b = valid[1], c = valid[2];
        return Math.max(Math.min(a, b), Math.min(Math.max(a, b), c));
    }

    private String zoneFor(int cm) {
        if (cm == NO_READING) return "NONE";
        if (cm < dangerCm) return "DANGER";
        if (cm < warnCm) return "CAUTION";
        return "SAFE";
    }

    private void applyAuto() {
        switch (zone) {
            case "SAFE":
                setLight("GREEN");
                setBuzzer(false);
                break;
            case "CAUTION":
                setLight("YELLOW");
                setBuzzer(!muted);
                break;
            case "DANGER":
                setLight("RED");
                setBuzzer(!muted);
                break;
            default:
                setLight("OFF");
                setBuzzer(false);
        }
    }

    private void setMode(String m) {
        if (m.equals(mode)) return;
        mode = m;
        send("MODE", mode);
        if ("AUTO".equals(mode)) applyAuto();
        else setBuzzer(false);
    }

    private void setLight(String l) {
        if (l.equals(light)) return;
        light = l;
        send("LIGHT", light);
    }

    private void setBuzzer(boolean on) {
        if (on == buzzerOn) return;
        buzzerOn = on;
        send("BUZZER", on ? "ON" : "OFF");
    }

    private void reportState() {
        send("MODE", mode);
        send("LIGHT", light);
        send("BUZZER", buzzerOn ? "ON" : "OFF");
        send("MUTE", muted ? "ON" : "OFF");
        send("WARN", Integer.toString(warnCm));
        send("DANGER", Integer.toString(dangerCm));
        send("ZONE", zone);
    }

    private void reportDistance() {
        send("DIST", distanceCm == NO_READING ? "NONE" : Integer.toString(distanceCm));
    }

    private void ack(String cmd) {
        send("ACK", cmd);
    }

    private void send(String key, String value) {
        out.accept(key + ":" + value);
    }
}
