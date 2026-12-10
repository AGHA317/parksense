package parksense.protocol;

import java.util.Objects;

/** One protocol line: KEY or KEY:VALUE, e.g. "DIST:57" or "PING". Used in both directions. */
public final class Message {

    private final String key;
    private final String value;

    public Message(String key, String value) {
        this.key = Objects.requireNonNull(key, "key");
        this.value = value == null ? "" : value;
    }

    /** null for blank lines and boot noise. */
    public static Message parse(String line) {
        if (line == null) return null;
        String trimmed = line.trim();
        if (trimmed.isEmpty()) return null;
        int colon = trimmed.indexOf(':');
        String key = colon < 0 ? trimmed : trimmed.substring(0, colon);
        String value = colon < 0 ? "" : trimmed.substring(colon + 1);
        if (!isValidKey(key)) return null;
        return new Message(key, value);
    }

    // keys are short UPPER_CASE words; anything else is treated as noise
    static boolean isValidKey(String key) {
        if (key.isEmpty() || key.length() > 16) return false;
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            boolean ok = (c >= 'A' && c <= 'Z') || c == '_' || (i > 0 && c >= '0' && c <= '9');
            if (!ok) return false;
        }
        return true;
    }

    public String key() {
        return key;
    }

    public String value() {
        return value;
    }

    /** The value as an integer, or {@code null} if it is not a number. */
    public Integer intValue() {
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The text that goes over the wire (without '\n'). */
    public String toLine() {
        return value.isEmpty() ? key : key + ":" + value;
    }

    @Override
    public String toString() {
        return toLine();
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Message)) return false;
        Message m = (Message) o;
        return key.equals(m.key) && value.equals(m.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(key, value);
    }
}
