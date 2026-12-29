package utangpal;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.RowFilter;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingConstants;
import javax.swing.border.Border;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;

/** A table card (header strip + record count + action buttons) fed by a data supplier. */
public class DataPage extends JPanel {
    static final Color SEL = new Color(0xECFDF5);
    static final Map<String, Color> PILLS = new HashMap<>();
    static {
        Color on = new Color(0x047857), off = new Color(0x6B7280), bad = new Color(0xDC2626), warn = new Color(0xB45309);
        PILLS.put("ACTIVE", on);
        PILLS.put("SENT", on);
        PILLS.put("SUCCESS", on);
        PILLS.put("YES", on);
        PILLS.put("PARTIAL", warn);
        PILLS.put("PAID", off);
        PILLS.put("OVERDUE", bad);
        PILLS.put("FAILED", bad);
        PILLS.put("PENDING", warn);
        PILLS.put("APPROVED", on);
        PILLS.put("REJECTED", bad);
        PILLS.put("NO", warn);
    }

    final DefaultTableModel m;
    final JTable t;
    final Supplier<List<Object[]>> src;
    final JLabel count = new JLabel();
    final JTextField search = new JTextField();
    private final JPanel find = new JPanel(new BorderLayout(8, 0));
    public Runnable onSelect;
    boolean busy;

