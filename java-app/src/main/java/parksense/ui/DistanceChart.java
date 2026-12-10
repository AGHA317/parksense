package parksense.ui;

import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.util.ArrayDeque;
import java.util.Deque;

/** Last 30 s of DIST readings with the zones shaded. Gaps = no echo. Drawn by hand in paintComponent(). */
final class DistanceChart extends JComponent {

    private static final long serialVersionUID = 1L;

    static final long WINDOW_MS = 30_000;

    private static final class Sample {
        final long t;
        final Integer cm;

        Sample(long t, Integer cm) {
            this.t = t;
            this.cm = cm;
        }
    }

    private final Deque<Sample> samples = new ArrayDeque<>();
    private int warnCm = 50;
    private int dangerCm = 20;

    DistanceChart() {
        setPreferredSize(new Dimension(520, 190));
        getAccessibleContext().setAccessibleName("Distance over the last 30 seconds");
    }

    void add(long t, Integer cm) {
        samples.addLast(new Sample(t, cm));
        while (!samples.isEmpty() && samples.peekFirst().t < t - WINDOW_MS) samples.removeFirst();
        repaint();
    }

    void clear() {
        samples.clear();
        repaint();
    }

    void setThresholds(int warnCm, int dangerCm) {
        this.warnCm = warnCm;
        this.dangerCm = dangerCm;
        repaint();
    }


    /** JComponent has none by default (screen readers). */
    @Override
    public AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleJComponent() {
                private static final long serialVersionUID = 1L;

                @Override
                public AccessibleRole getAccessibleRole() {
                    return AccessibleRole.PANEL;
                }
            };
        }
        return accessibleContext;
    }
    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setFont(Theme.SMALL);
        FontMetrics fm = g.getFontMetrics();

        int left = 54, right = 10, top = 8, bottom = 22;
        int w = getWidth() - left - right;
        int h = getHeight() - top - bottom;
        if (w < 20 || h < 20) {
            g.dispose();
            return;
        }

        int max = Math.max(150, warnCm + 50);
        for (Sample s : samples) {
            if (s.cm != null) max = Math.max(max, s.cm + 20);
        }
        max = Math.min(((max + 49) / 50) * 50, 400);

        // zones
        g.setColor(withAlpha(Theme.DANGER, 28));
        int yDanger = yFor(dangerCm, max, top, h);
        g.fillRect(left, yDanger, w, top + h - yDanger);
        g.setColor(withAlpha(Theme.CAUTION, 30));
        int yWarn = yFor(warnCm, max, top, h);
        g.fillRect(left, yWarn, w, yDanger - yWarn);

        // grid + labels
        int step = max <= 200 ? 50 : 100;
        for (int v = 0; v <= max; v += step) {
            int y = yFor(v, max, top, h);
            g.setColor(Theme.CARD_BORDER);
            g.drawLine(left, y, left + w, y);
            g.setColor(Theme.MUTED);
            String label = v + " cm";
            g.drawString(label, left - 6 - fm.stringWidth(label), y + fm.getAscent() / 2 - 1);
        }
        g.setColor(Theme.MUTED);
        g.drawString("-30 s", left, top + h + 16);
        String now = "now";
        g.drawString(now, left + w - fm.stringWidth(now), top + h + 16);

        // data, broken where there was no echo
        long tEnd = samples.isEmpty() ? System.currentTimeMillis() : samples.peekLast().t;
        Path2D.Float path = new Path2D.Float();
        boolean penDown = false;
        for (Sample s : samples) {
            if (s.cm == null) {
                penDown = false;
                continue;
            }
            float x = left + w - (float) (tEnd - s.t) / WINDOW_MS * w;
            float y = yFor(Math.min(s.cm, max), max, top, h);
            if (penDown) path.lineTo(x, y);
            else path.moveTo(x, y);
            penDown = true;
        }
        g.setColor(Theme.INFO);
        g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(path);

        if (samples.isEmpty()) {
            g.setColor(Theme.MUTED);
            String msg = "Waiting for DIST messages...";
            g.drawString(msg, left + (w - fm.stringWidth(msg)) / 2, top + h / 2);
        }
        g.dispose();
    }

    private static int yFor(int cm, int max, int top, int h) {
        return top + h - Math.round((float) cm / max * h);
    }

    private static Color withAlpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), a);
    }
}
