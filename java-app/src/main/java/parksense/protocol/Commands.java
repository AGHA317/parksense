package parksense.protocol;

/**
 * Builds every command the app can send (PC -> Arduino). See docs/protocol.md.
 * Same limits as the sketch, so bad values never go out.
 */
public final class Commands {

    public static final int MIN_DANGER_CM = 5;
    public static final int MAX_WARN_CM = 300;
    public static final int MIN_GAP_CM = 5;

    public enum Mode { AUTO, MANUAL }

    public enum Light { OFF, GREEN, YELLOW, RED }

    private Commands() {
    }

    public static Message ping() {
        return new Message("PING", "");
    }

    public static Message getState() {
        return new Message("GET_STATE", "");
    }

    public static Message setMode(Mode mode) {
        return new Message("SET_MODE", mode.name());
    }

    public static Message setLight(Light light) {
        return new Message("SET_LIGHT", light.name());
    }

    public static Message setBuzzer(boolean on) {
        return new Message("SET_BUZZER", on ? "ON" : "OFF");
    }

    public static Message setMute(boolean on) {
        return new Message("SET_MUTE", on ? "ON" : "OFF");
    }

    public static Message setWarn(int cm, int currentDangerCm) {
        validateThresholds(cm, currentDangerCm);
        return new Message("SET_WARN", Integer.toString(cm));
    }

    public static Message setDanger(int cm, int currentWarnCm) {
        validateThresholds(currentWarnCm, cm);
        return new Message("SET_DANGER", Integer.toString(cm));
    }

    /** @throws IllegalArgumentException if the Arduino would reject the pair */
    public static void validateThresholds(int warnCm, int dangerCm) {
        if (dangerCm < MIN_DANGER_CM) {
            throw new IllegalArgumentException("Danger distance must be at least " + MIN_DANGER_CM + " cm.");
        }
        if (warnCm > MAX_WARN_CM) {
            throw new IllegalArgumentException("Warning distance must be at most " + MAX_WARN_CM + " cm.");
        }
        if (warnCm < dangerCm + MIN_GAP_CM) {
            throw new IllegalArgumentException(
                    "Warning distance must be at least " + MIN_GAP_CM + " cm larger than the danger distance.");
        }
    }
}
