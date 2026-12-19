package utangpal;

import java.awt.Component;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.util.List;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JList;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** A plain text box (no drop-down arrow) that suggests names from a list while you type. */
public class SuggestField extends JTextField {
    private final List<String> names;
    private final JPopupMenu popup = new JPopupMenu();
    private final DefaultListModel<String> model = new DefaultListModel<>();
    private final JList<String> list = new JList<>(model);
    private boolean adjusting;

    public SuggestField(List<String> names) {
        this.names = names;
        putClientProperty("JTextField.placeholderText", "Type a name");

        list.setFocusable(false);
        list.setFixedCellHeight(30);
        list.setFont(Theme.sans(Font.PLAIN, 13f));
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setSelectionBackground(DataPage.SEL);
        list.setSelectionForeground(Theme.INK);
        list.setCellRenderer(new DefaultListCellRenderer() {
            public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean foc) {
                super.getListCellRendererComponent(l, v, i, sel, false);
                setBorder(new EmptyBorder(0, 10, 0, 10));
                return this;
            }
        });
        JScrollPane sp = new JScrollPane(list);
        sp.setBorder(null);
        sp.setFocusable(false);
        popup.setFocusable(false);
        popup.setBorder(BorderFactory.createLineBorder(Theme.LINE));
        popup.add(sp);

        getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { update(); }
            public void removeUpdate(DocumentEvent e) { update(); }
            public void changedUpdate(DocumentEvent e) { }
        });
        addFocusListener(new FocusAdapter() {
            public void focusLost(FocusEvent e) { popup.setVisible(false); }
        });
        list.addMouseMotionListener(new MouseMotionAdapter() {
            public void mouseMoved(MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                if (i >= 0) list.setSelectedIndex(i);
            }
        });
        list.addMouseListener(new MouseAdapter() {
            public void mouseReleased(MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                if (i >= 0) choose(model.get(i));
            }
        });

        // keyboard: Up/Down to move, Enter to pick, Esc to close (only act while the popup is open)
        bind("DOWN", () -> move(1));
        bind("UP", () -> move(-1));
        bind("ENTER", () -> { String s = list.getSelectedValue(); if (s != null) choose(s); });
        bind("ESCAPE", () -> popup.setVisible(false));
    }

    private void bind(String key, Runnable r) {
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key), "sug-" + key);
        getActionMap().put("sug-" + key, new AbstractAction() {
            public boolean isEnabled() { return popup.isVisible(); }   // otherwise the key goes to the dialog as usual
            public void actionPerformed(ActionEvent e) { r.run(); }
        });
    }

    private void move(int d) {
        int i = Math.max(0, Math.min(model.size() - 1, list.getSelectedIndex() + d));
        list.setSelectedIndex(i);
        list.ensureIndexIsVisible(i);
    }

    private void choose(String s) {
        adjusting = true;
        setText(s);
        adjusting = false;
        popup.setVisible(false);
        setCaretPosition(getText().length());
    }

    private void update() {
        if (adjusting || !isShowing()) return;
        String q = getText().trim().toLowerCase();
        model.clear();
        if (!q.isEmpty())
            for (String n : names) if (model.size() < 6 && n.toLowerCase().contains(q)) model.addElement(n);
        if (model.isEmpty() || (model.size() == 1 && model.get(0).equalsIgnoreCase(getText().trim()))) {
            popup.setVisible(false);
            return;
        }
        list.setSelectedIndex(0);
        popup.setPopupSize(Math.max(getWidth(), 200), model.size() * 30 + 4);
        if (!popup.isVisible()) popup.show(this, 0, getHeight() + 2);
    }
}