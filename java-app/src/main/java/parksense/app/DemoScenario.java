package parksense.app;

import parksense.protocol.Commands;
import parksense.protocol.Commands.Light;
import parksense.protocol.Commands.Mode;
import parksense.protocol.Message;

import javax.swing.Timer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** Demo button: walks through every command (MANUAL lights + buzzer, then AUTO). */
public final class DemoScenario {

    private static final int STEP_MS = 900;

    private final ParkSenseController controller;
    private final IntConsumer obstacle;   // null unless the built-in simulator is used
    private final Runnable onFinished;
    private final List<Runnable> steps = new ArrayList<>();
    private Timer timer;
    private int index;

    public DemoScenario(ParkSenseController controller, IntConsumer obstacle, Runnable onFinished) {
        this.controller = controller;
        this.obstacle = obstacle;
        this.onFinished = onFinished;
        build();
    }

    // each step runs STEP_MS after the previous one
    private void build() {
        cmd(Commands.setMode(Mode.MANUAL));
        cmd(Commands.setLight(Light.RED));
        cmd(Commands.setLight(Light.YELLOW));
        cmd(Commands.setLight(Light.GREEN));
        cmd(Commands.setBuzzer(true));
        cmd(Commands.setBuzzer(false));
        cmd(Commands.setLight(Light.OFF));
        cmd(Commands.setMode(Mode.AUTO));
        if (obstacle != null) {
            // simulator only: move the fake obstacle closer and back to show the AUTO zones
            int[] path = {150, 120, 90, 70, 55, 45, 35, 28, 22, 17, 12, 9, 12, 25, 45, 80, 150};
            for (int cm : path) steps.add(() -> obstacle.accept(cm));
        }
    }

    private void cmd(Message m) {
        steps.add(() -> controller.send(m));
    }

    public void start() {
        stop();
        index = 0;
        timer = new Timer(STEP_MS, e -> {
            if (index >= steps.size() || !controller.isConnected()) {
                stop();
                return;
            }
            steps.get(index++).run();
        });
        timer.setInitialDelay(0);
        timer.start();
    }

    public boolean isRunning() {
        return timer != null && timer.isRunning();
    }

    public void stop() {
        if (timer != null) {
            timer.stop();
            timer = null;
            onFinished.run();
        }
    }
}
