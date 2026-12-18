package utangpal;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.border.EmptyBorder;

public class Dashboard extends JPanel {

    final JLabel[] v = new JLabel[5];
    final DataPage overdue, dueSoon;

    public Dashboard(String who) {
        super(new BorderLayout(0, 16));
        setBorder(new EmptyBorder(28, 32, 12, 32));
        setBackground(Theme.BG);

        JLabel h = new JLabel("Welcome, " + who);
        h.setFont(Theme.sans(Font.BOLD, 30f));
        h.setForeground(Theme.INK);
        h.setAlignmentX(0f);
        JLabel sub = new JLabel("JPCS-OCC Lending Ledger  \u00B7  "
                + LocalDate.now().format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)));
        sub.setFont(Theme.sans(Font.PLAIN, 14f));
        sub.setForeground(Theme.MUTED);
        sub.setAlignmentX(0f);
        JPanel title = new JPanel();
        title.setLayout(new BoxLayout(title, BoxLayout.Y_AXIS));
        title.setOpaque(false);
        title.add(h);
        title.add(Box.createVerticalStrut(2));
        title.add(sub);

        JPanel grid = new JPanel(new GridLayout(1, 3, 16, 0));
        grid.setOpaque(false);
        JPanel mid = new JPanel(new GridLayout(2, 1, 0, 16));
        mid.setOpaque(false);
        JPanel right = new JPanel(new GridLayout(2, 1, 0, 16));
        right.setOpaque(false);

        grid.add(stat(0, "Total Fund", StatIcon.Kind.BARS, Theme.INDIGO, 40f, true));
        mid.add(stat(1, "Available Fund", StatIcon.Kind.WALLET, Theme.INDIGO, 28f, false));
        mid.add(stat(2, "Outstanding", StatIcon.Kind.ARROW, Theme.INDIGO, 28f, false));
        right.add(stat(3, "Overdue", StatIcon.Kind.ALERT, Theme.RED, 28f, false));
        right.add(stat(4, "Total Collected", StatIcon.Kind.CHECK, Theme.INDIGO, 28f, false));
        grid.add(mid);
        grid.add(right);
        JPanel top = new JPanel(new BorderLayout(0, 18));
        top.setOpaque(false);
        top.add(title, BorderLayout.NORTH);
        top.add(grid, BorderLayout.CENTER);

        overdue = new DataPage("Overdue loans", new String[]{"ID", "Borrower", "Balance", "Due", "Status"},
                () -> Dao.rows("SELECT id,full_name,balance,due_date,status FROM v_loans WHERE status='OVERDUE' ORDER BY due_date")).tight();
        final int days = (int) Config.num("remind.days", 3);
        dueSoon = new DataPage("Due soon (within " + days + " days)", new String[]{"ID", "Borrower", "Balance", "Due", "Days Left"},
                () -> Dao.dueSoon(days)).tight();
        JPanel lists = new JPanel(new GridLayout(2, 1, 0, 16));
        lists.setOpaque(false);
        lists.add(dueSoon);
        lists.add(overdue);
        add(top, BorderLayout.NORTH);
        add(lists, BorderLayout.CENTER);
        refresh();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setPaint(new GradientPaint(0, 0, Theme.BG, getWidth(), getHeight(), new Color(0xE8F5EE)));
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.dispose();
    }

    /**
     * One stat card. big = the large Total Fund card (number sits at the
     * bottom).
     */
    private RoundedPanel stat(int i, String label, StatIcon.Kind kind, Color iconColor, float size, boolean big) {
        Color gradientEnd = i == 3 ? new Color(0xFEF2F2) : new Color(0xECFDF5);
        RoundedPanel p = new GradientCard(gradientEnd);
        p.setBorder(big ? new EmptyBorder(22, 24, 24, 24) : new EmptyBorder(14, 20, 14, 20));
        JLabel l = new JLabel(label.toUpperCase());
        l.setForeground(Theme.MUTED);
        l.setFont(Theme.tracked(Theme.sans(Font.BOLD, big ? 12f : 11f), 0.06f));
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(l, BorderLayout.WEST);
        head.add(new JLabel(new StatIcon(kind, iconColor)), BorderLayout.EAST);
        v[i] = new FitLabel(size);
        v[i].setText("-");
        v[i].setForeground(Theme.INK);
        if (big) {
            v[i].setVerticalAlignment(SwingConstants.BOTTOM);
        }
        p.add(head, BorderLayout.NORTH);
        p.add(v[i], BorderLayout.CENTER);
        return p;
    }

    private static class GradientCard extends RoundedPanel {

        private final Color gradientEnd;

        GradientCard(Color gradientEnd) {
            super(new BorderLayout(0, 8), Theme.CARD, 18);
            this.gradientEnd = gradientEnd;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setPaint(new GradientPaint(0, 0, Theme.CARD, getWidth(), getHeight(), gradientEnd));
            g2.fill(new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 18, 18));
            g2.dispose();
        }
    }

    /**
     * Bold number that shrinks automatically if the amount is too wide for the
     * card.
     */
    static class FitLabel extends JLabel {

        private final float max;

        FitLabel(float max) {
            this.max = max;
            setFont(Theme.sans(Font.BOLD, max));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Font f = Theme.sans(Font.BOLD, max);
            int w = getWidth(), tw = getFontMetrics(f).stringWidth(getText());
            if (w > 0 && tw > w) {
                f = Theme.sans(Font.BOLD, Math.max(14f, max * w / tw));
            }
            if (!f.equals(getFont())) {
                setFont(f);
            }
            super.paintComponent(g);
        }
    }

    public void refresh() {
        Object[] s = Dao.stats();   // total fund, lent, collected, outstanding, overdue, event expenses
        double fund = ((Number) s[0]).doubleValue(), lent = ((Number) s[1]).doubleValue(), coll = ((Number) s[2]).doubleValue();
        double eventExpenses = ((Number) s[5]).doubleValue();
        v[0].setText(Theme.peso(fund));
        v[1].setText(Theme.peso(fund - lent + coll - eventExpenses));
        v[2].setText(Theme.peso(s[3]));
        v[3].setText(Theme.peso(s[4]));
        v[4].setText(Theme.peso(coll));
        dueSoon.refresh();
        overdue.refresh();
    }

    /**
     * Filled circle with a white drawn glyph (no image files needed).
     */
    static class StatIcon implements Icon {

        enum Kind {
            BARS, WALLET, ARROW, ALERT, CHECK
        }
        private final Kind k;
        private final Color color;

        StatIcon(Kind k, Color color) {
            this.k = k;
            this.color = color;
        }

        public int getIconWidth() {
            return 30;
        }

        public int getIconHeight() {
            return 30;
        }

        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g2.translate(x, y);
            g2.setColor(color);
            g2.fillOval(0, 0, 30, 30);
            g2.setColor(Color.WHITE);
            g2.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            switch (k) {
                case BARS -> {
                    g2.fill(new RoundRectangle2D.Double(8.5, 16, 3.5, 5, 1.5, 1.5));
                    g2.fill(new RoundRectangle2D.Double(13.25, 12, 3.5, 9, 1.5, 1.5));
                    g2.fill(new RoundRectangle2D.Double(18, 8, 3.5, 13, 1.5, 1.5));
                }
                case WALLET -> {
                    g2.draw(new RoundRectangle2D.Double(8, 10, 14, 11, 3, 3));
                    g2.fill(new Ellipse2D.Double(17.2, 14.2, 2.6, 2.6));
                }
                case ARROW -> {
                    g2.draw(new Line2D.Double(10, 20, 20, 10));
                    g2.draw(new Line2D.Double(12.5, 10, 20, 10));
                    g2.draw(new Line2D.Double(20, 10, 20, 17.5));
                }
                case ALERT -> {
                    g2.draw(new Line2D.Double(15, 8.5, 15, 16.5));
                    g2.fill(new Ellipse2D.Double(13.6, 19.2, 2.8, 2.8));
                }
                case CHECK -> {
                    Path2D.Double p = new Path2D.Double();
                    p.moveTo(9.5, 15.5);
                    p.lineTo(13.5, 19.5);
                    p.lineTo(20.5, 11);
                    g2.draw(p);
                }
            }
            g2.dispose();
        }
    }
}
