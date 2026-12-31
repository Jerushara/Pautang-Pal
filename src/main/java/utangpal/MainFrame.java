package utangpal;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.GridLayout;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;

import com.github.sarxos.webcam.Webcam;
import com.github.sarxos.webcam.WebcamException;
import com.github.sarxos.webcam.WebcamPanel;

public class MainFrame extends JFrame {
    final CardLayout cards = new CardLayout();
    final JPanel content = new JPanel(cards);
    final String who;
    final List<NavButton> navButtons = new java.util.ArrayList<>();
    final JLabel availableFundsTotal = new JLabel();
    final JLabel eventExpensesTotal = new JLabel();
    Dashboard dash;
    private int viewed = -1;   // borrower whose loans were last logged as viewed
    final List<javax.swing.Timer> timers = new java.util.ArrayList<>();
    DataPage borrowers, funds, loans, transactions, interest, notifs, eventExpenses, audit, approvals;
    NavButton approvalsNav;

    public MainFrame(String who) {
        super("PautangPal - JPCS-OCC Lending Ledger");
        this.who = who;
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1280, 760);
        setLocationRelativeTo(null);

        dash = new Dashboard(who);

        // ---- Borrowers ----
        JButton addB = Theme.btn("+ Add Borrower", Theme.INDIGO), delB = Theme.btn("Delete", Theme.RED),
                editB = Theme.btn("Edit", Theme.AMBER);
        borrowers = new DataPage("Borrowers", new String[]{"ID", "Student ID", "Name", "Yr & Section", "Email", "Added"}, Dao::borrowers,
                Dao.admin ? new JButton[]{addB, editB, delB} : new JButton[]{addB});
        addB.addActionListener(e -> addBorrower());
        editB.addActionListener(e -> editBorrower());
        delB.addActionListener(e -> deleteBorrower());

        // ---- Fund sources ----
        JButton addF = Theme.btn("+ Fund Source", Theme.INDIGO), moreF = Theme.btn("Add Funds", Theme.GREEN),
                fixF = Theme.btn("Correct Amount", Theme.AMBER), delF = Theme.btn("Delete", Theme.RED);
        funds = new DataPage("Fund sources", new String[]{"ID", "Source", "Description", "Amount"}, Dao::funds, addF, moreF, fixF, delF);
        addF.addActionListener(e -> addFund());
        moreF.addActionListener(e -> moreFunds());
        fixF.addActionListener(e -> correctFund());
        delF.addActionListener(e -> deleteFund());

        JPanel fundTitle = new JPanel();
        fundTitle.setLayout(new BoxLayout(fundTitle, BoxLayout.Y_AXIS));
        fundTitle.setOpaque(false);
        JLabel fundHeading = new JLabel("JPCS Funds Sources");
        fundHeading.setFont(Theme.sans(Font.BOLD, 30f));
        fundHeading.setForeground(Theme.INK);
        JLabel fundSubtitle = new JLabel("Where the lending budget comes from. All sources form one fund for loans and event expenses.");
        fundSubtitle.setFont(Theme.sans(Font.PLAIN, 14f));
        fundSubtitle.setForeground(Theme.MUTED);
        fundTitle.add(fundHeading);
        fundTitle.add(Box.createVerticalStrut(2));
        fundTitle.add(fundSubtitle);
        JPanel fundMetrics = new JPanel(new GridLayout(1, 2, 12, 0));
        fundMetrics.setOpaque(false);
        fundMetrics.add(fundMetric("Available Funds", availableFundsTotal, Theme.INDIGO));
        fundMetrics.add(fundMetric("Event Spending", eventExpensesTotal, Theme.AMBER));
        JPanel fundHeader = new JPanel(new BorderLayout(0, 12));
        fundHeader.setOpaque(false);
        fundHeader.add(fundTitle, BorderLayout.NORTH);
        fundHeader.add(fundMetrics, BorderLayout.CENTER);
        funds.setBorder(new EmptyBorder(0, 0, 0, 0));

        // ---- Loans ----
        JButton newL = Theme.btn("+ New Loan", Theme.INDIGO), payL = Theme.btn("Record Payment", Theme.GREEN),
                notifL = Theme.btn("Notify", Theme.AMBER), allL = Theme.btn("Show All", Theme.NAVY),
                copyL = Theme.btn("Copy Message", Theme.NAVY), editL = Theme.btn("Edit", Theme.AMBER), delL = Theme.btn("Delete", Theme.RED);
        loans = new DataPage("Loans", new String[]{"ID", "Date Lent", "Borrower", "Principal", "Interest", "Total", "Paid", "Unverified", "Balance", "Due", "Next Interest", "Status"},
                () -> { int b = borrowers.selectedId(); return b < 0 ? Dao.loans() : Dao.loansFor(b); },
                Dao.admin ? new JButton[]{newL, payL, editL, delL, notifL, copyL, allL} : new JButton[]{newL, payL, allL});
        borrowers.onSelect = () -> {
            loans.refresh();
            int b = borrowers.selectedId();
            if (b >= 0 && b != viewed) viewing("Borrower #" + b, "Loans of " + borrowers.m.getValueAt(borrowers.t.convertRowIndexToModel(borrowers.t.getSelectedRow()), 2));
            viewed = b;
        };
        allL.addActionListener(e -> borrowers.t.clearSelection());
        newL.addActionListener(e -> newLoan());
        editL.addActionListener(e -> editLoan());
        delL.addActionListener(e -> deleteLoan());
        payL.addActionListener(e -> recordPayment());
        notifL.addActionListener(e -> notifySelected());
        copyL.addActionListener(e -> copyMessage());

