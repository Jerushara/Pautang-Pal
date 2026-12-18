package utangpal;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;

/** A card with rounded corners (children are clipped to the curve), a thin border and an optional colored left edge. */
public class RoundedPanel extends JPanel {
    private final int arc;
    private Color accent;
    private final Color edge = new Color(0xCFE8D9);

    public RoundedPanel(LayoutManager lm, Color fill, int arc) {
        super(lm);
        this.arc = arc;
        setOpaque(false);
        setBackground(fill);
    }

    public RoundedPanel accent(Color c) { accent = c; return this; }

    private Shape shape(double inset) {
        return new RoundRectangle2D.Double(inset, inset, getWidth() - 2 * inset - 1 + 1, getHeight() - 2 * inset - 1 + 1, arc, arc);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(getBackground());
        g2.fill(shape(0));
        if (accent != null) {
            g2.clip(shape(0));
            g2.setColor(accent);
            g2.fillRect(0, 0, 7, getHeight());
        }
        g2.dispose();
    }

    @Override
    protected void paintChildren(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.clip(shape(0));
        super.paintChildren(g2);
        g2.dispose();
    }

    @Override
    public void paint(Graphics g) {
        super.paint(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(edge);
        g2.draw(new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1, arc, arc));
        g2.dispose();
    }
}