    public DataPage(String title, String[] cols, Supplier<List<Object[]>> src, JButton... actions) {
        super(new BorderLayout(0, 14));
        this.src = src;
        setBorder(new EmptyBorder(22, 32, 22, 32));
        setBackground(Theme.BG);

        // ---- strip header: title (left), record count + buttons (right) ----
        JLabel h = new JLabel(title);
        h.setFont(Theme.sans(Font.BOLD, 16f));
        h.setForeground(Theme.INK);
        count.setFont(Theme.sans(Font.PLAIN, 13f));
        count.setForeground(Theme.MUTED);
        count.setBorder(new EmptyBorder(0, 0, 0, 8));
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bar.setOpaque(false);
        bar.add(count);
        for (JButton b : actions) bar.add(b);
        JPanel strip = new JPanel(new BorderLayout(12, 0));
        strip.setBackground(Theme.STRIP);
        strip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.LINE), new EmptyBorder(12, 20, 12, 16)));
        strip.add(h, BorderLayout.WEST);
        strip.add(bar, BorderLayout.EAST);

        // ---- table ----
        m = new DefaultTableModel(cols, 0) { public boolean isCellEditable(int r, int c) { return false; } };
        t = new JTable(m) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (getRowCount() == 0) {              // empty state
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    g2.setColor(Theme.MUTED);
                    g2.setFont(Theme.sans(Font.ITALIC, 14f));
                    String s = m.getRowCount() == 0 ? "No records yet" : "No matching records";
                    g2.drawString(s, (getWidth() - g2.getFontMetrics().stringWidth(s)) / 2, Math.max(40, getHeight() / 4));
                    g2.dispose();
                }
            }
        };
        t.setFont(Theme.sans(Font.PLAIN, 14f));
        t.setRowHeight(46);
        t.setAutoCreateRowSorter(true);
        // Without this, amounts sort as text: 1,000 before 200 before 50.
        java.text.Collator text = java.text.Collator.getInstance();
        for (int i = 0; i < cols.length; i++) ((TableRowSorter<?>) t.getRowSorter()).setComparator(i, (a, b) ->
                a instanceof Number x && b instanceof Number y ? Double.compare(x.doubleValue(), y.doubleValue()) : text.compare(a.toString(), b.toString()));
        t.setShowGrid(false);
        t.setIntercellSpacing(new Dimension(0, 0));
        t.setFillsViewportHeight(true);
        t.setSelectionBackground(SEL);
        t.setSelectionForeground(Theme.INK);

        // Keep the key in the model for row actions, but hide it from the table.
        if (cols.length > 0 && "ID".equalsIgnoreCase(cols[0])) {
            t.removeColumn(t.getColumnModel().getColumn(0));
        }

        JTableHeader th = t.getTableHeader();
        th.setReorderingAllowed(false);
        th.setOpaque(true);
        th.setBackground(Color.WHITE);
        th.setPreferredSize(new Dimension(0, 44));
        th.setDefaultRenderer((tb, v, sel, foc, r, c) -> {
            String s = String.valueOf(v).toUpperCase();
            RowSorter<?> rs = tb.getRowSorter();
            if (rs != null && !rs.getSortKeys().isEmpty()) {
                RowSorter.SortKey k = rs.getSortKeys().get(0);
                if (k.getColumn() == tb.convertColumnIndexToModel(c) && k.getSortOrder() != SortOrder.UNSORTED)
                    s += k.getSortOrder() == SortOrder.ASCENDING ? "  \u25B2" : "  \u25BC";
            }
            JLabel l = new JLabel(s);
            l.setOpaque(true);
            l.setBackground(Color.WHITE);
            l.setForeground(Theme.MUTED);
            l.setFont(Theme.tracked(Theme.sans(Font.BOLD, 11f), 0.06f));
            l.setBorder(new EmptyBorder(0, 16, 0, 16));
            return l;
        });

        t.setDefaultRenderer(Object.class, new Cells());
        t.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !busy && onSelect != null) onSelect.run();
        });

        // Ctrl+C takes records out of the app, so it is logged.
        Action copy = t.getActionMap().get("copy");
        t.getActionMap().put("copy", new AbstractAction() {
            public void actionPerformed(ActionEvent e) {
                if (t.getSelectedRowCount() == 0) return;
                List<String> ids = new ArrayList<>();
                for (int r : t.getSelectedRows()) ids.add("#" + m.getValueAt(t.convertRowIndexToModel(r), 0));
                Dao.log("EXPORT", title, "Copied " + ids.size() + (ids.size() == 1 ? " row: " : " rows: ") + String.join(", ", ids));
                copy.actionPerformed(e);
            }
        });

        JScrollPane sp = new JScrollPane(t);
        sp.setBorder(null);
        sp.getViewport().setBackground(Color.WHITE);
        sp.getViewport().addComponentListener(new ComponentAdapter() {
            public void componentResized(ComponentEvent e) { fitColumns(); }
        });
        RoundedPanel card = new RoundedPanel(new BorderLayout(), Color.WHITE, 18);
        card.add(strip, BorderLayout.NORTH);
        card.add(sp, BorderLayout.CENTER);

        // ---- search: button or Enter; emptying the box shows everything again ----
        search.putClientProperty("JTextField.placeholderText", "Search " + title.toLowerCase().replaceAll(" \\(.*", ""));
        search.putClientProperty("JTextField.showClearButton", true);
        search.getAccessibleContext().setAccessibleName("Search " + title);
        JButton go = Theme.btn("Search", Theme.NAVY);
        go.addActionListener(e -> applySearch());
        search.addActionListener(e -> applySearch());
        search.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { }
            public void removeUpdate(DocumentEvent e) { if (search.getText().isEmpty()) applySearch(); }
            public void changedUpdate(DocumentEvent e) { }
        });
        find.setOpaque(false);
        find.setBorder(new EmptyBorder(10, 0, 0, 0));
        find.add(search, BorderLayout.CENTER);
        find.add(go, BorderLayout.EAST);
        strip.add(find, BorderLayout.SOUTH);

        add(card, BorderLayout.CENTER);
        refresh();
    }

    /** Big page title + gray subtitle above the card (for full pages). */
    public DataPage heading(String title, String sub) {
        JLabel h = new JLabel(title);
        h.setFont(Theme.sans(Font.BOLD, 30f));
        h.setForeground(Theme.INK);
        h.setAlignmentX(0f);
        JLabel s = new JLabel(sub);
        s.setFont(Theme.sans(Font.PLAIN, 14f));
        s.setForeground(Theme.MUTED);
        s.setAlignmentX(0f);
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(0, 0, 4, 0));
        p.add(h);
        p.add(Box.createVerticalStrut(2));
        p.add(s);
        add(p, BorderLayout.NORTH);
        return this;
    }

    /** No outer padding, for pages embedded inside another panel (Dashboard). */
    public DataPage tight() {
        setBorder(new EmptyBorder(0, 0, 0, 0));
        return this;
    }

    /** For short lists where a search box would only take up room. */
    public DataPage noSearch() {
        find.setVisible(false);
        return this;
    }

    /** Small rounded status badge */
    static class Pill extends JLabel {
        Color fill = Color.GRAY;
        Pill() {
            setOpaque(false);
            setForeground(Color.WHITE);
            setFont(Theme.sans(Font.BOLD, 11f));
            setBorder(new EmptyBorder(3, 10, 3, 10));
        }
        void set(String text, Color c) { setText(text); fill = c; }
        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(fill);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Cell renderer: plain rows with a thin line, status words become pills. */
    static class Cells extends DefaultTableCellRenderer {
        static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
        final Border cell = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.LINE), new EmptyBorder(0, 16, 0, 16));
        final JPanel wrap = new JPanel(new GridBagLayout());
        final Pill pill = new Pill();

        Cells() {
            GridBagConstraints gc = new GridBagConstraints();
            gc.anchor = GridBagConstraints.WEST;
            gc.weightx = 1;
            wrap.add(pill, gc);
            wrap.setBorder(cell);
        }

        /** Cell value as the user reads it; the search matches this same text. */
        static String shown(Object v) {
            if (v == null) return "";
            if (v instanceof java.math.BigDecimal) return String.format("%,.2f", v);
            if (v instanceof java.time.LocalDateTime dt) return dt.format(STAMP);
            if (v instanceof java.sql.Timestamp ts) return ts.toLocalDateTime().format(STAMP);
            return v.toString();
        }

        @Override
        public Component getTableCellRendererComponent(JTable tb, Object v, boolean sel, boolean foc, int r, int c) {
            String s = v == null ? "" : v.toString();
            Color bg = sel ? SEL : Color.WHITE;
            Color pc = PILLS.get(s);
            if (pc != null) {
                pill.set(s.charAt(0) + s.substring(1).toLowerCase(), pc);
                wrap.setBackground(bg);
                return wrap;
            }
            super.getTableCellRendererComponent(tb, v, sel, foc, r, c);
            setBorder(cell);
            setHorizontalAlignment(SwingConstants.LEFT);
            setBackground(bg);
            setForeground(Theme.INK);
            if (s.isEmpty()) { setText("\u2014"); setForeground(Theme.MUTED); }
            else setText(shown(v));
            setToolTipText(s.isEmpty() ? null : getText());
            return this;
        }
    }

    /** Keeps rows that contain every typed word, matching the text as shown in the table. */
    private void applySearch() {
        String[] words = search.getText().trim().toLowerCase().split("\\s+");
        ((TableRowSorter<?>) t.getRowSorter()).setRowFilter(search.getText().isBlank() ? null : new RowFilter<Object, Object>() {
            public boolean include(Entry<?, ?> row) {
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i < row.getValueCount(); i++) {   // 0 is the hidden key
                    String s = Cells.shown(row.getValue(i)).toLowerCase();
                    sb.append(s).append('\n');
                    if (row.getValue(i) instanceof java.math.BigDecimal) sb.append(s.replace(",", "")).append('\n');
                }
                for (String w : words) if (sb.indexOf(w) < 0) return false;
                return true;
            }
        });
        showCount();
    }

    /** Columns are as wide as their text; if they cannot all fit, the table scrolls sideways instead of cutting text off. */
    private void fitColumns() {
        int total = 0;
        for (int c = 0; c < t.getColumnCount(); c++) {
            TableColumn col = t.getColumnModel().getColumn(c);
            int w = t.getTableHeader().getDefaultRenderer()
                    .getTableCellRendererComponent(t, col.getHeaderValue() + "  \u25BC", false, false, -1, c).getPreferredSize().width;
            for (int r = 0; r < t.getRowCount(); r++) w = Math.max(w, t.prepareRenderer(t.getCellRenderer(r, c), r, c).getPreferredSize().width);
            w = Math.min(w + 4, 420);   // the tooltip shows the rest of very long text
            col.setPreferredWidth(w);
            total += w;
        }
        t.setAutoResizeMode(total > t.getParent().getWidth() ? JTable.AUTO_RESIZE_OFF : JTable.AUTO_RESIZE_ALL_COLUMNS);
    }

    private void showCount() {
        int all = m.getRowCount(), seen = t.getRowCount();
        count.setText((seen == all ? "" : seen + " of ") + all + (all == 1 ? " record" : " records"));
    }

    public void refresh() {
        int sel = selectedId();
        busy = true;
        try {
            m.setRowCount(0);
            for (Object[] r : src.get()) m.addRow(r);
            showCount();
            fitColumns();
            if (sel >= 0) for (int i = 0; i < m.getRowCount(); i++)
                if (((Number) m.getValueAt(i, 0)).intValue() == sel) {
                    int v = t.convertRowIndexToView(i);
                    if (v >= 0) t.setRowSelectionInterval(v, v);   // -1 = hidden by the search
                    break;
                }
        } finally { busy = false; }
    }

    public int selectedId() {
        int r = t.getSelectedRow();
        return r < 0 ? -1 : ((Number) m.getValueAt(t.convertRowIndexToModel(r), 0)).intValue();
    }
}