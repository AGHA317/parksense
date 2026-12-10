package parksense;

import parksense.app.ParkSenseController;
import parksense.protocol.Commands;
import parksense.protocol.DeviceState;
import parksense.protocol.Message;
import parksense.transport.LineAssembler;
import parksense.transport.SimulatorTransport;
import parksense.transport.WokwiBridgeTransport;
import parksense.transport.Transport;
import parksense.transport.VirtualArduino;

import javax.swing.SwingUtilities;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Plain-JDK test runner (build.ps1 test). Exit code 1 on any failure. */
public final class SelfTest {

    private static int passed;
    private static final List<String> failures = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        run("Message parsing", SelfTest::messageParsing);
        run("Line assembly from chunks", SelfTest::lineAssembly);
        run("Threshold validation", SelfTest::thresholds);
        run("DeviceState applies Arduino messages", SelfTest::deviceState);
        run("Virtual Arduino: AUTO zones", SelfTest::virtualAuto);
        run("Virtual Arduino: MANUAL commands and errors", SelfTest::virtualManual);
        run("Virtual Arduino: host watchdog", SelfTest::virtualWatchdog);
        run("wokwi.com browser bridge (HTTP)", SelfTest::wokwiBridge);
        run("Controller end-to-end with built-in simulator", SelfTest::controllerEndToEnd);

