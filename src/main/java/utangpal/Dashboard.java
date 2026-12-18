package utangpal;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

public class Dashboard extends JPanel {
    final JLabel[] v = new JLabel[5];
    final DataPage overdue, dueSoon;

    public Dashboard() {
        super(new BorderLayout(0, 8));
        setBorder(new EmptyBorder(20, 24, 0, 24));
        setBackground(Theme.BG);
        JLabel h = new JLabel("Dashboard");
        h.setFont(Theme.serif(Font.BOLD, 28f));
        h.setForeground(Theme.NAVY);

        String[] t = {"Total Fund", "Available Fund", "Outstanding", "Overdue", "Total Collected"};
        Color[] c = {Theme.NAVY, Theme.INDIGO, Theme.AMBER, Theme.RED, Theme.GREEN};
        JPanel grid = new JPanel(new GridLayout(1, 5, 14, 0));
        grid.setOpaque(false);
        for (int i = 0; i < 5; i++) {
            RoundedPanel p = new RoundedPanel(new GridLayout(2, 1, 0, 4), Theme.CARD, 22).accent(c[i]);
            p.setBorder(new EmptyBorder(16, 24, 16, 14));
            JLabel l = new JLabel(t[i].toUpperCase());
            l.setForeground(Color.GRAY);
            l.setFont(Theme.tracked(l.getFont().deriveFont(Font.BOLD, 11f), 0.08f));
            v[i] = new JLabel("-");
            v[i].setFont(v[i].getFont().deriveFont(Font.BOLD, 21f));
            v[i].setForeground(Theme.INK);
            p.add(l);
            p.add(v[i]);
            grid.add(p);
        }
        JPanel top = new JPanel(new BorderLayout(0, 14));
        top.setOpaque(false);
        top.add(h, BorderLayout.NORTH);
        top.add(grid, BorderLayout.CENTER);

        overdue = new DataPage("Overdue Loans", new String[]{"ID", "Borrower", "Balance", "Due", "Status"},
                () -> Dao.rows("SELECT id,full_name,balance,due_date,status FROM v_loans WHERE status='OVERDUE' ORDER BY due_date"));
        final int days = (int) Config.num("remind.days", 3);
        dueSoon = new DataPage("Due Soon (within " + days + " days)", new String[]{"ID", "Borrower", "Balance", "Due", "Days Left"},
                () -> Dao.dueSoon(days));
        JPanel lists = new JPanel(new GridLayout(2, 1));
        lists.setOpaque(false);
        lists.add(dueSoon);
        lists.add(overdue);
        add(top, BorderLayout.NORTH);
        add(lists, BorderLayout.CENTER);
        refresh();
    }

    public void refresh() {
        Object[] s = Dao.stats();   // total fund, lent, collected, outstanding, overdue
        double fund = ((Number) s[0]).doubleValue(), lent = ((Number) s[1]).doubleValue(), coll = ((Number) s[2]).doubleValue();
        v[0].setText(Theme.peso(fund));
        v[1].setText(Theme.peso(fund - lent + coll));
        v[2].setText(Theme.peso(s[3]));
        v[3].setText(Theme.peso(s[4]));
        v[4].setText(Theme.peso(coll));
        dueSoon.refresh();
        overdue.refresh();
    }
}
