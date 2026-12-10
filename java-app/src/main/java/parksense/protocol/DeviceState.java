package parksense.protocol;

/**
 * The GUI's copy of the board state, built only from what the Arduino reports
 * (the app never guesses). Only touched on the Swing thread (EDT).
 */
public final class DeviceState {

    /** Distance in cm, or {@code null} when the sensor reports no echo. */
    private Integer distanceCm;
    private String zone = "NONE";
    private String mode = "?";
    private String light = "OFF";
    private boolean buzzerOn;
    private boolean muted;
    private int warnCm = 50;
    private int dangerCm = 20;
    private String lastStatus = "";
    private String lastError = "";
    private long uptimeMs = -1;   // from the last PONG

    /** Updates the field the message is about. @return false if the message wasn't understood */
    public boolean apply(Message m) {
        String v = m.value();
        switch (m.key()) {
            case "DIST":
                if ("NONE".equals(v)) {
                    distanceCm = null;
                    return true;
                }
                Integer d = m.intValue();
                if (d == null || d < 0 || d > 1000) return false;
                distanceCm = d;
                return true;
            case "ZONE":
                if (!oneOf(v, "NONE", "SAFE", "CAUTION", "DANGER")) return false;
                zone = v;
                return true;
            case "MODE":
                if (!oneOf(v, "AUTO", "MANUAL")) return false;
                mode = v;
                return true;
            case "LIGHT":
                if (!oneOf(v, "OFF", "GREEN", "YELLOW", "RED")) return false;
                light = v;
                return true;
            case "BUZZER":
                if (!oneOf(v, "ON", "OFF")) return false;
                buzzerOn = "ON".equals(v);
                return true;
            case "MUTE":
                if (!oneOf(v, "ON", "OFF")) return false;
                muted = "ON".equals(v);
                return true;
            case "WARN": {
                Integer w = m.intValue();
                if (w == null) return false;
                warnCm = w;
                return true;
            }
            case "DANGER": {
                Integer x = m.intValue();
                if (x == null) return false;
                dangerCm = x;
                return true;
            }
            case "STATUS":
                lastStatus = v;
                return true;
            case "ERR":
                lastError = v;
                return true;
            case "PONG": {
                Integer u = m.intValue();
                if (u == null) return false;
                uptimeMs = u;
                return true;
            }
            case "ACK":
                return true;
            default:
                return false;
        }
    }

    private static boolean oneOf(String v, String... options) {
        for (String o : options) {
            if (o.equals(v)) return true;
        }
        return false;
    }

    public Integer distanceCm() {
        return distanceCm;
    }

    public String zone() {
        return zone;
    }

    public String mode() {
        return mode;
    }

    public boolean isManual() {
        return "MANUAL".equals(mode);
    }

    public String light() {
        return light;
    }

    public boolean buzzerOn() {
        return buzzerOn;
    }

    public boolean muted() {
        return muted;
    }

    public int warnCm() {
        return warnCm;
    }

    public int dangerCm() {
        return dangerCm;
    }

    public String lastStatus() {
        return lastStatus;
    }

    public String lastError() {
        return lastError;
    }

    public long uptimeMs() {
        return uptimeMs;
    }
}