        System.out.println();
        System.out.println(passed + " checks passed, " + failures.size() + " failed.");
        for (String f : failures) System.out.println("  FAIL " + f);
        System.exit(failures.isEmpty() ? 0 : 1);
    }

    // ------------------------------------------------------------------ tests

    static void messageParsing() {
        Message m = Message.parse("DIST:42");
        check("key", "DIST", m.key());
        check("value", "42", m.value());
        check("int", 42, m.intValue());
        check("no-value key", "PING", Message.parse("PING").key());
        check("trims whitespace and CR", "STATUS:READY", Message.parse("  STATUS:READY\r").toLine());
        check("value may contain colon", "A:B", Message.parse("ERR:A:B").value());
        check("blank is null", null, Message.parse("   "));
        check("lower-case key rejected", null, Message.parse("dist:4"));
        check("boot noise rejected", null, Message.parse("ÿþ garbage"));
        check("non-number intValue", null, Message.parse("DIST:NONE").intValue());
    }

    static void lineAssembly() {
        List<String> got = new ArrayList<>();
        LineAssembler a = new LineAssembler(got::add);
        feed(a, "DI");
        feed(a, "ST:4");
        feed(a, "2\r\nZONE:SAFE\n\nLIGHT:");
        check("two complete lines", List.of("DIST:42", "ZONE:SAFE"), got);
        feed(a, "GREEN\n");
        check("third line after more data", "LIGHT:GREEN", got.get(2));

        got.clear();
        feed(a, "X".repeat(LineAssembler.MAX_LINE + 10) + "\nOK\n");
        check("overlong line dropped, next line kept", List.of("OK"), got);
    }

    static void thresholds() {
        Commands.validateThresholds(50, 20);
        Commands.validateThresholds(300, 5);
        Commands.validateThresholds(25, 20);
        expectInvalid("danger too small", 50, 4);
        expectInvalid("warn too large", 301, 20);
        expectInvalid("gap too small", 24, 20);
        check("SET_WARN wire form", "SET_WARN:60", Commands.setWarn(60, 20).toLine());
        check("SET_MODE wire form", "SET_MODE:MANUAL", Commands.setMode(Commands.Mode.MANUAL).toLine());
    }

    static void deviceState() {
        DeviceState s = new DeviceState();
        check("DIST ok", true, s.apply(Message.parse("DIST:87")));
        check("distance", 87, s.distanceCm());
        check("DIST:NONE ok", true, s.apply(Message.parse("DIST:NONE")));
        check("distance cleared", null, s.distanceCm());
        check("bad DIST rejected", false, s.apply(Message.parse("DIST:abc")));
        check("ZONE", true, s.apply(Message.parse("ZONE:DANGER")));
        check("zone value", "DANGER", s.zone());
        check("bad LIGHT rejected", false, s.apply(Message.parse("LIGHT:PURPLE")));
        check("MODE", true, s.apply(Message.parse("MODE:MANUAL")));
        check("manual", true, s.isManual());
        check("WARN", true, s.apply(Message.parse("WARN:80")));
        check("warn value", 80, s.warnCm());
        check("unknown key", false, s.apply(Message.parse("FOO:1")));
    }

    static void virtualAuto() {
        List<String> out = new ArrayList<>();
        VirtualArduino b = new VirtualArduino(out::add);
        b.setSensorDistance(120);
        b.boot(0);
        check("boots with STATUS:READY", "STATUS:READY", out.get(0));
        runFor(b, 0, 400);
        checkContains("SAFE zone", out, "ZONE:SAFE");
        checkContains("green light", out, "LIGHT:GREEN");
        checkContains("distance reported", out, "DIST:120");

        out.clear();
        b.setSensorDistance(30);
        runFor(b, 400, 800);
        checkContains("CAUTION zone", out, "ZONE:CAUTION");
        checkContains("yellow light", out, "LIGHT:YELLOW");
        checkContains("buzzer on", out, "BUZZER:ON");

        out.clear();
        b.setSensorDistance(10);
        runFor(b, 800, 1200);
        checkContains("DANGER zone", out, "ZONE:DANGER");
        checkContains("red light", out, "LIGHT:RED");

        out.clear();
        b.handleLine("SET_MUTE:ON", 1200);
        checkContains("mute silences buzzer", out, "BUZZER:OFF");

        out.clear();
        b.setSensorDistance(-1);
        runFor(b, 1200, 1700);
        checkContains("no echo -> DIST:NONE", out, "DIST:NONE");
        checkContains("no echo -> light off", out, "LIGHT:OFF");
    }

    static void virtualManual() {
        List<String> out = new ArrayList<>();
        VirtualArduino b = new VirtualArduino(out::add);
        b.boot(0);
        out.clear();
        b.handleLine("SET_LIGHT:RED", 10);
        check("light refused in AUTO", List.of("ERR:NOT_MANUAL"), out);

        out.clear();
        b.handleLine("\u00ff\u00feSET_LIGHT:RED\r", 15);
        check("line noise ignored like the sketch", List.of("ERR:NOT_MANUAL"), out);

        out.clear();
        b.handleLine("SET_MODE:MANUAL", 20);
        b.handleLine("SET_LIGHT:RED", 30);
        b.handleLine("SET_BUZZER:ON", 40);
        check("manual sequence", List.of("MODE:MANUAL", "ACK:SET_MODE", "LIGHT:RED", "ACK:SET_LIGHT",
                "BUZZER:ON", "ACK:SET_BUZZER"), out);

        out.clear();
        b.handleLine("SET_LIGHT:BLUE", 50);
        b.handleLine("SET_WARN:3", 60);
        b.handleLine("SET_DANGER:abc", 70);
        b.handleLine("HELLO", 80);
        b.handleLine("SET_LIGHT:" + "X".repeat(30), 90);
        check("error codes", List.of("ERR:BAD_VALUE", "ERR:OUT_OF_RANGE", "ERR:BAD_VALUE",
                "ERR:UNKNOWN_CMD", "ERR:TOO_LONG"), out);

        out.clear();
        b.handleLine("SET_WARN:100", 100);
        b.handleLine("SET_DANGER:30", 110);
        check("thresholds", List.of("WARN:100", "ACK:SET_WARN", "DANGER:30", "ACK:SET_DANGER"), out);

        out.clear();
        b.handleLine("PING", 1234);
        check("pong carries uptime", List.of("PONG:1234"), out);
    }

    static void virtualWatchdog() {
        List<String> out = new ArrayList<>();
        VirtualArduino b = new VirtualArduino(out::add);
        b.boot(0);
        b.handleLine("SET_MODE:MANUAL", 0);
        out.clear();
        runFor(b, 0, 9_900);
        check("still manual before timeout", false, out.contains("MODE:AUTO"));
        b.handleLine("PING", 9_900);
        runFor(b, 9_900, 19_000);
        check("ping resets watchdog", false, out.contains("STATUS:HOST_TIMEOUT"));
        runFor(b, 19_000, 21_000);
        checkContains("timeout reported", out, "STATUS:HOST_TIMEOUT");
        checkContains("fell back to AUTO", out, "MODE:AUTO");
    }

    static void wokwiBridge() throws Exception {
        int port;
        try (ServerSocket free = new ServerSocket(0)) {
            port = free.getLocalPort();
        }
        List<String> lines = new CopyOnWriteArrayList<>();
        WokwiBridgeTransport t = new WokwiBridgeTransport(port);
        t.open(new Transport.Listener() {
            @Override
            public void onLine(String line) {
                lines.add(line);
            }

            @Override
            public void onDisconnected(String reason) {
                // unused
            }
        });
        java.net.http.HttpClient http = java.net.http.HttpClient.newHttpClient();
        String base = "http://127.0.0.1:" + port;
        String wokwi = "https://wokwi.com";
        try {
            java.net.http.HttpResponse<String> js = bridgeRequest(http, base + "/bridge.js", wokwi, "GET", null);
            check("script served", 200, js.statusCode());
            check("script has the port filled in", true, js.body().contains("'http://127.0.0.1:" + port + "'"));
            check("CORS allows wokwi.com", wokwi, js.headers().firstValue("Access-Control-Allow-Origin").orElse(""));

            check("other websites refused", 403,
                    bridgeRequest(http, base + "/tx", "https://evil.example", "GET", null).statusCode());
            check("project sub-domain allowed", true, WokwiBridgeTransport.isAllowedOrigin("https://www.wokwi.com"));
            check("look-alike domain refused", false, WokwiBridgeTransport.isAllowedOrigin("https://notwokwi.com"));
            check("plain http refused", false, WokwiBridgeTransport.isAllowedOrigin("http://wokwi.com"));

            java.net.http.HttpResponse<String> pre = bridgeRequest(http, base + "/rx", wokwi, "OPTIONS", null);
            check("preflight ok", 204, pre.statusCode());
            check("preflight allows local network", "true",
                    pre.headers().firstValue("Access-Control-Allow-Private-Network").orElse(""));

            check("rx accepted", 204,
                    bridgeRequest(http, base + "/rx", wokwi, "POST", "STATUS:READY\r\nDIST:55").statusCode());
            waitFor(() -> lines.size() >= 2, 2000);
            check("serial monitor lines delivered", List.of("STATUS:READY", "DIST:55"), lines);

            t.send("PING");
            t.send("SET_MODE:MANUAL");
            java.net.http.HttpResponse<String> tx = bridgeRequest(http, base + "/tx", wokwi, "GET", null);
            check("queued commands handed to the browser", "PING\nSET_MODE:MANUAL\n", tx.body());
            check("loader snippet", "fetch('http://127.0.0.1:" + port + "/bridge.js').then(r=>r.text()).then(eval)",
                    WokwiBridgeTransport.loaderSnippet(port));
        } finally {
            t.close();
        }
        check("closed", false, t.isOpen());
    }

    private static java.net.http.HttpResponse<String> bridgeRequest(java.net.http.HttpClient http, String url,
            String origin, String method, String body) throws Exception {
        java.net.http.HttpRequest.Builder b = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url))
                .timeout(java.time.Duration.ofSeconds(5))
                .header("Origin", origin)
                .method(method, body == null ? java.net.http.HttpRequest.BodyPublishers.noBody()
                        : java.net.http.HttpRequest.BodyPublishers.ofString(body));
        return http.send(b.build(), java.net.http.HttpResponse.BodyHandlers.ofString());
    }

    static void controllerEndToEnd() throws Exception {
        AtomicReference<ParkSenseController> ref = new AtomicReference<>();
        List<String> errors = new CopyOnWriteArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            ParkSenseController c = new ParkSenseController();
            c.addListener(new ParkSenseController.Listener() {
                public void onStatus(ParkSenseController.Status s, String d) { }

                public void onState(DeviceState s) { }

                public void onDistance(long t, Integer cm) { }

                public void onLog(ParkSenseController.Direction d, String text) {
                    if (d == ParkSenseController.Direction.ERROR) errors.add(text);
                }
            });
            SimulatorTransport sim = new SimulatorTransport();
            sim.setSensorDistance(100);
            c.connect(() -> sim);
            ref.set(c);
        });
        ParkSenseController c = ref.get();
        check("connects", true, waitFor(() -> onEdt(() -> c.status() == ParkSenseController.Status.CONNECTED), 4000));
        check("auto mode -> green", true, waitFor(() -> onEdt(() -> "GREEN".equals(c.state().light())), 3000));
        check("distance reaches GUI state", true,
                waitFor(() -> onEdt(() -> Integer.valueOf(100).equals(c.state().distanceCm())), 3000));

        SwingUtilities.invokeAndWait(() -> c.send(Commands.setMode(Commands.Mode.MANUAL)));
        check("mode change confirmed by device", true, waitFor(() -> onEdt(() -> c.state().isManual()), 3000));
        SwingUtilities.invokeAndWait(() -> c.send(Commands.setLight(Commands.Light.RED)));
        check("light change confirmed by device", true, waitFor(() -> onEdt(() -> "RED".equals(c.state().light())), 3000));
        check("heartbeat measured round-trip", true, waitFor(() -> onEdt(() -> c.rttMs() >= 0), 4000));

        SwingUtilities.invokeAndWait(() -> c.sendRaw("set_light:purple"));
        check("device error surfaces in log", true,
                waitFor(() -> errors.stream().anyMatch(e -> e.contains("BAD_VALUE")), 3000));

        SwingUtilities.invokeAndWait(c::disconnect);
        check("disconnects", ParkSenseController.Status.DISCONNECTED, onEdtValue(c::status));
        SwingUtilities.invokeAndWait(c::shutdown);
    }

    // ---------------------------------------------------------------- helpers

    private static void feed(LineAssembler a, String s) {
        byte[] b = s.getBytes(StandardCharsets.US_ASCII);
        a.feed(b, 0, b.length);
    }

    private static void runFor(VirtualArduino b, long from, long to) {
        for (long t = from; t <= to; t += 20) b.tick(t);
    }

    private static void expectInvalid(String name, int warn, int danger) {
        try {
            Commands.validateThresholds(warn, danger);
            fail(name + ": expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            passed++;
        }
    }

    private static boolean waitFor(BooleanSupplier cond, long timeoutMs) throws InterruptedException {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            if (cond.getAsBoolean()) return true;
            Thread.sleep(25);
        }
        return cond.getAsBoolean();
    }

    private static boolean onEdt(BooleanSupplier s) {
        return onEdtValue(s::getAsBoolean);
    }

    private static <T> T onEdtValue(java.util.function.Supplier<T> s) {
        AtomicReference<T> r = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> r.set(s.get()));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return r.get();
    }

    private static void checkContains(String name, List<String> list, String item) {
        if (list.contains(item)) passed++;
        else fail(name + ": expected " + item + " in " + list);
    }

    private static void check(String name, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (ok) passed++;
        else fail(name + ": expected <" + expected + "> but was <" + actual + ">");
    }

    private static String current = "";

    private static void fail(String msg) {
        failures.add(current + " > " + msg);
    }

    interface TestBody {
        void run() throws Exception;
    }

    private static void run(String name, TestBody body) {
        current = name;
        int before = failures.size();
        try {
            body.run();
        } catch (Throwable t) {
            fail("threw " + t);
        }
        System.out.println((failures.size() == before ? "  ok    " : "  FAIL  ") + name);
    }
}
