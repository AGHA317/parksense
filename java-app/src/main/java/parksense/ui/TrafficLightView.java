package parksense.ui;

import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;

/** Traffic light + buzzer icon, as last reported by the Arduino. */
final class TrafficLightView extends JComponent {

    private static final long serialVersionUID = 1L;

    private String light = "OFF";
    private boolean buzzer;

    TrafficLightView() {
        setPreferredSize(new Dimension(110, 290));
        getAccessibleContext().setAccessibleName("Traffic light");
    }

    void setState(String light, boolean buzzer) {
        if (light.equals(this.light) && buzzer == this.buzzer) return;
        this.light = light;
        this.buzzer = buzzer;
        getAccessibleContext().setAccessibleDescription("Light " + light + ", buzzer " + (buzzer ? "on" : "off"));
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

        int lamp = Math.min(getWidth() - 40, (getHeight() - 70) / 3 - 10);
        lamp = Math.max(lamp, 24);
        int housingW = lamp + 28;
        int housingH = lamp * 3 + 10 * 2 + 28;
        int x = (getWidth() - housingW) / 2;
        int y = 4;

        g.setColor(Theme.HEADER);
        g.fill(new RoundRectangle2D.Float(x, y, housingW, housingH, 22, 22));

        String[] names = {"RED", "YELLOW", "GREEN"};
        Color[] colors = {Theme.DANGER, Theme.CAUTION, Theme.SAFE};
        for (int i = 0; i < 3; i++) {
            float cx = x + 14;
            float cy = y + 14 + i * (lamp + 10);
            boolean on = names[i].equals(light);
            Ellipse2D.Float circle = new Ellipse2D.Float(cx, cy, lamp, lamp);
            if (on) {
                g.setPaint(new RadialGradientPaint(cx + lamp / 2f, cy + lamp / 2f, lamp / 2f,
                        new float[]{0f, 1f}, new Color[]{colors[i].brighter(), colors[i]}));
            } else {
                g.setColor(dim(colors[i]));
            }
            g.fill(circle);
            g.setColor(new Color(0, 0, 0, 60));
            g.setStroke(new BasicStroke(2f));
            g.draw(circle);
        }

        // buzzer icon
        int by = y + housingH + 14;
        int bx = getWidth() / 2;
        g.setColor(buzzer ? Theme.DANGER : Theme.NONE);
        g.fillRoundRect(bx - 18, by, 14, 22, 4, 4);
        int[] px = {bx - 4, bx + 10, bx + 10, bx - 4};
        int[] py = {by, by - 8, by + 30, by + 22};
        g.fillPolygon(px, py, 4);
        if (buzzer) {
            g.setStroke(new BasicStroke(2f));
            g.drawArc(bx + 8, by + 1, 12, 20, -60, 120);
            g.drawArc(bx + 10, by - 5, 20, 32, -60, 120);
        }
        g.setFont(Theme.SMALL);
        g.setColor(Theme.MUTED);
        String label = buzzer ? "Buzzer ON" : "Buzzer off";
        int w = g.getFontMetrics().stringWidth(label);
        g.drawString(label, bx - w / 2, by + 46);
        g.dispose();
    }

    private static Color dim(Color c) {
        return new Color(
                (c.getRed() + 2 * 0x2A) / 3,
                (c.getGreen() + 2 * 0x30) / 3,
                (c.getBlue() + 2 * 0x40) / 3);
    }
}