        // ---- Payments / Interest / Notifications ----
        JButton delP = Theme.btn("Delete Payment", Theme.RED);
        delP.addActionListener(e -> deletePayment());
        JButton verP = Theme.btn("Verify Payment", Theme.GREEN);
        verP.addActionListener(e -> verifyPayment());
        String[] logCols = {"ID", "Date & Time", "Type", "Amount", "Recorded by", "Details"};
        // Only the admin can verify a payment or take a wrong one back.
        transactions = new DataPage("All transactions", logCols, Dao::transactions, Dao.admin ? new JButton[]{verP, delP} : new JButton[0])
                .heading("Transaction Logs", "Loans released, payments, funds added, and event expenses.");
        JButton review = Theme.btn(Dao.admin ? "Review" : "View Receipt", Theme.GREEN), addS = Theme.btn("+ Staff Login", Theme.INDIGO);
        review.addActionListener(e -> reviewRequest());
        addS.addActionListener(e -> addStaff());
        approvals = new DataPage("Requests", new String[]{"ID", "Submitted", "Status", "Type", "Amount", "Submitted by", "Details", "Decided by", "Decided", "Reason"},
                Dao::requests, Dao.admin ? new JButton[]{addS, review} : new JButton[]{review})
                .heading(Dao.admin ? "Approvals" : "My Requests", Dao.admin
                        ? "Loans and payments entered by staff. Check the receipt and the money, then approve or reject."
                        : "Loans and payments you submitted. They count once the admin approves them.");
        interest = new DataPage("Interest charges", new String[]{"ID", "Borrower", "Applied On", "Balance Before", "Rate %", "Interest", "Recorded"}, Dao::interestLog)
        .heading("Interest Log", "Monthly interest applied automatically to unpaid balances.");
        notifs = new DataPage("Notification history", new String[]{"ID", "Borrower", "Type", "Channel", "Status", "Sent At"}, Dao::notifications)
        .heading("Notifications", "Gmail reminders and interest notices sent to borrowers.");
        audit = new DataPage("Activity", new String[]{"ID", "Entry No.", "Date & Time", "User", "Role", "Action", "Record", "Result",
                "Old Values", "New Values", "Reason", "Details", "IP Address", "Device"}, Dao::auditLog)
                .heading("Audit Log", "Who did what, to which record, when, from where, and with what result. Entries cannot be edited or deleted here.");
        JButton addExpense = Theme.btn("+ Record Event Expense", Theme.AMBER), editExpense = Theme.btn("Edit", Theme.AMBER),
                delExpense = Theme.btn("Delete", Theme.RED);
        eventExpenses = new DataPage("Event spending",
                new String[]{"ID", "Event", "Description", "Amount", "Date", "Recorded By", "Recorded"},
                Dao::fundExpenses, addExpense, editExpense, delExpense)
                .tight();
        addExpense.addActionListener(e -> recordFundExpense());
        editExpense.addActionListener(e -> editFundExpense());
        delExpense.addActionListener(e -> deleteFundExpense());
        JSplitPane fundTables = new JSplitPane(JSplitPane.VERTICAL_SPLIT, funds, eventExpenses);
        fundTables.setResizeWeight(0.58);
        fundTables.setDividerSize(8);
        fundTables.setBorder(null);
        JPanel fundsScreen = new JPanel(new BorderLayout(0, 12));
        fundsScreen.setBackground(Theme.BG);
        fundsScreen.setBorder(new EmptyBorder(24, 28, 24, 28));
        fundsScreen.add(fundHeader, BorderLayout.NORTH);
        fundsScreen.add(fundTables, BorderLayout.CENTER);

