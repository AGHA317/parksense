package parksense;

import parksense.app.ParkSenseController;
import parksense.ui.MainFrame;
import parksense.ui.MainFrame.Source;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * ParkSense entry point: builds the controller + window and optionally connects right away.
 * Options: --wokwi [port], --sim, --port COMx
 *
 * @author Abdulmalik Agha
 */
public final class App {

    private App() {
    }

    public static void main(String[] args) {
        // Swing must be created on the event thread (EDT)
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
                // keep default L&F
            }
            ParkSenseController controller = new ParkSenseController();
            MainFrame frame = new MainFrame(controller);
            frame.setVisible(true);

            if (args.length > 0) {
                switch (args[0]) {
                    case "--sim":
                        frame.connectTo(Source.BUILT_IN, null);
                        break;
                    case "--wokwi":
                        frame.connectTo(Source.WOKWI_WEB, args.length > 1 ? args[1] : null);
                        break;
                    case "--port":
                        if (args.length > 1) frame.connectTo(Source.USB, args[1]);
                        break;
                    default:
                        System.err.println("Unknown option " + args[0] + " (use --wokwi [port], --sim or --port COMx)");
                }
            }
        });
    }
}
