package parksense.ui;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.border.Border;
import java.awt.Color;
import java.awt.Font;

/** Colours and fonts shared by the whole window, so they are changed in one place. */
final class Theme {

    static final Color BG = new Color(0xEEF0F3);
    static final Color CARD = Color.WHITE;
    static final Color CARD_BORDER = new Color(0xD9DDE3);
    static final Color HEADER = new Color(0x1C2333);
    static final Color HEADER_TEXT = new Color(0xF2F4F7);
    static final Color TEXT = new Color(0x1C2333);
    static final Color MUTED = new Color(0x667085);

    static final Color SAFE = new Color(0x1F9D55);
    static final Color CAUTION = new Color(0xE3A008);
    static final Color DANGER = new Color(0xD92D20);
    static final Color NONE = new Color(0x98A2B3);
    static final Color INFO = new Color(0x2E5AAC);

    static final Font BASE = new Font(Font.SANS_SERIF, Font.PLAIN, 13);
    static final Font SMALL = BASE.deriveFont(11.5f);
    static final Font BOLD = BASE.deriveFont(Font.BOLD);
    static final Font SECTION = BASE.deriveFont(Font.BOLD, 12f);
    static final Font DISTANCE = new Font(Font.SANS_SERIF, Font.BOLD, 64);
    static final Font MONO = new Font(Font.MONOSPACED, Font.PLAIN, 12);

    private Theme() {
    }

    static Color zoneColor(String zone) {
        switch (zone) {
            case "SAFE":
                return SAFE;
            case "CAUTION":
                return CAUTION;
            case "DANGER":
                return DANGER;
            default:
                return NONE;
        }
    }

    static Color lightColor(String light) {
        switch (light) {
            case "GREEN":
                return SAFE;
            case "YELLOW":
                return CAUTION;
            case "RED":
                return DANGER;
            default:
                return NONE;
        }
    }

    static void card(JComponent c, String title) {
        Border line = BorderFactory.createLineBorder(CARD_BORDER);
        Border pad = BorderFactory.createEmptyBorder(10, 12, 12, 12);
        if (title != null) {
            javax.swing.border.TitledBorder tb = BorderFactory.createTitledBorder(
                    BorderFactory.createEmptyBorder(), title.toUpperCase());
            tb.setTitleFont(SECTION);
            tb.setTitleColor(MUTED);
            c.setBorder(BorderFactory.createCompoundBorder(line, BorderFactory.createCompoundBorder(pad, tb)));
        } else {
            c.setBorder(BorderFactory.createCompoundBorder(line, pad));
        }
        c.setBackground(CARD);
        c.setOpaque(true);
    }
}
