package parksense.transport;

import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/** Serial data comes in random chunks, so buffer until '\n'. Ignores '\r', drops overlong lines. */
public final class LineAssembler {

    public static final int MAX_LINE = 256;

    private final Consumer<String> sink;
    private final byte[] buf = new byte[MAX_LINE];
    private int len;
    private boolean overflow;

    public LineAssembler(Consumer<String> sink) {
        this.sink = sink;
    }

    public void feed(byte[] data, int off, int count) {
        for (int i = off; i < off + count; i++) {
            feed(data[i]);
        }
    }

    /** Called for every byte; hands a full line to the sink on '\n'. */
    public void feed(byte b) {
        if (b == '\r') return;
        if (b == '\n') {
            if (!overflow && len > 0) {
                sink.accept(new String(buf, 0, len, StandardCharsets.US_ASCII));
            }
            len = 0;
            overflow = false;
            return;
        }
        if (len < MAX_LINE) {
            buf[len++] = b;
        } else {
            overflow = true;
        }
    }
}
