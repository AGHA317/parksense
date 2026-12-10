package parksense.transport;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;

/**
 * Link to the wokwi.com simulator (no account). The site can't expose its serial port, so
 * wokwi-bridge.js runs in the Wokwi tab: it POSTs Serial Monitor lines to /rx and
 * long-polls /tx for commands to type in. Loopback only, wokwi.com origins only.
 *
 * Arduino -> app: browser POST /rx   (lines from the Serial Monitor)
 * app -> Arduino: browser GET  /tx   (waits up to POLL_MS for queued commands)
 */
public final class WokwiBridgeTransport implements Transport {

    public static final int DEFAULT_PORT = 4001;
    static final long POLL_MS = 10_000;
    /** Queue cap while no tab is polling. */
    static final int MAX_QUEUED = 32;
    private static final int MAX_BODY = 64 * 1024;
    private static final String SCRIPT_RESOURCE = "wokwi-bridge.js";

    private final int port;
    private final LinkedBlockingDeque<String> outgoing = new LinkedBlockingDeque<>();   // commands waiting for /tx
    private volatile HttpServer server;
    private volatile ExecutorService pool;

    public WokwiBridgeTransport(int port) {
        this.port = port;
    }

    @Override
    public void open(Listener listener) throws IOException {
        if (port < 1 || port > 65535) throw new IOException("Port must be between 1 and 65535.");
        String script = bridgeScript(port);
        HttpServer s;
        try {
            s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        } catch (BindException e) {
            throw new IOException("Port " + port + " is already in use. Close the other ParkSense window"
                    + " or choose another bridge port.", e);
        }
        LineAssembler lines = new LineAssembler(listener::onLine);
        s.createContext("/", ex -> handle(ex, lines, script));
        ExecutorService p = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "wokwi-bridge-" + port);
            t.setDaemon(true);
            return t;
        });
        s.setExecutor(p);   // own threads, so a waiting /tx doesn't block /rx
        outgoing.clear();
        s.start();
        pool = p;
        server = s;
    }

    // one HTTP request from the Wokwi tab
    private void handle(HttpExchange ex, LineAssembler lines, String script) throws IOException {
        try {
            String origin = ex.getRequestHeaders().getFirst("Origin");
            // other websites must not be able to drive the board
            if (!isAllowedOrigin(origin)) {
                reply(ex, 403, "Only pages from wokwi.com may use the ParkSense bridge.");
                return;
            }
            Headers h = ex.getResponseHeaders();
            h.set("Access-Control-Allow-Origin", origin);
            h.set("Vary", "Origin");
            h.set("Cache-Control", "no-store");
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getPath();

            if ("OPTIONS".equals(method)) {
                // CORS preflight (Chrome also asks about local network access)
                h.set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
                h.set("Access-Control-Allow-Headers", "Content-Type");
                h.set("Access-Control-Allow-Private-Network", "true");
                h.set("Access-Control-Max-Age", "600");
                ex.sendResponseHeaders(204, -1);
                return;
            }
            if ("POST".equals(method) && "/rx".equals(path)) {
                byte[] body = readBody(ex.getRequestBody());
                synchronized (lines) {
                    for (byte b : body) lines.feed(b);
                    lines.feed((byte) '\n');
                }
                ex.sendResponseHeaders(204, -1);
            } else if ("GET".equals(method) && "/tx".equals(path)) {
                // long poll: answer as soon as a command is queued, or 204 after POLL_MS
                List<String> batch = new ArrayList<>();
                String first = outgoing.poll(POLL_MS, TimeUnit.MILLISECONDS);
                if (first == null) {
                    ex.sendResponseHeaders(204, -1);
                    return;
                }
                batch.add(first);
                outgoing.drainTo(batch);
                reply(ex, 200, String.join("\n", batch) + "\n");
            } else if ("GET".equals(method) && "/bridge.js".equals(path)) {
                h.set("Content-Type", "text/javascript; charset=utf-8");
                reply(ex, 200, script);
            } else {
                reply(ex, 404, "Unknown path.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            ex.close();
        }
    }

    public static boolean isAllowedOrigin(String origin) {
        if (origin == null) return false;
        try {
            URI u = new URI(origin);
            String host = u.getHost();
            return "https".equals(u.getScheme()) && host != null
                    && (host.equals("wokwi.com") || host.endsWith(".wokwi.com"));
        } catch (Exception e) {
            return false;
        }
    }

    private static byte[] readBody(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) > 0) {
            if (buf.size() + n > MAX_BODY) throw new IOException("Request too large.");
            buf.write(chunk, 0, n);
        }
        return buf.toByteArray();
    }

    private static void reply(HttpExchange ex, int code, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (!ex.getResponseHeaders().containsKey("Content-Type")) {
            ex.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        }
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream o = ex.getResponseBody()) {
            o.write(bytes);
        }
    }

    @Override
    public void send(String line) throws IOException {
        if (!isOpen()) throw new IOException("Not connected.");
        while (outgoing.size() >= MAX_QUEUED) outgoing.pollFirst();   // drop oldest
        outgoing.offerLast(line);
    }

    @Override
    public void close() {
        HttpServer s = server;
        server = null;
        if (s != null) s.stop(0);
        ExecutorService p = pool;
        pool = null;
        if (p != null) p.shutdownNow();     // interrupts pending long-polls
        outgoing.clear();
    }

    @Override
    public boolean isOpen() {
        return server != null;
    }

    @Override
    public String description() {
        return "wokwi.com bridge on 127.0.0.1:" + port;
    }

    /** One-liner to paste into the Wokwi tab's console. */
    public static String loaderSnippet(int port) {
        return "fetch('http://127.0.0.1:" + port + "/bridge.js').then(r=>r.text()).then(eval)";
    }

    /** wokwi-bridge.js from the jar, with the port filled in. */
    public static String bridgeScript(int port) throws IOException {
        try (InputStream in = WokwiBridgeTransport.class.getResourceAsStream(SCRIPT_RESOURCE)) {
            if (in == null) throw new IOException(SCRIPT_RESOURCE + " is missing from the build.");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("__PORT__", Integer.toString(port));
        }
    }
}
