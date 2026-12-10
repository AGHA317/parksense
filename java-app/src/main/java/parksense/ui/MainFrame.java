package parksense.ui;

import parksense.app.DemoScenario;
import parksense.app.ParkSenseController;
import parksense.app.ParkSenseController.Direction;
import parksense.app.ParkSenseController.Status;
import parksense.protocol.Commands;
import parksense.protocol.Commands.Light;
import parksense.protocol.Commands.Mode;
import parksense.protocol.DeviceState;
import parksense.transport.SerialPortTransport;
import parksense.transport.SimulatorTransport;
import parksense.transport.WokwiBridgeTransport;
import parksense.transport.Transport;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.JToggleButton;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Supplier;

/**
 * Main window. Layout: connection bar on top, live view (distance, light, chart) on the left,
 * controls on the right, log at the bottom. It never talks to the Arduino directly: buttons
 * call the controller, and the screen is redrawn from DeviceState in onState().
 */
public final class MainFrame extends JFrame implements ParkSenseController.Listener {

    private static final long serialVersionUID = 1L;

    /** Where the Arduino is - one entry per item in the connection dropdown. */
    public enum Source {
        WOKWI_WEB("Wokwi website (wokwi.com)"),
        USB("USB serial port"),
        BUILT_IN("Built-in simulator");

        private final String label;

        Source(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private static final int MAX_LOG_LINES = 600;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private final ParkSenseController controller;

    // Connection bar
    private final JComboBox<Source> sourceBox = new JComboBox<>(Source.values());
    private final JComboBox<SerialPortTransport.PortInfo> portBox = new JComboBox<>();
    private final JButton refreshButton = new JButton("Refresh");
    private final JTextField bridgePortField = new JTextField(Integer.toString(WokwiBridgeTransport.DEFAULT_PORT), 5);
    private final JButton copyBridgeButton = new JButton("Copy bridge code");
    private final JPanel sourceCards = new JPanel(new CardLayout());
    private final JButton connectButton = new JButton("Connect");
    private final JButton disconnectButton = new JButton("Disconnect");
    private final JCheckBox autoReconnect = new JCheckBox("Auto-reconnect", true);
    private final JLabel statusPill = new JLabel("DISCONNECTED", SwingConstants.CENTER);
    private final JLabel statusDetail = new JLabel("Choose where the Arduino is, then press Connect.");

    // Live view
    private final JLabel distanceLabel = new JLabel("--", SwingConstants.LEFT);
    private final JLabel zoneLabel = new JLabel("NO DATA", SwingConstants.CENTER);
    private final JLabel modeLabel = new JLabel("Mode: -");
    private final JLabel thresholdLabel = new JLabel(" ");
    private final TrafficLightView trafficLight = new TrafficLightView();
    private final DistanceChart chart = new DistanceChart();

    // Controls
    private final JToggleButton autoButton = new JToggleButton("AUTO");
    private final JToggleButton manualButton = new JToggleButton("MANUAL");
    private final JButton redButton = lightButton("Red", Light.RED);
    private final JButton yellowButton = lightButton("Yellow", Light.YELLOW);
    private final JButton greenButton = lightButton("Green", Light.GREEN);
    private final JButton offButton = lightButton("Off", Light.OFF);
    private final JToggleButton buzzerButton = new JToggleButton("Buzzer ON / OFF");
    private final JCheckBox muteBox = new JCheckBox("Mute buzzer in AUTO mode");
    private final JSpinner warnSpinner = new JSpinner(new SpinnerNumberModel(50, 10, Commands.MAX_WARN_CM, 5));
    private final JSpinner dangerSpinner = new JSpinner(new SpinnerNumberModel(20, Commands.MIN_DANGER_CM, 295, 5));
    private final JButton applyThresholds = new JButton("Apply");
    private final JLabel thresholdError = new JLabel(" ");
    private final JLabel manualHint = new JLabel("Switch to MANUAL to control the light and buzzer.");
    private final JButton demoButton = new JButton("Run demo scenario");

    // Built-in simulator
    private final JPanel simCard = new JPanel(new BorderLayout(8, 4));
    private final JSlider simSlider = new JSlider(0, 250, 120);
    private final JCheckBox simNoEcho = new JCheckBox("No echo");
    private final JLabel simValue = new JLabel("120 cm");
    private SimulatorTransport simulator;

    // Log
    private final JTextPane logPane = new JTextPane();
    private final JTextField commandField = new JTextField();
    private final JLabel statsLabel = new JLabel(" ");

    private DemoScenario demo;
    private int lastDeviceWarn = -1;
    private int lastDeviceDanger = -1;   // only reset the spinners when the board's value changes

    public MainFrame(ParkSenseController controller) {
        super("ParkSense - Java Swing + Arduino parking assistant");
        this.controller = controller;
        controller.addListener(this);

        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                controller.shutdown();
                dispose();
                System.exit(0);
            }
        });