        content.setBackground(Theme.BG);
        content.add(dash, "dash");
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, borrowers, loans);
        split.setResizeWeight(0.42);
        split.setDividerSize(8);
        split.setBorder(null);
        content.add(split, "b");
        content.add(fundsScreen, "f");
        SwingUtilities.invokeLater(() -> split.setDividerLocation(0.42));
        SwingUtilities.invokeLater(() -> fundTables.setDividerLocation(0.58));
        content.add(transactions, "t");
        content.add(interest, "i");
        content.add(notifs, "n");
        content.add(audit, "a");
        content.add(approvals, "r");
        updateFundSummary();

        // ---- Sidebar ----
        JPanel side = new JPanel() {
            protected void paintComponent(Graphics g) { Theme.paintBrandBg(g, getWidth(), getHeight(), false); }
        };
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setBackground(Theme.NAVY);
        side.setBorder(new EmptyBorder(24, 16, 24, 16));
        side.setPreferredSize(new Dimension(250, 0));
        JLabel logo = new JLabel("PautangPal");
        logo.setForeground(Color.WHITE);
        logo.setFont(Theme.serif(Font.BOLD, 22f));
        logo.setAlignmentX(0f);
        JLabel hi = new JLabel((Dao.treasurer ? "Treasurer: " : "Hi, ") + who);
        hi.setForeground(new Color(0x6EE7B7));
        hi.setAlignmentX(0f);
        JPanel names = new JPanel();
        names.setOpaque(false);
        names.setLayout(new BoxLayout(names, BoxLayout.Y_AXIS));
        names.add(Box.createVerticalGlue());
        names.add(logo);
        names.add(hi);
        names.add(Box.createVerticalGlue());
        JPanel head = new JPanel(new BorderLayout(12, 0));
        head.setOpaque(false);
        head.setAlignmentX(0f);
        head.setMaximumSize(new Dimension(Integer.MAX_VALUE, 76));
        Icon li = Theme.logoIcon(68);
        if (li != null) { head.add(new JLabel(li), BorderLayout.WEST); setIconImage(Theme.logo(64).getImage()); }
        head.add(names, BorderLayout.CENTER);
        side.add(head);
        JPanel rule = new JPanel();
        rule.setBackground(Theme.GOLD);
        rule.setPreferredSize(new Dimension(64, 3));
        JPanel ruleBox = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        ruleBox.setOpaque(false);
        ruleBox.setAlignmentX(0f);
        ruleBox.setPreferredSize(new Dimension(10, 3));
        ruleBox.setMaximumSize(new Dimension(Integer.MAX_VALUE, 3));
        ruleBox.add(rule);
        side.add(Box.createVerticalStrut(14));
        side.add(ruleBox);
        side.add(Box.createVerticalStrut(24));
        nav(side, "Dashboard", "dash", NavButton.Kind.DASHBOARD);
        if (Dao.treasurer) nav(side, "JPCS Funds Sources", "f", NavButton.Kind.FUNDS);
        nav(side, "Borrowers & Loans", "b", NavButton.Kind.PEOPLE);
        nav(side, Dao.admin ? "Approvals" : "My Requests", "r", NavButton.Kind.CHECK);
        approvalsNav = navButtons.get(navButtons.size() - 1);
        countWaiting();
        nav(side, "Transaction Logs", "t", NavButton.Kind.PAYMENT);
        nav(side, "Interest Log", "i", NavButton.Kind.PERCENT);
        if (Dao.admin) nav(side, "Notifications", "n", NavButton.Kind.BELL);
        if (Dao.admin || Dao.treasurer) nav(side, "Audit Log", "a", NavButton.Kind.LOG);
        navButtons.get(0).setActive(true);
        side.add(Box.createVerticalGlue());
        JButton pw = Theme.sideBtn("Change Password", false);
        pw.setAlignmentX(0f);
        pw.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        pw.addActionListener(e -> changePassword());
        side.add(Box.createVerticalStrut(8));
        side.add(pw);
        JButton recovery = Theme.sideBtn("Recovery Settings", false);
        recovery.setAlignmentX(0f);
        recovery.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        recovery.addActionListener(e -> configureRecovery());
        side.add(Box.createVerticalStrut(8));
        side.add(recovery);
        JButton out = Theme.sideBtn("Log Out", false);
        out.setAlignmentX(0f);
        out.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        out.addActionListener(e -> logout());
        side.add(Box.createVerticalStrut(8));
        side.add(out);

        add(side, BorderLayout.WEST);
        add(content, BorderLayout.CENTER);

        // ---- Timer events: monthly interest + due-date reminders ----
        javax.swing.Timer first = new javax.swing.Timer(5000, e -> runAutoTasks(false));
        first.setRepeats(false);
        javax.swing.Timer hourly = new javax.swing.Timer(60 * 60 * 1000, e -> runAutoTasks(false));   // every hour
        javax.swing.Timer fresh = new javax.swing.Timer(30 * 1000, e -> refreshAll());                // keep LAN officers' screens fresh
        first.start();
        hourly.start();
        fresh.start();
        timers.add(first);
        timers.add(hourly);
        timers.add(fresh);
        SwingUtilities.invokeLater(this::dueAlert);   // popup inig login kung naay due/overdue
    }

    /** Alerto sulod sa app (walay internet nga kinahanglan) */
    void dueAlert() {
        try {
            int days = (int) Config.num("remind.days", 3);
            List<Object[]> soon = Dao.dueSoon(days);
            List<Object[]> late = Dao.rows("SELECT id FROM v_loans WHERE status='OVERDUE'");
            if (soon.isEmpty() && late.isEmpty()) return;
            StringBuilder sb = new StringBuilder();
            if (!late.isEmpty()) sb.append("Overdue loans: ").append(late.size()).append("\n");
            if (!soon.isEmpty()) sb.append("Due within ").append(days).append(" days: ").append(soon.size()).append("\n");
            sb.append("\nPlease check the Dashboard.");
            JOptionPane.showMessageDialog(this, sb.toString(), "Loans Requiring Attention", JOptionPane.WARNING_MESSAGE);
        } catch (RuntimeException ignored) { }
    }

    /** Fired by the Timers (or by the sidebar button). Runs in the background so the UI never freezes. */
    void runAutoTasks(boolean manual) {
        if (!manual && "false".equalsIgnoreCase(Config.get("engine.enabled"))) return;
        new Thread(() -> {
            int i = 0, r = 0;
            String err = null;
            try { i = InterestEngine.run(); r = Reminder.runAll(); }
            catch (Exception ex) { err = ex.getMessage(); }
            final int fi = i, fr = r;
            final String fe = err;
            SwingUtilities.invokeLater(() -> {
                refreshAll();
                if (manual) JOptionPane.showMessageDialog(this,
                        fe != null ? "Error: " + fe : "Loans charged with new interest: " + fi + "\nReminders sent: " + fr,
                        "Auto-Tasks", JOptionPane.INFORMATION_MESSAGE);
            });
        }).start();
    }

    void nav(JPanel side, String text, String card, NavButton.Kind kind) {
        NavButton b = new NavButton(text, kind);
        b.setAlignmentX(0f);
        b.addActionListener(e -> {
            refreshAll();
            cards.show(content, card);
            // Fund sources are the only page without borrower records.
            if (!b.isActive() && !card.equals("f")) viewing(text, "Opened the page");
            for (NavButton n : navButtons) n.setActive(n == b);
        });
        navButtons.add(b);
        side.add(b);
        side.add(Box.createVerticalStrut(4));
    }

    private void viewing(String record, String details) {
        try { Dao.log("VIEW", record, details); } catch (RuntimeException e) { err(e); }
    }

    /** Asks why before a sensitive change; null if cancelled. */
    private String reason(String title, String question) {
        JTextField why = new JTextField();
        JPanel p = new JPanel(new GridLayout(0, 1, 0, 6));
        p.add(new JLabel(question));
        p.add(new JLabel("Reason (required, kept in the audit log)"));
        p.add(why);
        while (JOptionPane.showConfirmDialog(this, p, title, JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.OK_OPTION)
            if (why.getText().isBlank()) msg("Please enter a reason."); else return why.getText().trim();
        return null;
    }

    void refreshAll() {
        try {
            dash.refresh();
            borrowers.refresh();
            funds.refresh();
            updateFundSummary();
            loans.refresh();
            transactions.refresh();
            interest.refresh();
            notifs.refresh();
            eventExpenses.refresh();
            audit.refresh();
            approvals.refresh();
            countWaiting();
        }
        catch (RuntimeException ignored) { }
    }

    /** Shows how many requests wait for the admin, such as "Approvals (2)". */
    private void countWaiting() {
        int n = 0;
        for (int i = 0; i < approvals.m.getRowCount(); i++) if ("PENDING".equals(approvals.m.getValueAt(i, 2))) n++;
        approvalsNav.setText((Dao.admin ? "Approvals" : "My Requests") + (n == 0 ? "" : " (" + n + ")"));
    }

    private JPanel fundMetric(String title, JLabel value, Color valueColor) {
        RoundedPanel card = new RoundedPanel(new BorderLayout(0, 4), Color.WHITE, 16);
        card.setBorder(new EmptyBorder(12, 18, 12, 18));
        JLabel heading = new JLabel(title.toUpperCase());
        heading.setFont(Theme.tracked(Theme.sans(Font.BOLD, 11f), 0.06f));
        heading.setForeground(Theme.MUTED);
        value.setFont(Theme.sans(Font.BOLD, 23f));
        value.setForeground(valueColor);
        card.add(heading, BorderLayout.NORTH);
        card.add(value, BorderLayout.CENTER);
        return card;
    }

    private void updateFundSummary() {
        availableFundsTotal.setText(Theme.peso(Dao.totalFundAvailable()));
        eventExpensesTotal.setText(Theme.peso(Dao.totalEventExpenses()));
    }

    boolean form(String title, String[] labels, JComponent... f) {
        JPanel p = new JPanel(new GridLayout(labels.length, 2, 10, 10));
        for (int i = 0; i < labels.length; i++) { p.add(new JLabel(labels[i])); p.add(f[i]); }
        p.setPreferredSize(new Dimension(480, labels.length * 38));
        return JOptionPane.showConfirmDialog(this, p, title, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION;
    }
    void err(Exception e) { JOptionPane.showMessageDialog(this, e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE); }
    void msg(String s) { JOptionPane.showMessageDialog(this, s); }

    // ---------------- Borrowers ----------------
    void addBorrower() { borrowerForm(-1, new Object[5]); }

    void editBorrower() {
        int id = borrowers.selectedId();
        if (id < 0) { msg("Please select a borrower first."); return; }
        for (Object[] r : Dao.borrowers()) if (((Number) r[0]).intValue() == id) { borrowerForm(id, r); return; }
    }

    /** id < 0 = bag-ong borrower. row = id, student no, name ("Last, First M."), yr & section ("3B"), email */
void borrowerForm(int id, Object[] row) {
    JTextField no = field(row[1]), last = new JTextField(), first = new JTextField(), mi = new JTextField(), em = field(row[4]);
    JComboBox<String> yr = new JComboBox<>(new String[]{"1", "2", "3", "4"});
    JComboBox<String> sec = new JComboBox<>(new String[]{"A", "B", "C", "D"});

    // split the saved name "Last, First M." back into the fields (for Edit)
    String full = row[2] == null ? "" : row[2].toString().trim();
    if (!full.isEmpty()) {
        int comma = full.indexOf(',');
        if (comma >= 0) {
            last.setText(full.substring(0, comma).trim());
            String rest = full.substring(comma + 1).trim();
            java.util.regex.Matcher mt = java.util.regex.Pattern.compile("^(.*?)\\s+(\\p{L})\\.$").matcher(rest);
            if (mt.matches()) { first.setText(mt.group(1).trim()); mi.setText(mt.group(2).toUpperCase()); }
            else first.setText(rest);
        } else first.setText(full);   // old record saved before this change
    }
    String oldYs = row[3] == null ? "" : row[3].toString();
    String[] ys = AutoFormat.yearSection(oldYs);
    if (id >= 0) { yr.setSelectedItem(ys[0]); sec.setSelectedItem(ys[1]); }   // left empty if the saved text has none

    String oldNo = no.getText().trim();
    no.putClientProperty("JTextField.placeholderText", "2024-33424");
    AutoFormat.on(no, AutoFormat::studentNo);
    AutoFormat.on(last, AutoFormat::name);
    AutoFormat.on(first, AutoFormat::name);
    AutoFormat.on(mi, AutoFormat::initial);

    String[] labels = {"Student ID", "Last name", "First name", "Middle initial", "Year", "Section", "Gmail"};
    while (form(id < 0 ? "Add Borrower" : "Edit Borrower", labels, no, last, first, mi, yr, sec, em)) {
        try {
            String sno = no.getText().trim();
            // IDs saved before this rule may stay as they are.
            if (!sno.isEmpty() && !sno.equals(oldNo) && !sno.matches("\\d{4}-\\d{5}"))
                throw new Exception("Student ID must be 4 digits, a dash, and 5 digits, like 2024-33424.");
            if (last.getText().isBlank()) throw new Exception("Last name is required.");
            if (first.getText().isBlank()) throw new Exception("First name is required.");
            String m = mi.getText().trim();
            if (!em.getText().isBlank() && !em.getText().trim().matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"))
                throw new Exception("Invalid email format.");

            String name = last.getText().trim() + ", " + first.getText().trim()
                    + (m.isEmpty() ? "" : " " + m + ".");
            Object y = yr.getSelectedItem(), s = sec.getSelectedItem();
            // Text saved in an older format ("BSIT 3B") stays as it is unless the year or section is changed.
            boolean sameYs = id >= 0 && java.util.Objects.equals(y, ys[0]) && java.util.Objects.equals(s, ys[1]);
            if (!sameYs && (y == null || s == null)) throw new Exception("Choose both the year and the section.");
            String ysec = sameYs ? oldYs : y + "" + s;

            if (id < 0) Dao.addBorrower(sno, name, ysec, em.getText().trim());
            else {
                // Identity and contact changes need a reason; year and section do not.
                boolean sensitive = !name.equals(full) || !sno.equals(oldNo) || !em.getText().trim().equals(row[4] == null ? "" : row[4].toString().trim());
                String why = sensitive ? reason("Edit Borrower", "Why is this borrower's name, student ID or email changing?") : "";
                if (why == null) continue;
                Dao.updateBorrower(id, sno, name, ysec, em.getText().trim(), why);
            }
            refreshAll();
            return;
        } catch (Exception e) { err(e); }
    }
}
    static JTextField field(Object v) { return new JTextField(v == null ? "" : v.toString()); }

    void deleteBorrower() {
        int id = borrowers.selectedId();
        if (id < 0) { msg("Please select a borrower first."); return; }
        try {
            if (Dao.hasLoans(id)) { msg("Cannot delete: this borrower has loan records (including fully paid loans)."); return; }
            String why = reason("Delete Borrower", "Delete this borrower?");
            if (why != null) {
                Dao.deleteBorrower(id, why);
                borrowers.t.clearSelection();
                refreshAll();
            }
        } catch (RuntimeException e) { err(e); }
    }

    void logout() {
        if (JOptionPane.showConfirmDialog(this, "Log out of PautangPal?", "Log Out", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try { Dao.logout(); } catch (RuntimeException ignored) { }   // a lost connection must not block logging out
        for (javax.swing.Timer t : timers) t.stop();
        dispose();
        new LoginFrame().setVisible(true);
    }

    void changePassword() {
        JPasswordField old = new JPasswordField(), a = new JPasswordField(), b = new JPasswordField();
        if (!form("Change Password", new String[]{"Current password", "New password", "Confirm new password"}, old, a, b)) return;
        try {
            String np = new String(a.getPassword());
            if (np.length() < 8) throw new Exception("Password must be at least 8 characters.");
            if (!np.equals(new String(b.getPassword()))) throw new Exception("The new passwords do not match.");
            if (!Dao.changePassword(who, new String(old.getPassword()), np)) throw new Exception("The current password is incorrect.");
            msg("Password changed successfully.");
        } catch (Exception e) { err(e); }
    }

    void configureRecovery() {
        try {
            List<String> questions = Dao.recoveryQuestions(who);
            JTextField email = field(Dao.userEmail(who));
            JTextField q1 = field(questions.size() == 3 ? questions.get(0) : "");
            JTextField q2 = field(questions.size() == 3 ? questions.get(1) : "");
            JTextField q3 = field(questions.size() == 3 ? questions.get(2) : "");
            JPasswordField current = new JPasswordField();
            JPasswordField a1 = new JPasswordField(), a2 = new JPasswordField(), a3 = new JPasswordField();
            if (!form("Recovery Settings",
                    new String[]{"Current password", "Recovery email (optional)", "Question 1", "Answer 1",
                        "Question 2", "Answer 2", "Question 3", "Answer 3"},
                    current, email, q1, a1, q2, a2, q3, a3)) return;
            Dao.saveRecoverySettings(who, new String(current.getPassword()), email.getText().trim(),
                    new String[]{q1.getText(), q2.getText(), q3.getText()},
                    new String[]{new String(a1.getPassword()), new String(a2.getPassword()), new String(a3.getPassword())});
            msg("Recovery settings saved. Questions need no email or internet, but recovery still requires access to the MySQL server.");
        } catch (RuntimeException e) { err(e); }
    }

    /** Positive amount lang; pwede naay comma (1,500.00) */
    static double amount(String s) throws Exception {
        String t = s.trim().replace(",", "");
        if (!t.matches("\\d+(\\.\\d{1,2})?") || Double.parseDouble(t) <= 0)
            throw new Exception("Enter a valid amount greater than 0.");
        return Double.parseDouble(t);
    }

    // ---------------- Fund sources ----------------
    void addFund() {
        JTextField name = new JTextField(), desc = new JTextField(), amt = new JTextField();
        if (!form("New Fund Source", new String[]{"Source (e.g. Membership Fees)", "Description", "Amount (PHP)"}, name, desc, amt)) return;
        try {
            if (name.getText().isBlank()) throw new Exception("Name is required.");
            Dao.addFund(name.getText().trim(), desc.getText().trim(), amount(amt.getText()));
            refreshAll();
        } catch (Exception e) { err(new Exception("Please check your input: " + e.getMessage())); }
    }

    void moreFunds() {
        int id = funds.selectedId();
        if (id < 0) { msg("Please select a fund source first."); return; }
        String s = JOptionPane.showInputDialog(this, "Amount to add (PHP)?");
        if (s == null) return;
        try {
            double v = amount(s);
            Dao.addToFund(id, v);
            refreshAll();
        } catch (Exception e) { err(new Exception("Please check your input: " + e.getMessage())); }
    }

    void correctFund() {
        int id = funds.selectedId();
        if (id < 0) { msg("Please select a fund source first."); return; }
        for (Object[] f : Dao.funds()) if (((Number) f[0]).intValue() == id) {
            Object s = JOptionPane.showInputDialog(this, "Correct total amount for " + f[1] + " (PHP)?", "Correct Amount",
                    JOptionPane.PLAIN_MESSAGE, null, null, f[3]);
            if (s == null) return;
            try {
                double v = amount(s.toString());
                String why = reason("Correct Amount", "Change " + f[1] + " from " + Theme.php(f[3]) + " to " + Theme.php(v) + "?");
                if (why == null) return;
                Dao.correctFund(id, v, why);
                refreshAll();
            } catch (Exception e) { err(e); }
            return;
        }
    }

    void deleteFund() {
        int id = funds.selectedId();
        if (id < 0) { msg("Please select a fund source first."); return; }
        String why = reason("Delete Fund Source", "Delete this fund source?");
        if (why == null) return;
        try { Dao.deleteFund(id, why); refreshAll(); }
        catch (IllegalArgumentException e) { err(e); }
        catch (RuntimeException e) { msg("Cannot delete: older loans or event expenses are linked to this fund source."); }
    }

    void recordFundExpense() { expenseForm(-1, new Object[5]); }

    void editFundExpense() {
        int id = eventExpenses.selectedId();
        if (id < 0) { msg("Please select an event expense first."); return; }
        for (Object[] r : Dao.fundExpenses()) if (((Number) r[0]).intValue() == id) { expenseForm(id, r); return; }
    }

    void deleteFundExpense() {
        int id = eventExpenses.selectedId();
        if (id < 0) { msg("Please select an event expense first."); return; }
        String why = reason("Delete Event Expense", "Delete this event expense? Its amount goes back to the available funds.");
        if (why == null) return;
        try { Dao.deleteFundExpense(id, why); refreshAll(); }
        catch (RuntimeException e) { err(e); }
    }

    /** id < 0 = new expense. row = id, event, description, amount, date */
    void expenseForm(int id, Object[] row) {
        // While editing, the old amount counts as available again.
        BigDecimal available = Dao.totalFundAvailable().add(id < 0 ? BigDecimal.ZERO : (BigDecimal) row[3]);
        JTextField event = field(row[1]), description = field(row[2]), amt = field(row[3]);
        DatePickerField date = new DatePickerField(id < 0 ? LocalDate.now() : LocalDate.parse(row[4].toString()));
        JLabel preview = new JLabel();
        updateRemaining(preview, amt.getText(), available);
        amt.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { updateRemaining(preview, amt.getText(), available); }
            public void removeUpdate(DocumentEvent e) { updateRemaining(preview, amt.getText(), available); }
            public void changedUpdate(DocumentEvent e) { updateRemaining(preview, amt.getText(), available); }
        });
        if (!form(id < 0 ? "Record Event Expense" : "Edit Event Expense",
                new String[]{"Event name", "Description", "Amount (PHP)", "Available funds", "Left after this", "Date"},
                event, description, amt, new JLabel(Theme.peso(available)), preview, date)) return;
        try {
            String name = event.getText().trim(), desc = description.getText().trim();
            double a = amount(amt.getText());
            java.sql.Date day = java.sql.Date.valueOf(date.getDate());
            if (id < 0) Dao.recordFundExpense(name, desc, a, day, who);
            else {
                String why = reason("Edit Event Expense", "Why is this event expense changing?");
                if (why == null) return;
                Dao.updateFundExpense(id, name, desc, a, day, why);
            }
            refreshAll();
        } catch (Exception e) { err(new Exception("Please check your input: " + e.getMessage())); }
    }

    private static void updateRemaining(JLabel preview, String input, BigDecimal available) {
        String normalized = input.trim().replace(",", "");
        if (!normalized.matches("\\d+(\\.\\d{1,2})?") || new BigDecimal(normalized).signum() <= 0) {
            preview.setText("Enter an amount");
            return;
        }
        BigDecimal remaining = available.subtract(new BigDecimal(normalized));
        preview.setText(remaining.signum() < 0 ? "Short by " + Theme.peso(remaining.abs()) : Theme.peso(remaining));
    }

    // ---------------- Loans ----------------
    void newLoan() { loanForm(-1, new Object[5]); }

    void editLoan() {
        int id = loans.selectedId();
        if (id < 0) { msg("Please select a loan from the table."); return; }
        try { loanForm(id, Dao.loan(id)); } catch (RuntimeException e) { err(e); }
    }

    void deleteLoan() {
        int id = loans.selectedId();
        if (id < 0) { msg("Please select a loan from the table."); return; }
        String why = reason("Delete Loan", "Delete this loan and its interest? Its amount goes back to the available funds.");
        if (why == null) return;
        try { Dao.deleteLoan(id, why); refreshAll(); }
        catch (RuntimeException e) { err(e); }
    }

    /** id < 0 = new loan. row = borrower id, amount, due date, purpose */
    void loanForm(int id, Object[] row) {
        List<Object[]> bs = Dao.borrowers();
        if (bs.isEmpty()) { msg("Please add a borrower first."); return; }
        
        // name -> borrower id. The student no. is shown only if two borrowers have the same name.
        java.util.Map<String, Integer> same = new java.util.HashMap<>();
        for (Object[] b : bs) same.merge(String.valueOf(b[2]).toLowerCase(), 1, Integer::sum);
        java.util.Map<String, Integer> byName = new java.util.LinkedHashMap<>();
        for (Object[] b : bs) {
            String n = String.valueOf(b[2]);
            if (same.get(n.toLowerCase()) > 1)
                n += " (" + (b[1] == null || b[1].toString().isBlank() ? "#" + b[0] : b[1]) + ")";
            byName.put(n, ((Number) b[0]).intValue());
        }
        SuggestField cb = new SuggestField(new java.util.ArrayList<>(byName.keySet()));
        int sb = id < 0 ? borrowers.selectedId() : ((Number) row[0]).intValue();   // new loan: pre-fill with the borrower selected in the table
        for (java.util.Map.Entry<String, Integer> en : byName.entrySet()) if (en.getValue() == sb) cb.setText(en.getKey());
    
        JLabel available = new JLabel(Theme.php(Dao.totalFundAvailable()));
        JTextField amt = field(row[1]), why = field(row[3]);
        DatePickerField due = new DatePickerField(id < 0 ? LocalDate.now().plusDays(30) : LocalDate.parse(row[2].toString()));
        ReceiptButton receipt = new ReceiptButton();
        String[] labels = {"Borrower", "Available funds", "Amount (PHP)", "Due date", "Purpose", "Receipt photo"};
        while (form(!Dao.admin ? "Submit Loan for Approval (5% monthly interest)" : id < 0 ? "New Loan (5% monthly interest)" : "Edit Loan",
                Dao.admin ? java.util.Arrays.copyOf(labels, 5) : labels, cb, available, amt, due, why, receipt)) try {
            Integer bid = null;
            for (java.util.Map.Entry<String, Integer> en : byName.entrySet())
                if (en.getKey().equalsIgnoreCase(cb.getText().trim())) { bid = en.getValue(); break; }
            if (bid == null) throw new Exception("Please pick a borrower from the suggestions.");
            double a = amount(amt.getText());
            LocalDate dueDate = due.getDate();
            if (id < 0 && dueDate.isBefore(LocalDate.now())) throw new Exception("The due date has already passed.");
            if (!Dao.admin) {
                Dao.submitLoan(bid, a, dueDate.toString(), why.getText().trim(), receipt.jpeg);
                msg("Sent to the admin. The loan counts once it is approved.");
            } else if (id < 0) Dao.addLoan(bid, a, dueDate.toString(), why.getText().trim());
            else {
                String reason = reason("Edit Loan", new BigDecimal(row[1].toString()).compareTo(BigDecimal.valueOf(a)) == 0 ? "Why is this loan changing?"
                        : "Change this loan to " + Theme.php(a) + "? Interest already charged on it is recalculated.");
                if (reason == null) return;
                Dao.updateLoan(id, bid, a, dueDate.toString(), why.getText().trim(), reason);
            }
            refreshAll();
            return;
        } catch (Exception e) { err(new Exception("Please check your input: " + e.getMessage())); }
    }

    void recordPayment() {
        int id = loans.selectedId();
        if (id < 0) { msg("Please select a loan from the table."); return; }
        Object[] info = Dao.loanInfo(id).get(0);
        BigDecimal left = ((BigDecimal) info[2]).subtract((BigDecimal) info[5]);
        if (((BigDecimal) info[2]).signum() <= 0) { msg("This loan is already fully paid."); return; }
        if (left.signum() <= 0) { msg("Unverified payments already cover this loan. " + (Dao.admin ? "Verify them" : "The admin can verify them") + " in Transaction Logs."); return; }
        JTextField amt = new JTextField(left.toPlainString()), ref = new JTextField(), cash = new JTextField();
        amt.setEditable(false);
        cash.putClientProperty("JTextField.placeholderText", "Leave blank if exact");
        JLabel preview = new JLabel(Theme.peso(BigDecimal.ZERO)), change = new JLabel(Theme.peso(BigDecimal.ZERO));
        DocumentListener typing = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { update(); }
            public void removeUpdate(DocumentEvent e) { update(); }
            public void changedUpdate(DocumentEvent e) { update(); }
            void update() {
                updateRemaining(preview, amt.getText(), left);
                try { updateRemaining(change, amt.getText(), BigDecimal.valueOf(amount(cash.getText().isBlank() ? amt.getText() : cash.getText()))); }
                catch (Exception e) { change.setText("Enter an amount"); }
            }
        };
        amt.getDocument().addDocumentListener(typing);
        cash.getDocument().addDocumentListener(typing);
        JComboBox<String> type = new JComboBox<>(new String[]{"Full payment", "Partial payment"});
        type.addActionListener(e -> {
            boolean partial = type.getSelectedIndex() == 1;
            amt.setText(partial ? "" : left.toPlainString());
            amt.setEditable(partial);
            if (partial) amt.requestFocusInWindow();
        });
        JComboBox<String> m = new JComboBox<>(new String[]{"CASH", "GCASH"});
        m.addActionListener(e -> {
            cash.setEnabled("CASH".equals(m.getSelectedItem()));
            if (!cash.isEnabled()) cash.setText("");
        });
        JCheckBox ok = new JCheckBox("Yes, I have seen the receipt / cash");
        String[] labels = {"Payment type", "Amount (PHP)", "Left to pay after this", "Method", "Cash received (PHP)", "Change", "GCash reference no.", "Verified?"};
        int saved = -1;
        BigDecimal given = null;
        while (saved < 0) try {
            if (!form(Dao.admin ? "Record Payment" : "Submit Payment for Approval",
                    Dao.admin ? labels : java.util.Arrays.copyOf(labels, 7), type, amt, preview, m, cash, change, ref, ok)) return;
            double v = amount(amt.getText());
            if (type.getSelectedIndex() == 1 && BigDecimal.valueOf(v).compareTo(left) >= 0)
                throw new Exception("A partial payment must be less than " + Theme.php(left) + ". Choose Full payment to pay everything.");
            String method = (String) m.getSelectedItem();
            if (method.equals("GCASH")) {
                if (ref.getText().isBlank()) throw new Exception("GCash reference number is required.");
                if (Dao.admin && !ok.isSelected()) throw new Exception("Verify the GCash receipt first, then tick 'Verified'.");
            }
            given = cash.getText().isBlank() ? null : BigDecimal.valueOf(amount(cash.getText()));
            if (given != null && given.compareTo(BigDecimal.valueOf(v)) < 0)
                throw new Exception("The cash received is less than the amount being paid. Choose Partial payment if they cannot pay everything.");
            Object[] options = {"Confirm Payment", "Go Back"};
            if (JOptionPane.showOptionDialog(this, "Borrower: " + info[0] + "\nAmount: " + Theme.php(v) + " (" + method + ")"
                    + (method.equals("GCASH") ? "\nReference no.: " + ref.getText().trim() : "")
                    + (given == null ? "" : "\nCash received: " + Theme.php(given) + "\nChange to give: " + change.getText())
                    + "\nLeft to pay after this: " + preview.getText() + "\n\nIs this correct?",
                    "Confirm Payment", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[1]) != 0) continue;
            saved = Dao.admin ? Dao.addPayment(id, v, method, ref.getText().trim(), ok.isSelected(), who, given)
                    : Dao.submitPayment(id, v, method, ref.getText().trim(), given);
        } catch (Exception e) { err(e); }
        // Outside the loop: an error from here on must not reopen the form, or the payment could be entered twice.
        try {
            refreshAll();   // balance recalculates instantly (computed in the database view)
            showReceipt(Dao.admin ? Dao.paymentSlip(saved, given) : Dao.requestSlip(saved), (Dao.admin ? "Payment #" : "Request #") + saved,
                    !Dao.admin ? "Sent to the admin. The balance goes down once it is approved."
                    : ok.isSelected() ? "Payment saved." : "Saved as unverified. The balance goes down once you verify it in Transaction Logs.");
        } catch (RuntimeException e) { err(e); }
    }

    // ---------------- Receipts ----------------
    private static JLabel picture(ReceiptSlip slip) {
        return new JLabel(new Icon() {
            public int getIconWidth() { return ReceiptSlip.W * 3 / 2; }
            public int getIconHeight() { return ReceiptSlip.H * 3 / 2; }
            public void paintIcon(java.awt.Component c, Graphics g, int x, int y) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                g2.translate(x, y);
                g2.scale(1.5, 1.5);
                slip.paint(g2);
                g2.dispose();
            }
        });
    }

    /** Stays open after printing or saving, so that both can be done or tried again. */
    private void showReceipt(ReceiptSlip slip, String record, String text) {
        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.add(new JLabel(text), BorderLayout.NORTH);
        p.add(picture(slip), BorderLayout.CENTER);
        Object[] options = {"Print Receipt", "Save as PDF", "Close"};
        int choice;
        while ((choice = JOptionPane.showOptionDialog(this, p, "Receipt " + slip.no(), JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE,
                null, options, options[0])) == 0 || choice == 1) exportReceipt(slip, record, choice == 0);
    }

    private void exportReceipt(ReceiptSlip slip, String record, boolean print) {
        String done = print ? "Printed the receipt" : "Saved the receipt as PDF";
        try {
            if (print) {
                if (!slip.print()) return;
            } else {
                JFileChooser pick = new JFileChooser();
                pick.setFileFilter(new FileNameExtensionFilter("PDF", "pdf"));
                pick.setSelectedFile(new java.io.File("Receipt " + slip.no() + ".pdf"));
                if (pick.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
                java.io.File f = pick.getSelectedFile();
                if (!f.getName().toLowerCase(Locale.ROOT).endsWith(".pdf")) f = new java.io.File(f.getPath() + ".pdf");
                if (f.exists() && JOptionPane.showConfirmDialog(this, f.getName() + " already exists. Replace it?", "Save as PDF",
                        JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
                slip.save(f);
            }
        } catch (java.io.IOException | java.awt.print.PrinterException e) {
            Dao.logExport(record, done, e);
            err(new Exception((print ? "Could not print the receipt: " : "Could not save the receipt: ") + e.getMessage()));
            return;
        }
        try { Dao.logExport(record, done, null); } catch (RuntimeException e) { err(e); }
        if (!print) msg("Receipt saved.");
    }

    // ---------------- Approvals ----------------
    /** Form field that selects or captures a receipt photo. */
    private class ReceiptButton extends JPanel {
        byte[] jpeg;

        ReceiptButton() {
            super(new FlowLayout(FlowLayout.LEFT, 6, 0));
            setOpaque(false);
            JButton choose = Theme.btn("Choose a file...", Theme.GREEN);
            JButton camera = Theme.btn("Take a picture", Theme.INDIGO);
            for (JButton button : new JButton[]{choose, camera}) {
                button.setFont(Theme.sans(Font.BOLD, 12f));
                button.setMargin(new java.awt.Insets(4, 8, 4, 8));
                add(button);
            }
            choose.addActionListener(e -> {
                JFileChooser pick = new JFileChooser();
                pick.setFileFilter(new FileNameExtensionFilter("Photos (JPG, PNG)", "jpg", "jpeg", "png"));
                if (pick.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
                try {
                    jpeg = Receipt.read(pick.getSelectedFile());
                    choose.setText(pick.getSelectedFile().getName());
                    choose.setToolTipText(pick.getSelectedFile().getName());
                    camera.setText("Take a picture");
                } catch (java.io.IOException ex) { err(ex); }
            });
            camera.addActionListener(e -> captureFromCamera(choose, camera));
        }

        private void captureFromCamera(JButton choose, JButton camera) {
            Webcam webcam;
            try {
                webcam = Webcam.getDefault();
            } catch (WebcamException ex) {
                err(ex);
                return;
            }
            if (webcam == null) {
                err(new Exception("No camera was detected. Connect or enable a webcam and try again."));
                return;
            }

            WebcamPanel preview = new WebcamPanel(webcam);
            preview.setPreferredSize(new Dimension(640, 480));
            preview.setFPSDisplayed(false);
            preview.setImageSizeDisplayed(false);
            preview.setDisplayDebugInfo(false);
            preview.setMirrored(true);

            JLabel status = new JLabel("Starting camera...");
            JButton take = Theme.btn("Capture", Theme.GREEN);
            JButton cancel = Theme.btn("Cancel", Theme.MUTED);
            take.setEnabled(false);

            JPanel content = new JPanel(new BorderLayout(0, 10));
            content.setBorder(new EmptyBorder(12, 12, 12, 12));
            content.add(preview, BorderLayout.CENTER);
            JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            actions.add(take);
            actions.add(cancel);
            JPanel footer = new JPanel(new BorderLayout(10, 0));
            footer.add(status, BorderLayout.CENTER);
            footer.add(actions, BorderLayout.EAST);
            content.add(footer, BorderLayout.SOUTH);

            JDialog dialog = new JDialog(MainFrame.this, "Take receipt picture", true);
            dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
            dialog.setContentPane(content);
            dialog.pack();
            dialog.setLocationRelativeTo(MainFrame.this);

            int[] waitTicks = {0};
            javax.swing.Timer ready = new javax.swing.Timer(250, null);
            ready.addActionListener(e -> {
                if (webcam.isOpen()) {
                    take.setEnabled(true);
                    status.setText("Camera ready.");
                    ready.stop();
                } else if (++waitTicks[0] >= 40) {
                    status.setText("Camera unavailable. Check its connection or permissions.");
                    ready.stop();
                }
            });
            take.addActionListener(e -> {
                BufferedImage image = webcam.getImage();
                if (image == null) {
                    status.setText("Waiting for a camera image. Try again in a moment.");
                    return;
                }
                try {
                    jpeg = Receipt.encode(image);
                    choose.setText("Photo captured");
                    choose.setToolTipText("Photo captured from camera");
                    camera.setText("Retake picture");
                    dialog.dispose();
                } catch (java.io.IOException ex) {
                    err(ex);
                }
            });
            cancel.addActionListener(e -> dialog.dispose());
            try {
                ready.start();
                dialog.setVisible(true);
            } catch (WebcamException ex) {
                err(ex);
            } finally {
                ready.stop();
                preview.stop();
            }
        }
    }

    /** Shows the receipt; the admin can approve or reject a request that is still waiting. */
    void reviewRequest() {
        int id = approvals.selectedId();
        if (id < 0) { msg("Please select a request first."); return; }
        try {
            Object[] r = null;
            for (Object[] x : Dao.requests()) if (((Number) x[0]).intValue() == id) r = x;
            if (r == null) throw new IllegalArgumentException("This request no longer exists.");
            JPanel p = new JPanel(new BorderLayout(0, 10));
            JTextArea text = new JTextArea(r[3] + " of " + Theme.php(r[4]) + "\n" + r[6] + "\nSubmitted by " + r[5] + ", " + DataPage.Cells.shown(r[1]), 5, 0);   // 5 rows: leaves room for details that wrap
            text.setEditable(false);
            text.setOpaque(false);
            text.setLineWrap(true);
            text.setWrapStyleWord(true);
            p.add(text, BorderLayout.NORTH);
            byte[] jpeg = Dao.receipt(id);
            ReceiptSlip slip = jpeg.length == 0 ? Dao.requestSlip(id) : null;   // payments have no photo, except old ones
            if (slip != null) p.add(picture(slip), BorderLayout.CENTER);
            else {
                ImageIcon image = new ImageIcon(jpeg);
                if (image.getIconWidth() > 800) image = new ImageIcon(image.getImage().getScaledInstance(800, -1, java.awt.Image.SCALE_SMOOTH));
                JScrollPane photo = new JScrollPane(new JLabel(image));
                photo.setPreferredSize(new Dimension(840, 440));
                photo.getVerticalScrollBar().setUnitIncrement(24);
                p.add(photo, BorderLayout.CENTER);
            }
            List<String> options = new java.util.ArrayList<>();
            if (Dao.admin && "PENDING".equals(r[2])) options.addAll(List.of("Approve", "Reject"));
            if (slip != null) options.addAll(List.of("Print Receipt", "Save as PDF"));
            options.add("Close");
            String choice;
            while (true) {
                int i = JOptionPane.showOptionDialog(this, p, "Request #" + id, JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE,
                        null, options.toArray(), "Close");
                choice = i < 0 ? "Close" : options.get(i);
                if (!choice.equals("Print Receipt") && !choice.equals("Save as PDF")) break;
                exportReceipt(slip, "Request #" + id, choice.equals("Print Receipt"));
            }
            if (choice.equals("Close")) return;
            if (choice.equals("Approve")) Dao.approveRequest(id);
            else {
                String why = reason("Reject Request", "Why is this request rejected? The staff member will see the reason.");
                if (why == null) return;
                Dao.rejectRequest(id, why);
            }
            refreshAll();
        } catch (RuntimeException e) { err(e); }
    }

    void addStaff() {
        JTextField user = new JTextField(), name = new JTextField();
        JPasswordField a = new JPasswordField(), b = new JPasswordField();
        name.putClientProperty("JTextField.placeholderText", "Vice President");
        while (form("New Staff Login", new String[]{"Username", "Name or position", "Password", "Confirm password"}, user, name, a, b)) try {
            if (!new String(a.getPassword()).equals(new String(b.getPassword()))) throw new Exception("The passwords do not match.");
            Dao.addStaff(user.getText().trim(), name.getText().trim(), new String(a.getPassword()));
            refreshAll();
            msg("Staff login created. They can submit loans and payments for your approval.");
            return;
        } catch (Exception e) { err(e); }
    }

    void notifySelected() {
        int id = loans.selectedId();
        if (id < 0) { msg("Please select a loan from the table."); return; }
        new Thread(() -> {
            String r = Reminder.notifyLoan(id, "MANUAL");
            SwingUtilities.invokeLater(() -> { refreshAll(); JOptionPane.showMessageDialog(this, r, "Notification", JOptionPane.INFORMATION_MESSAGE); });
        }).start();
    }

    /** Offline nga backup: i-copy ang mensahe, i-paste sa Messenger/text */
    void copyMessage() {
        int id = loans.selectedId();
        if (id < 0) { msg("Please select a loan from the table."); return; }
        String m = Reminder.draft(id);
        if (m == null) { msg("This loan is already fully paid."); return; }
        try { Dao.log("EXPORT", "Loan #" + id, "Copied the reminder message"); } catch (RuntimeException e) { err(e); return; }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(m), null);
        JTextArea ta = new JTextArea(m, 5, 40);
        ta.setLineWrap(true);
        ta.setWrapStyleWord(true);
        ta.setEditable(false);
        JOptionPane.showMessageDialog(this, new JScrollPane(ta), "Message copied - paste it into Messenger or a text", JOptionPane.INFORMATION_MESSAGE);
    }

    /** Lets the user choose one of these payments; null if cancelled. */
    private Object[] pickPayment(List<Object[]> all, String title, String text) {
        JComboBox<String> pick = new JComboBox<>();
        for (Object[] p : all) pick.addItem(label(p));
        JPanel box = new JPanel(new BorderLayout(0, 10));
        box.add(new JLabel(text), BorderLayout.NORTH);
        box.add(pick, BorderLayout.CENTER);
        Object[] options = {title, "Cancel"};
        return JOptionPane.showOptionDialog(this, box, title, JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
                null, options, options[1]) == 0 ? all.get(pick.getSelectedIndex()) : null;
    }
    private static String label(Object[] p) {
        return "#" + p[0] + "  " + p[1] + "  " + Theme.php(p[2]) + "  " + p[3] + "  " + DataPage.Cells.shown(p[7]);
    }

    void verifyPayment() {
        try {
            List<Object[]> waiting = Dao.payments();
            waiting.removeIf(p -> "YES".equals(p[5]));
            if (waiting.isEmpty()) { msg("There are no payments waiting to be verified."); return; }
            Object[] p = pickPayment(waiting, "Verify Payment", "Choose the payment you have received. The loan balance will go down.");
            if (p == null) return;
            Dao.verifyPayment(((Number) p[0]).intValue());
            refreshAll();
        } catch (RuntimeException e) { err(e); }
    }

    void deletePayment() {
        try {
            List<Object[]> all = Dao.payments();
            if (all.isEmpty()) { msg("There are no payments to delete."); return; }
            Object[] p = pickPayment(all, "Delete Payment", "Choose the payment to delete. If it was verified, the loan balance will increase again.");
            if (p == null) return;
            String why = reason("Delete Payment", "Delete " + label(p) + "?");
            if (why == null) return;
            Dao.deletePayment(((Number) p[0]).intValue(), why);
            refreshAll();
        } catch (RuntimeException e) { err(e); }
    }
}
