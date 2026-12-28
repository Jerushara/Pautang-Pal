package utangpal;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.SwingConstants;

/** Sidebar button with a drawn vector icon, a hover effect and a highlighted "active" state. */
public class NavButton extends JButton {
    public enum Kind { DASHBOARD, PEOPLE, FUNDS, PAYMENT, PERCENT, BELL, LOG, CHECK }

    private boolean active, hover;

    public NavButton(String text, Kind kind) {
        super(text);
        setIcon(new Glyph(kind, this));
        setIconTextGap(12);
        setForeground(Color.WHITE);
        setHorizontalAlignment(SwingConstants.LEFT);
        setFont(Theme.sans(Font.BOLD, 14f));
        setMargin(new Insets(0, 12, 0, 8));
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setOpaque(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        setPreferredSize(new Dimension(180, 44));
        addMouseListener(new MouseAdapter() {
            public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
            public void mouseExited(MouseEvent e) { hover = false; repaint(); }
        });
    }

    public void setActive(boolean a) { active = a; repaint(); }
    public boolean isActive() { return active; }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        if (active || hover) {
            g2.setColor(new Color(255, 255, 255, active ? 52 : 24));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
        }
        if (active) {                       // thin bar sa wala
            g2.setColor(new Color(0x6EE7B7));
            g2.fillRoundRect(0, 9, 4, getHeight() - 18, 4, 4);
        }
        g2.dispose();
        super.paintComponent(g);
    }

    /** The icons are drawn with Java2D, so no image files or extra libraries are needed. */
    private static class Glyph implements Icon {
        final Kind k;
        final NavButton b;
        Glyph(Kind k, NavButton b) { this.k = k; this.b = b; }
        public int getIconWidth() { return 22; }
        public int getIconHeight() { return 22; }

        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g2.translate(x + 1, y + 1);
            g2.setColor(b.active || b.hover ? Color.WHITE : new Color(0x86EFC0));
            g2.setStroke(new BasicStroke(1.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            switch (k) {
                case DASHBOARD:
                    g2.fill(new RoundRectangle2D.Double(0, 0, 8, 8, 3, 3));
                    g2.fill(new RoundRectangle2D.Double(11, 0, 8, 8, 3, 3));
                    g2.fill(new RoundRectangle2D.Double(0, 11, 8, 8, 3, 3));
                    g2.fill(new RoundRectangle2D.Double(11, 11, 8, 8, 3, 3));
                    break;
                case PEOPLE:
                    g2.fill(new Ellipse2D.Double(6.5, 1, 7, 7));
                    g2.fill(new Arc2D.Double(2, 11, 16, 16, 0, 180, Arc2D.CHORD));
                    break;
                case FUNDS:
                    g2.draw(new Ellipse2D.Double(1, 1, 17, 17));
                    g2.setFont(g2.getFont().deriveFont(Font.BOLD, 12f));
                    FontMetrics fm = g2.getFontMetrics();
                    g2.drawString("₱", 9.5f - fm.stringWidth("₱") / 2f, 9.5f + (fm.getAscent() - fm.getDescent()) / 2f);
                    break;
                case PAYMENT:
                    g2.draw(new RoundRectangle2D.Double(1, 3, 17, 13, 4, 4));
                    g2.fill(new Rectangle2D.Double(1, 6.5, 17, 3));
                    g2.fill(new RoundRectangle2D.Double(4, 12, 5, 2, 1, 1));
                    break;
                case PERCENT:
                    g2.draw(new Line2D.Double(15, 3, 4, 16));
                    g2.draw(new Ellipse2D.Double(2, 2, 5.5, 5.5));
                    g2.draw(new Ellipse2D.Double(11.5, 11.5, 5.5, 5.5));
                    break;
                case BELL:
                    g2.fill(new Arc2D.Double(3, 1.5, 13, 13, 0, 180, Arc2D.CHORD));
                    g2.fill(new Rectangle2D.Double(3, 8, 13, 6));
                    g2.fill(new RoundRectangle2D.Double(1, 13, 17, 2.6, 2, 2));
                    g2.fill(new Arc2D.Double(7, 14, 5, 5, 180, 180, Arc2D.CHORD));
                    break;
                case CHECK:
                    g2.draw(new Ellipse2D.Double(1, 1, 17, 17));
                    g2.draw(new Line2D.Double(5.5, 10, 8.5, 13));
                    g2.draw(new Line2D.Double(8.5, 13, 13.5, 6.5));
                    break;
                case LOG:
                    g2.draw(new RoundRectangle2D.Double(2, 1, 15, 17, 4, 4));
                    for (int row = 6; row <= 14; row += 4) g2.draw(new Line2D.Double(6, row, 13, row));
                    break;
            }
            g2.dispose();
        }
    }
}