        JPanel root = new JPanel(new BorderLayout(0, 0));
        root.setBackground(Theme.BG);
        root.add(buildHeader(), BorderLayout.NORTH);

        JPanel body = new JPanel(new GridBagLayout());
        body.setBackground(Theme.BG);
        body.setBorder(BorderFactory.createEmptyBorder(10, 12, 6, 12));
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.BOTH;
        c.insets = new Insets(0, 0, 10, 10);
        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 0.62;
        c.weighty = 0;      // log gets the spare height
        body.add(buildLivePanel(), c);
        c.gridx = 1;
        c.weightx = 0.38;
        c.insets = new Insets(0, 0, 10, 0);
        body.add(buildControlsPanel(), c);
        c.gridx = 0;
        c.gridy = 1;
        c.gridwidth = 2;
        c.weighty = 1;
        c.insets = new Insets(0, 0, 0, 0);
        body.add(buildLogPanel(), c);
        root.add(body, BorderLayout.CENTER);

        statsLabel.setFont(Theme.SMALL);
        statsLabel.setForeground(Theme.MUTED);
        statsLabel.setBorder(BorderFactory.createEmptyBorder(4, 14, 6, 14));
        root.add(statsLabel, BorderLayout.SOUTH);

        setContentPane(root);
        setMinimumSize(new Dimension(1060, 720));
        setSize(1200, 800);
        setLocationRelativeTo(null);

