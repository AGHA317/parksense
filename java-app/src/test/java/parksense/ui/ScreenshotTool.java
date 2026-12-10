package parksense.ui;

import parksense.app.ParkSenseController;
import parksense.protocol.Commands;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.concurrent.atomic.AtomicReference;

/** Regenerates docs/screenshots from the GUI + built-in simulator. Arg: output dir. */
public final class ScreenshotTool {

    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : "screenshots");
        dir.mkdirs();
        AtomicReference<MainFrame> ref = new AtomicReference<>();
        AtomicReference<ParkSenseController> ctl = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
                // default look and feel
            }
            ParkSenseController c = new ParkSenseController();
            MainFrame f = new MainFrame(c);
            f.setSize(1240, 820);
            f.setVisible(true);
            ref.set(f);
            ctl.set(c);
        });
        MainFrame f = ref.get();
        ParkSenseController c = ctl.get();

        shot(f, new File(dir, "gui-disconnected.png"));

        on(() -> {
            f.setSimulatedDistance(190);
            f.connectTo(MainFrame.Source.BUILT_IN, null);
        });
        Thread.sleep(2500);
        // car approaching
        for (int cm = 190; cm >= 70; cm -= 4) {
            int d = cm;
            on(() -> f.setSimulatedDistance(d));
            Thread.sleep(120);
        }
        Thread.sleep(800);
        shot(f, new File(dir, "gui-auto-safe.png"));

        for (int cm = 70; cm >= 34; cm -= 2) {
            int d = cm;
            on(() -> f.setSimulatedDistance(d));
            Thread.sleep(120);
        }
        Thread.sleep(800);
        shot(f, new File(dir, "gui-auto-caution.png"));

        for (int cm = 34; cm >= 11; cm -= 1) {
            int d = cm;
            on(() -> f.setSimulatedDistance(d));
            Thread.sleep(110);
        }
        Thread.sleep(1000);
        shot(f, new File(dir, "gui-auto-danger.png"));

        on(() -> {
            c.send(Commands.setMode(Commands.Mode.MANUAL));
            c.send(Commands.setLight(Commands.Light.YELLOW));
            c.send(Commands.setBuzzer(true));
            c.sendRaw("SET_LIGHT:BLUE");
        });
        Thread.sleep(1500);
        shot(f, new File(dir, "gui-manual.png"));

        on(() -> {
            c.shutdown();
            f.dispose();
        });
        System.out.println("Screenshots written to " + dir.getAbsolutePath());
        System.exit(0);
    }

    private static void on(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
    }

    private static void shot(MainFrame f, File out) throws Exception {
        AtomicReference<BufferedImage> img = new AtomicReference<>();
        on(() -> {
            Container cp = f.getContentPane();
            BufferedImage b = new BufferedImage(cp.getWidth(), cp.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = b.createGraphics();
            cp.paint(g);
            g.dispose();
            img.set(b);
        });
        ImageIO.write(img.get(), "png", out);
        System.out.println("  saved " + out.getName());
    }
}
