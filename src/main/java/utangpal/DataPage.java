package utangpal;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.*;
import java.awt.*;
import java.util.List;
import java.util.function.Supplier;

/** A titled table page with action buttons, fed by a data supplier */
public class DataPage extends JPanel {
    static final Color STRIPE = new Color(0xF6FBF8), SEL = new Color(0xD1FAE5), HEAD = new Color(0xECFDF5);

    final DefaultTableModel m;
    final JTable t;
    final Supplier<List<Object[]>> src;
    public Runnable onSelect;
    boolean busy;

    public DataPage(String title, String[] cols, Supplier<List<Object[]>> src, JButton... actions) {
        super(new BorderLayout(0, 12));
        this.src = src;
        setBorder(new EmptyBorder(20, 24, 20, 24));
        setBackground(Theme.BG);

        JLabel h = new JLabel(title);
        h.setFont(Theme.serif(Font.BOLD, 22f));
        h.setForeground(Theme.NAVY);
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bar.setOpaque(false);
        for (JButton b : actions) bar.add(b);
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(h, BorderLayout.WEST);
        top.add(bar, BorderLayout.EAST);

        m = new DefaultTableModel(cols, 0) { public boolean isCellEditable(int r, int c) { return false; } };
        t = new JTable(m) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (getRowCount() == 0) {              // empty state
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    g2.setColor(new Color(0x9CA3AF));
                    g2.setFont(getFont().deriveFont(Font.ITALIC, 14f));
                    String s = "No records yet";
                    g2.drawString(s, (getWidth() - g2.getFontMetrics().stringWidth(s)) / 2, Math.max(40, getHeight() / 4));
                    g2.dispose();
                }
            }
        };
        t.setRowHeight(38);
        t.setAutoCreateRowSorter(true);
        t.setShowGrid(false);
        t.setIntercellSpacing(new Dimension(0, 0));
        t.setFillsViewportHeight(true);
        t.setSelectionBackground(SEL);
        t.setSelectionForeground(Theme.NAVY);

        JTableHeader th = t.getTableHeader();
        th.setReorderingAllowed(false);
        th.setPreferredSize(new Dimension(0, 42));
        final TableCellRenderer base = th.getDefaultRenderer();
        th.setDefaultRenderer((tb, v, sel, foc, r, c) -> {
            Component comp = base.getTableCellRendererComponent(tb, v, sel, foc, r, c);
            if (comp instanceof JComponent) {
                JComponent jc = (JComponent) comp;
                jc.setOpaque(true);
                jc.setBackground(HEAD);
                jc.setForeground(Theme.NAVY);
                jc.setFont(jc.getFont().deriveFont(Font.BOLD, 13f));
                jc.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(0, 0, 2, 0, Theme.INDIGO), new EmptyBorder(0, 12, 0, 12)));
                if (jc instanceof JLabel) ((JLabel) jc).setHorizontalAlignment(SwingConstants.LEFT);
            }
            return comp;
        });

        t.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            public Component getTableCellRendererComponent(JTable tb, Object v, boolean sel, boolean foc, int r, int c) {
                Component comp = super.getTableCellRendererComponent(tb, v, sel, foc, r, c);
                setBorder(new EmptyBorder(0, 12, 0, 12));
                setHorizontalAlignment(SwingConstants.LEFT);
                if (v instanceof java.math.BigDecimal) setText(String.format("%,.2f", (java.math.BigDecimal) v));          // 1,500.00
                else if (v instanceof java.sql.Timestamp) setText(v.toString().replaceAll("\\.\\d+$", "").substring(0, 16)); // 2026-12-06 20:04
                String s = String.valueOf(v);
                // lingin sa Status: green = ACTIVE, gray = PAID, red = OVERDUE
                Color dot = "ACTIVE".equals(s) ? Theme.GREEN : "PAID".equals(s) ? Color.GRAY : "OVERDUE".equals(s) ? Theme.RED : null;
                setIcon(dot == null ? null : new Dot(dot));
                setIconTextGap(8);
                if (sel) {
                    comp.setBackground(SEL);
                    comp.setForeground(Theme.NAVY);
                } else {
                    comp.setBackground(r % 2 == 0 ? Color.WHITE : STRIPE);
                    comp.setForeground("OVERDUE".equals(s) ? Theme.RED : "PAID".equals(s) ? Color.GRAY
                            : "PENDING".equals(s) ? Theme.AMBER : Theme.INK);
                }
                return comp;
            }
        });
        t.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !busy && onSelect != null) onSelect.run();
        });

        JScrollPane sp = new JScrollPane(t);
        sp.setBorder(null);
        sp.getViewport().setBackground(Color.WHITE);
        RoundedPanel card = new RoundedPanel(new BorderLayout(), Color.WHITE, 22);
        card.add(sp, BorderLayout.CENTER);

        add(top, BorderLayout.NORTH);
        add(card, BorderLayout.CENTER);
        refresh();
    }

    /** Gamay nga lingin nga icon */
    static class Dot implements Icon {
        private final Color color;
        Dot(Color color) { this.color = color; }
        public int getIconWidth() { return 10; }
        public int getIconHeight() { return 10; }
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            g2.fillOval(x, y, 10, 10);
            g2.dispose();
        }
    }

    public void refresh() {
        int sel = selectedId();
        busy = true;
        try {
            m.setRowCount(0);
            for (Object[] r : src.get()) m.addRow(r);
            if (sel >= 0) for (int i = 0; i < m.getRowCount(); i++)
                if (((Number) m.getValueAt(i, 0)).intValue() == sel) {
                    int v = t.convertRowIndexToView(i);
                    t.setRowSelectionInterval(v, v);
                    break;
                }
        } finally { busy = false; }
    }

    public int selectedId() {
        int r = t.getSelectedRow();
        return r < 0 ? -1 : ((Number) m.getValueAt(t.convertRowIndexToModel(r), 0)).intValue();
    }
}