        new Timer(500, e -> updateStats()).start();
        refreshPorts();
        onSourceChanged();
        updateEnabled();
    }

    // ---------------------------------------------------------------- layout

    private JComponent buildHeader() {
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(Theme.HEADER);
        header.setBorder(BorderFactory.createEmptyBorder(10, 14, 10, 14));

        JLabel title = new JLabel("ParkSense");
        title.setFont(Theme.BASE.deriveFont(java.awt.Font.BOLD, 20f));
        title.setForeground(Theme.HEADER_TEXT);
        JLabel subtitle = new JLabel("  Ultrasonic parking assistant  |  Java Swing <-> Arduino over serial");
        subtitle.setFont(Theme.SMALL);
        subtitle.setForeground(new Color(0xAEB6C4));
        JPanel titles = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        titles.setOpaque(false);
        titles.add(title);
        titles.add(subtitle);
        header.add(titles, BorderLayout.NORTH);

        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        bar.setOpaque(false);
        bar.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        bar.add(whiteLabel("Arduino:"));
        bar.add(sourceBox);

        JPanel usb = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        usb.setOpaque(false);
        usb.add(whiteLabel("Port"));
        portBox.setPrototypeDisplayValue(null);
        portBox.setPreferredSize(new Dimension(230, portBox.getPreferredSize().height));
        usb.add(portBox);
        usb.add(refreshButton);
        JPanel web = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        web.setOpaque(false);
        web.add(whiteLabel("Bridge port"));
        web.add(bridgePortField);
        copyBridgeButton.setToolTipText("Copies a one-line script. Paste it into the browser console"
                + " of the wokwi.com tab (F12 > Console) to link the simulation to this app.");
        web.add(copyBridgeButton);
        JPanel sim = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        sim.setOpaque(false);
        sim.add(whiteLabel("Virtual Arduino inside this app (for testing without a board)"));
        sourceCards.setOpaque(false);
        sourceCards.add(web, Source.WOKWI_WEB.name());
        sourceCards.add(usb, Source.USB.name());
        sourceCards.add(sim, Source.BUILT_IN.name());
        bar.add(sourceCards);

        bar.add(connectButton);
        bar.add(disconnectButton);
        autoReconnect.setOpaque(false);
        autoReconnect.setForeground(Theme.HEADER_TEXT);
        bar.add(autoReconnect);

        statusPill.setOpaque(true);
        statusPill.setFont(Theme.BOLD.deriveFont(11f));
        statusPill.setForeground(Color.WHITE);
        statusPill.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        bar.add(Box.createHorizontalStrut(6));
        bar.add(statusPill);
        header.add(bar, BorderLayout.CENTER);

        statusDetail.setFont(Theme.SMALL);
        statusDetail.setForeground(new Color(0xC9D0DB));
        statusDetail.setBorder(BorderFactory.createEmptyBorder(6, 2, 0, 0));
        header.add(statusDetail, BorderLayout.SOUTH);

        sourceBox.addActionListener(e -> onSourceChanged());
        refreshButton.addActionListener(e -> refreshPorts());
        copyBridgeButton.addActionListener(e -> copyBridgeCode());
        connectButton.addActionListener(e -> connect());
        disconnectButton.addActionListener(e -> {
            stopDemo();
            controller.disconnect();
        });
        autoReconnect.addActionListener(e -> controller.setAutoReconnect(autoReconnect.isSelected()));
        setStatusPill(Status.DISCONNECTED);
        return header;
    }

    private JComponent buildLivePanel() {
        JPanel live = new JPanel(new BorderLayout(14, 8));
        Theme.card(live, "Live");

        JPanel readout = new JPanel();
        readout.setOpaque(false);
        readout.setLayout(new BoxLayout(readout, BoxLayout.Y_AXIS));
        JLabel caption = new JLabel("Distance to obstacle");
        caption.setFont(Theme.BASE);
        caption.setForeground(Theme.MUTED);
        distanceLabel.setFont(Theme.DISTANCE);
        distanceLabel.setForeground(Theme.TEXT);
        zoneLabel.setOpaque(true);
        zoneLabel.setFont(Theme.BOLD.deriveFont(15f));
        zoneLabel.setForeground(Color.WHITE);
        zoneLabel.setBorder(BorderFactory.createEmptyBorder(6, 14, 6, 14));
        zoneLabel.setBackground(Theme.NONE);
        modeLabel.setFont(Theme.BOLD);
        modeLabel.setForeground(Theme.TEXT);
        thresholdLabel.setFont(Theme.SMALL);
        thresholdLabel.setForeground(Theme.MUTED);
        for (JComponent j : new JComponent[]{caption, distanceLabel, zoneLabel, modeLabel, thresholdLabel}) {
            j.setAlignmentX(LEFT_ALIGNMENT);
        }
        readout.add(caption);
        readout.add(distanceLabel);
        readout.add(Box.createVerticalStrut(4));
        readout.add(zoneLabel);
        readout.add(Box.createVerticalStrut(12));
        readout.add(modeLabel);
        readout.add(Box.createVerticalStrut(2));
        readout.add(thresholdLabel);

        JPanel top = new JPanel(new BorderLayout(18, 0));
        top.setOpaque(false);
        trafficLight.setOpaque(false);
        top.add(trafficLight, BorderLayout.WEST);
        top.add(readout, BorderLayout.CENTER);

        JPanel chartBox = new JPanel(new BorderLayout(0, 4));
        chartBox.setOpaque(false);
        JLabel chartTitle = new JLabel("Distance, last 30 s  (amber = caution zone, red = danger zone)");
        chartTitle.setFont(Theme.SMALL);
        chartTitle.setForeground(Theme.MUTED);
        chartBox.add(chartTitle, BorderLayout.NORTH);
        chartBox.add(chart, BorderLayout.CENTER);

        JPanel split = new JPanel(new GridLayout(1, 2, 16, 0));
        split.setOpaque(false);
        split.add(top);
        split.add(chartBox);
        live.add(split, BorderLayout.CENTER);
        return live;
    }

    private JComponent buildControlsPanel() {
        JPanel controls = new JPanel(new GridBagLayout());
        Theme.card(controls, "Controls");
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.NORTHWEST;
        c.insets = new Insets(0, 0, 4, 0);

        controls.add(sectionLabel("Mode"), c);
        ButtonGroup modeGroup = new ButtonGroup();
        modeGroup.add(autoButton);
        modeGroup.add(manualButton);
        JPanel modeRow = new JPanel(new GridLayout(1, 2, 6, 0));
        modeRow.setOpaque(false);
        modeRow.add(autoButton);
        modeRow.add(manualButton);
        autoButton.setToolTipText("Sensor drives the light and buzzer (SET_MODE:AUTO)");
        manualButton.setToolTipText("You drive the light and buzzer from this window (SET_MODE:MANUAL)");
        autoButton.addActionListener(e -> controller.send(Commands.setMode(Mode.AUTO)));
        manualButton.addActionListener(e -> controller.send(Commands.setMode(Mode.MANUAL)));
        c.gridy++;
        controls.add(modeRow, c);

        c.gridy++;
        c.insets = new Insets(10, 0, 4, 0);
        controls.add(sectionLabel("Manual light"), c);
        JPanel lights = new JPanel(new GridLayout(1, 4, 6, 0));
        lights.setOpaque(false);
        lights.add(redButton);
        lights.add(yellowButton);
        lights.add(greenButton);
        lights.add(offButton);
        c.gridy++;
        c.insets = new Insets(0, 0, 4, 0);
        controls.add(lights, c);
        buzzerButton.setToolTipText("SET_BUZZER:ON / SET_BUZZER:OFF");
        buzzerButton.addActionListener(e -> controller.send(Commands.setBuzzer(buzzerButton.isSelected())));
        c.gridy++;
        controls.add(buzzerButton, c);
        manualHint.setFont(Theme.SMALL);
        manualHint.setForeground(Theme.MUTED);
        c.gridy++;
        controls.add(manualHint, c);

        c.gridy++;
        c.insets = new Insets(10, 0, 4, 0);
        controls.add(sectionLabel("Auto mode"), c);
        muteBox.setOpaque(false);
        muteBox.setToolTipText("SET_MUTE:ON / SET_MUTE:OFF - lights keep working");
        muteBox.addActionListener(e -> controller.send(Commands.setMute(muteBox.isSelected())));
        c.gridy++;
        c.insets = new Insets(0, 0, 4, 0);
        controls.add(muteBox, c);

        JPanel th = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        th.setOpaque(false);
        th.add(new JLabel("Caution below"));
        th.add(warnSpinner);
        th.add(new JLabel("cm, danger below"));
        th.add(dangerSpinner);
        th.add(new JLabel("cm"));
        th.add(applyThresholds);
        applyThresholds.addActionListener(e -> applyThresholds());
        c.gridy++;
        controls.add(th, c);
        thresholdError.setFont(Theme.SMALL);
        thresholdError.setForeground(Theme.DANGER);
        c.gridy++;
        controls.add(thresholdError, c);

        c.gridy++;
        c.insets = new Insets(6, 0, 4, 0);
        controls.add(sectionLabel("Demo"), c);
        demoButton.setToolTipText("Predefined scenario that uses every command (about 15 s)");
        demoButton.addActionListener(e -> toggleDemo());
        c.gridy++;
        c.insets = new Insets(0, 0, 4, 0);
        controls.add(demoButton, c);

        // slider = obstacle for the built-in sim
        simCard.setOpaque(false);
        JLabel simTitle = sectionLabel("Built-in simulator: obstacle distance");
        simSlider.setOpaque(false);
        simSlider.setMajorTickSpacing(50);
        simSlider.setPaintTicks(true);
        simSlider.setPaintLabels(true);
        simSlider.addChangeListener(e -> pushSimulatorDistance());
        simNoEcho.setOpaque(false);
        simNoEcho.addActionListener(e -> pushSimulatorDistance());
        simValue.setFont(Theme.BOLD);
        JPanel simEast = new JPanel(new GridLayout(2, 1));
        simEast.setOpaque(false);
        simEast.add(simValue);
        simEast.add(simNoEcho);
        simCard.add(simTitle, BorderLayout.NORTH);
        simCard.add(simSlider, BorderLayout.CENTER);
        simCard.add(simEast, BorderLayout.EAST);
        c.gridy++;
        c.insets = new Insets(10, 0, 0, 0);
        controls.add(simCard, c);

        c.gridy++;
        c.weighty = 1;
        controls.add(Box.createVerticalGlue(), c);
        return controls;
    }

    private JComponent buildLogPanel() {
        JPanel log = new JPanel(new BorderLayout(0, 6));
        Theme.card(log, "Serial log  (DIST and PING/PONG are hidden: they update the chart and the status bar)");
        logPane.setEditable(false);
        logPane.setFont(Theme.MONO);
        JScrollPane scroll = new JScrollPane(logPane);
        scroll.setPreferredSize(new Dimension(400, 150));
        log.add(scroll, BorderLayout.CENTER);

        JPanel input = new JPanel(new BorderLayout(6, 0));
        input.setOpaque(false);
        JLabel prompt = new JLabel("Send raw command:");
        prompt.setFont(Theme.SMALL);
        commandField.setFont(Theme.MONO);
        commandField.setToolTipText("e.g. SET_MODE:MANUAL, SET_LIGHT:RED, GET_STATE, PING");
        commandField.addActionListener(e -> sendRaw());
        JButton send = new JButton("Send");
        send.addActionListener(e -> sendRaw());
        JButton clear = new JButton("Clear");
        clear.addActionListener(e -> logPane.setText(""));
        JButton save = new JButton("Save log...");
        save.addActionListener(e -> saveLog());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.setOpaque(false);
        buttons.add(send);
        buttons.add(clear);
        buttons.add(save);
        input.add(prompt, BorderLayout.WEST);
        input.add(commandField, BorderLayout.CENTER);
        input.add(buttons, BorderLayout.EAST);
        log.add(input, BorderLayout.SOUTH);
        return log;
    }

    // ---------------------------------------------------------------- actions

    private void onSourceChanged() {
        Source s = (Source) sourceBox.getSelectedItem();
        ((CardLayout) sourceCards.getLayout()).show(sourceCards, s.name());
        simCard.setVisible(s == Source.BUILT_IN);
    }

    private void refreshPorts() {
        portBox.removeAllItems();
        try {
            List<SerialPortTransport.PortInfo> ports = SerialPortTransport.listPorts();
            for (SerialPortTransport.PortInfo p : ports) portBox.addItem(p);
            if (ports.isEmpty()) statusDetail.setText("No serial ports found. Plug in the Arduino and press Refresh.");
        } catch (Throwable t) {
            // jSerialComm native lib can fail to load, other sources still work
            statusDetail.setText("Serial ports unavailable: " + t.getMessage());
        }
    }

    // builds the right Transport for the chosen source and hands it to the controller
    private void connect() {
        stopDemo();
        Source s = (Source) sourceBox.getSelectedItem();
        Supplier<Transport> factory;
        switch (s) {
            case USB: {
                SerialPortTransport.PortInfo p = (SerialPortTransport.PortInfo) portBox.getSelectedItem();
                String name = p == null ? "" : p.name;
                factory = () -> new SerialPortTransport(name);
                break;
            }
            case WOKWI_WEB: {
                int port = bridgePort();
                if (port < 0) return;
                factory = () -> new WokwiBridgeTransport(port);
                onLog(Direction.INFO, "Bridge waiting on 127.0.0.1:" + port + ". On wokwi.com start the simulation,"
                        + " press F12 > Console, paste the bridge code (button 'Copy bridge code') and press Enter.");
                break;
            }
            default:
                factory = () -> {
                    simulator = new SimulatorTransport();
                    simulator.setSensorDistance(simDistance());
                    return simulator;
                };
        }
        chart.clear();
        lastDeviceWarn = -1;
        lastDeviceDanger = -1;
        controller.connect(factory);
    }

    /** Used by App args and the screenshot tool. */
    public void connectTo(Source source, String target) {
        sourceBox.setSelectedItem(source);
        if (source == Source.WOKWI_WEB && target != null) {
            bridgePortField.setText(target);
        } else if (source == Source.USB && target != null) {
            for (int i = 0; i < portBox.getItemCount(); i++) {
                if (portBox.getItemAt(i).name.equalsIgnoreCase(target)) portBox.setSelectedIndex(i);
            }
        }
        connect();
    }

    private int bridgePort() {
        try {
            int port = Integer.parseInt(bridgePortField.getText().trim());
            if (port >= 1 && port <= 65535) return port;
        } catch (NumberFormatException ignored) {
        }
        onLog(Direction.ERROR, "Bridge port must be a number between 1 and 65535, e.g. "
                + WokwiBridgeTransport.DEFAULT_PORT + ".");
        return -1;
    }

    private void copyBridgeCode() {
        int port = bridgePort();
        if (port < 0) return;
        String code = WokwiBridgeTransport.loaderSnippet(port);
        java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new java.awt.datatransfer.StringSelection(code), null);
        onLog(Direction.INFO, "Copied: " + code);
        onLog(Direction.INFO, "Paste it into the console of the wokwi.com tab (F12 > Console). If Chrome asks"
                + " to allow pasting, type 'allow pasting' first; if it asks about local network access, choose Allow.");
    }

    public void setSimulatedDistance(int cm) {
        simNoEcho.setSelected(false);
        simSlider.setValue(Math.max(0, Math.min(250, cm)));
    }

    private int simDistance() {
        return simNoEcho.isSelected() ? -1 : simSlider.getValue();
    }

    private void pushSimulatorDistance() {
        simValue.setText(simNoEcho.isSelected() ? "no echo" : simSlider.getValue() + " cm");
        simSlider.setEnabled(!simNoEcho.isSelected());
        if (simulator != null) simulator.setSensorDistance(simDistance());
    }

    // "Apply" button: check locally first, then send SET_WARN / SET_DANGER
    private void applyThresholds() {
        int warn = (Integer) warnSpinner.getValue();
        int danger = (Integer) dangerSpinner.getValue();
        DeviceState st = controller.state();
        try {
            Commands.validateThresholds(warn, danger);
        } catch (IllegalArgumentException ex) {
            thresholdError.setText(ex.getMessage());
            return;
        }
        thresholdError.setText(" ");
        // send in an order where the in-between pair is valid too
        if (warn >= st.warnCm()) {
            if (warn != st.warnCm()) controller.send(Commands.setWarn(warn, st.dangerCm()));
            if (danger != st.dangerCm()) controller.send(Commands.setDanger(danger, warn));
        } else {
            if (danger != st.dangerCm()) controller.send(Commands.setDanger(danger, st.warnCm()));
            controller.send(Commands.setWarn(warn, danger));
        }
    }

    private void toggleDemo() {
        if (demo != null && demo.isRunning()) {
            stopDemo();
            return;
        }
        boolean sim = simulator != null && sourceBox.getSelectedItem() == Source.BUILT_IN;
        demo = new DemoScenario(controller, sim ? this::setSimulatedDistance : null,
                () -> demoButton.setText("Run demo scenario"));
        demoButton.setText("Stop demo");
        onLog(Direction.INFO, "Demo scenario started" + (sim
                ? " (virtual car will approach the sensor)."
                : ". In the AUTO part, move your hand / the Wokwi distance slider towards the sensor."));
        demo.start();
    }

    private void stopDemo() {
        if (demo != null) demo.stop();
    }

    private void sendRaw() {
        controller.sendRaw(commandField.getText());
        commandField.setText("");
    }

    private void saveLog() {
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new java.io.File("parksense-log.txt"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            Files.write(fc.getSelectedFile().toPath(), logPane.getText().getBytes(StandardCharsets.UTF_8));
            onLog(Direction.INFO, "Log saved to " + fc.getSelectedFile());
        } catch (IOException ex) {
            onLog(Direction.ERROR, "Could not save log: " + ex.getMessage());
        }
    }

    // ------------------------------------------------------- controller events

    @Override
    public void onStatus(Status status, String detail) {
        setStatusPill(status);
        statusDetail.setText(detail);
        if (status == Status.DISCONNECTED || status == Status.RECONNECTING) {
            if (status == Status.DISCONNECTED) simulator = null;
            stopDemo();
        }
        updateEnabled();
    }

    /** Redraws everything from the latest board state. */
    @Override
    public void onState(DeviceState s) {
        Integer d = s.distanceCm();
        distanceLabel.setText(d == null ? "--" : d + " cm");
        zoneLabel.setText(zoneText(s.zone()));
        zoneLabel.setBackground(Theme.zoneColor(s.zone()));
        modeLabel.setText("Mode: " + s.mode() + (s.muted() ? "   (buzzer muted)" : ""));
        thresholdLabel.setText("Caution < " + s.warnCm() + " cm,  danger < " + s.dangerCm() + " cm");
        trafficLight.setState(s.light(), s.buzzerOn());
        chart.setThresholds(s.warnCm(), s.dangerCm());

        autoButton.setSelected("AUTO".equals(s.mode()));
        manualButton.setSelected(s.isManual());
        buzzerButton.setSelected(s.buzzerOn());
        muteBox.setSelected(s.muted());
        highlightLight(s.light());
        if (s.warnCm() != lastDeviceWarn) {
            lastDeviceWarn = s.warnCm();
            warnSpinner.setValue(s.warnCm());
        }
        if (s.dangerCm() != lastDeviceDanger) {
            lastDeviceDanger = s.dangerCm();
            dangerSpinner.setValue(s.dangerCm());
        }
        updateEnabled();
    }

    @Override
    public void onDistance(long timeMs, Integer cm) {
        chart.add(timeMs, cm);
    }

    @Override
    public void onLog(Direction direction, String text) {
        String prefix;
        Color color;
        switch (direction) {
            case IN:
                prefix = "<- ";
                color = new Color(0x1F6F43);
                break;
            case OUT:
                prefix = "-> ";
                color = Theme.INFO;
                break;
            case ERROR:
                prefix = "!! ";
                color = Theme.DANGER;
                break;
            default:
                prefix = "   ";
                color = Theme.MUTED;
        }
        StyledDocument doc = logPane.getStyledDocument();
        SimpleAttributeSet attrs = new SimpleAttributeSet();
        StyleConstants.setForeground(attrs, color);
        try {
            doc.insertString(doc.getLength(), LocalTime.now().format(CLOCK) + "  " + prefix + text + "\n", attrs);
            Element rootEl = doc.getDefaultRootElement();
            int extra = rootEl.getElementCount() - MAX_LOG_LINES;
            if (extra > 0) doc.remove(0, rootEl.getElement(extra - 1).getEndOffset());   // keep the last 600 lines
        } catch (BadLocationException ignored) {
            // can't happen
        }
        logPane.setCaretPosition(doc.getLength());
    }

    // ---------------------------------------------------------------- helpers

    // light/buzzer buttons only work in MANUAL, everything else only when connected
    private void updateEnabled() {
        boolean connected = controller.isConnected();
        Status st = controller.status();
        boolean busy = st == Status.CONNECTING || st == Status.RECONNECTING;
        boolean manual = connected && controller.state().isManual();

        sourceBox.setEnabled(!connected && !busy);
        portBox.setEnabled(!connected && !busy);
        refreshButton.setEnabled(!connected && !busy);
        connectButton.setEnabled(!connected && !busy);
        disconnectButton.setEnabled(connected || busy);

        autoButton.setEnabled(connected);
        manualButton.setEnabled(connected);
        for (JComponent j : new JComponent[]{redButton, yellowButton, greenButton, offButton, buzzerButton}) {
            j.setEnabled(manual);
        }
        manualHint.setVisible(connected && !manual);
        muteBox.setEnabled(connected);
        warnSpinner.setEnabled(connected);
        dangerSpinner.setEnabled(connected);
        applyThresholds.setEnabled(connected);
        demoButton.setEnabled(connected);
        commandField.setEnabled(connected);
    }

    private void highlightLight(String light) {
        Object[][] map = {{redButton, "RED"}, {yellowButton, "YELLOW"}, {greenButton, "GREEN"}, {offButton, "OFF"}};
        for (Object[] m : map) {
            JButton b = (JButton) m[0];
            boolean on = m[1].equals(light);
            b.setFont(on ? Theme.BOLD : Theme.BASE);
            b.setBorder(on
                    ? BorderFactory.createLineBorder(Theme.lightColor(light), 2)
                    : BorderFactory.createLineBorder(Theme.CARD_BORDER, 1));
        }
    }

    private JButton lightButton(String text, Light light) {
        JButton b = new JButton(text);
        b.setToolTipText("SET_LIGHT:" + light.name());
        b.setPreferredSize(new Dimension(70, 32));
        b.setBorder(BorderFactory.createLineBorder(Theme.CARD_BORDER, 1));
        b.addActionListener(e -> controller.send(Commands.setLight(light)));
        return b;
    }

    private void setStatusPill(Status s) {
        Color c;
        switch (s) {
            case CONNECTED:
                c = Theme.SAFE;
                break;
            case CONNECTING:
            case RECONNECTING:
                c = Theme.INFO;
                break;
            case NO_DATA:
                c = Theme.CAUTION;
                break;
            default:
                c = new Color(0x5B6475);
        }
        statusPill.setBackground(c);
        statusPill.setText(s.name().replace('_', ' '));
    }

    private void updateStats() {
        DeviceState s = controller.state();
        long up = s.uptimeMs();
        String uptime = up < 0 ? "-" : String.format("%02d:%02d:%02d", up / 3_600_000, (up / 60_000) % 60, (up / 1000) % 60);
        long rtt = controller.rttMs();
        statsLabel.setText(String.format(
                "Received %d  |  Sent %d  |  Errors %d  |  Round-trip %s  |  Arduino uptime %s  |  Last status: %s%s",
                controller.rxCount(), controller.txCount(), controller.errCount(),
                rtt < 0 ? "-" : rtt + " ms", uptime,
                s.lastStatus().isEmpty() ? "-" : s.lastStatus(),
                s.lastError().isEmpty() ? "" : "  |  Last error: " + s.lastError()));
    }

    private static String zoneText(String zone) {
        switch (zone) {
            case "SAFE":
                return "SAFE - keep going";
            case "CAUTION":
                return "CAUTION - slow down";
            case "DANGER":
                return "DANGER - STOP";
            default:
                return "NO READING";
        }
    }

    private static JLabel sectionLabel(String text) {
        JLabel l = new JLabel(text.toUpperCase());
        l.setFont(Theme.SECTION);
        l.setForeground(Theme.MUTED);
        return l;
    }

    private static JLabel whiteLabel(String text) {
        JLabel l = new JLabel(text);
        l.setForeground(Theme.HEADER_TEXT);
        return l;
    }
}
