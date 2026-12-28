package utangpal;


import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.RenderingHints;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;

public class LoginFrame extends JFrame {
    public LoginFrame() {
        super("PautangPal - Login");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(920, 560);
        setLocationRelativeTo(null);
        setResizable(false);
        ImageIcon win = Theme.logo(64);
        if (win != null) setIconImage(win.getImage());

        // ---------- wala: gradient + logo + brand ----------
        JPanel left = new JPanel(new GridBagLayout()) {
            protected void paintComponent(Graphics g) { Theme.paintBrandBg(g, getWidth(), getHeight(), true); }
        };
        JPanel badge = new JPanel() {                                           // logo nga naay humok nga halo
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(new Color(255, 255, 255, 34));
                g2.fillOval(0, 0, getWidth(), getHeight());
                g2.setColor(new Color(255, 255, 255, 60));
                g2.drawOval(0, 0, getWidth() - 1, getHeight() - 1);
                Icon logo = Theme.logoIcon(168);
                if (logo != null) logo.paintIcon(this, g2, (getWidth() - 168) / 2, (getHeight() - 168) / 2);
                g2.dispose();
            }
        };
        badge.setOpaque(false);
        badge.setPreferredSize(new Dimension(198, 198));
        badge.setMaximumSize(new Dimension(198, 198));
        badge.setAlignmentX(0.5f);

        JLabel brand = new JLabel("PautangPal");
        brand.setFont(Theme.serif(Font.BOLD, 44f));
        brand.setForeground(Color.WHITE);
        brand.setAlignmentX(0.5f);

        JPanel rule = new JPanel();
        rule.setBackground(Theme.GOLD);
        rule.setPreferredSize(new Dimension(64, 3));
        rule.setMaximumSize(new Dimension(64, 3));
        rule.setAlignmentX(0.5f);

        JLabel tag = new JLabel("JPCS-OCC  LENDING LEDGER");
        tag.setFont(Theme.tracked(tag.getFont().deriveFont(Font.BOLD, 13f), 0.2f));
        tag.setForeground(Theme.MINT);
        tag.setAlignmentX(0.5f);

        JLabel sub = new JLabel("Student Loan and Interest Tracking System");
        sub.setFont(sub.getFont().deriveFont(Font.PLAIN, 13f));
        sub.setForeground(new Color(255, 255, 255, 200));
        sub.setAlignmentX(0.5f);

        JPanel stack = new JPanel();
        stack.setOpaque(false);
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        stack.add(badge);
        stack.add(Box.createVerticalStrut(22));
        stack.add(brand);
        stack.add(Box.createVerticalStrut(12));
        stack.add(rule);
        stack.add(Box.createVerticalStrut(14));
        stack.add(tag);
        stack.add(Box.createVerticalStrut(8));
        stack.add(sub);
        left.add(stack);

        // ---------- tuo: form ----------
        JTextField user = new JTextField();
        user.putClientProperty("JTextField.placeholderText", "Username");
        JPasswordField pass = new JPasswordField();
        pass.putClientProperty("JTextField.placeholderText", "Password");
        pass.putClientProperty("JPasswordField.showRevealButton", true);
        JButton go = Theme.btn("Login", Theme.INDIGO);
        go.setFont(go.getFont().deriveFont(Font.BOLD, 15f));

        JLabel title = new JLabel("Welcome back!");
        title.setFont(Theme.script(32f));
        title.setForeground(Theme.NAVY);
        JLabel hint = new JLabel("Sign in to manage the JPCS-OCC lending ledger.");
        hint.setForeground(Color.GRAY);
        JLabel foot = new JLabel("<html><div style='text-align:center'>Junior Philippine Computer Society<br>EVSU Ormoc Campus Chapter</div></html>");
        foot.setHorizontalAlignment(SwingConstants.CENTER);
        foot.setFont(foot.getFont().deriveFont(Font.PLAIN, 11f));
        foot.setForeground(new Color(0x9CA3AF));

        JPanel right = new JPanel();
        right.setLayout(new BoxLayout(right, BoxLayout.Y_AXIS));
        right.setBorder(new EmptyBorder(30, 54, 26, 54));
        right.setBackground(Color.WHITE);
        right.add(Box.createVerticalGlue());
        for (JComponent c : new JComponent[]{title, hint}) { c.setAlignmentX(0f); right.add(c); right.add(Box.createVerticalStrut(6)); }
        right.add(Box.createVerticalStrut(22));
        for (JComponent c : new JComponent[]{user, pass, go}) {
            c.setAlignmentX(0f);
            c.setPreferredSize(new Dimension(300, 46));
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));
            right.add(c);
            right.add(Box.createVerticalStrut(14));
        }

        JLabel loginFeedback = new JLabel(" ");
        loginFeedback.setFont(Theme.sans(Font.PLAIN, 12f));
        loginFeedback.setForeground(new Color(0xB91C1C));
        loginFeedback.setAlignmentX(0f);
        right.add(loginFeedback);
        
        JButton forgot = new JButton("Forgot password?");
        forgot.putClientProperty("JButton.buttonType", "borderless");
        forgot.setForeground(Theme.INDIGO);
        forgot.setFont(Theme.sans(Font.BOLD, 13f));
        forgot.setMargin(new java.awt.Insets(2, 0, 2, 0));
        forgot.setFocusPainted(false);
        forgot.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        forgot.setAlignmentX(0f);
        forgot.addActionListener(e -> forgotPassword(user.getText().trim()));
        right.add(forgot);
        

        

        right.add(Box.createVerticalGlue());
        JPanel footBox = new JPanel(new BorderLayout());
        footBox.setOpaque(false);
        footBox.setAlignmentX(0f);
        footBox.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        footBox.add(foot, BorderLayout.CENTER);
        right.add(footBox);

        JPanel root = new JPanel(new GridLayout(1, 2));
        root.add(left);
        root.add(right);
        setContentPane(root);
        getRootPane().setDefaultButton(go);

        go.addActionListener(e -> {
            loginFeedback.setText(" ");
            try {
                Dao.LoginResult result = Dao.loginWithCooldown(user.getText().trim(), new String(pass.getPassword()));
                if (result.status() == Dao.LoginStatus.SUCCESS) {
                    dispose();
                    new MainFrame(Dao.actor).setVisible(true);
                } else if (result.status() == Dao.LoginStatus.LOCKED) {
                    loginFeedback.setText("This account is temporarily locked. Try again in "
                            + formatCooldown(result.retryAfterSeconds()) + ".");
                    pass.setText("");
                } else {
                    loginFeedback.setText("Incorrect username or password.");
                    pass.setText("");
                }
            } catch (RuntimeException ex) {
                if (String.valueOf(ex.getMessage()).contains("Unknown column 'role'")) {
                    JOptionPane.showMessageDialog(this,
                            "<html>The database needs the treasurer and audit update.<br>"
                                    + "Back it up, then in phpMyAdmin run <b>database/add_treasurer_audit.sql</b> once.<br>"
                                    + "Do not rerun utangpal.sql: it erases all saved data.</html>",
                            "Database update required", JOptionPane.ERROR_MESSAGE);
                } else if (String.valueOf(ex.getMessage()).contains("Unknown column 'user_id'")) {
                    JOptionPane.showMessageDialog(this,
                            "<html>The database needs the audit log update.<br>"
                                    + "Back it up, then in phpMyAdmin run <b>database/upgrade_audit_log.sql</b> once.<br>"
                                    + "Do not rerun utangpal.sql: it erases all saved data.</html>",
                            "Database update required", JOptionPane.ERROR_MESSAGE);
                } else if (String.valueOf(ex.getMessage()).contains("Unknown column 'pending'")) {
                    JOptionPane.showMessageDialog(this,
                            "<html>The database needs the payment verification update.<br>"
                                    + "Back it up, then in phpMyAdmin run <b>database/add_payment_verification.sql</b> once.<br>"
                                    + "Do not rerun utangpal.sql: it erases all saved data.</html>",
                            "Database update required", JOptionPane.ERROR_MESSAGE);
                } else if (String.valueOf(ex.getMessage()).contains("approval_requests' doesn't exist")
                        || String.valueOf(ex.getMessage()).contains("Funds are not unified")) {
                    JOptionPane.showMessageDialog(this,
                            "<html>The database needs the staff approval and unified funds update.<br>"
                                    + "Back it up, then in phpMyAdmin run <b>database/add_staff_approval.sql</b> once.<br>"
                                    + "Do not rerun utangpal.sql: it erases all saved data.</html>",
                            "Database update required", JOptionPane.ERROR_MESSAGE);
                } else if (isMissingLoginCooldownSchema(ex)) {
                    JOptionPane.showMessageDialog(this,
                            "<html>The database is missing the login cooldown columns.<br>"
                                    + "In phpMyAdmin, run <b>database/add_login_cooldown.sql</b> on the utangpal database.<br>"
                                    + "Do not rerun utangpal.sql on an existing database.</html>",
                            "Database update required", JOptionPane.ERROR_MESSAGE);
                } else {
                    JOptionPane.showMessageDialog(this, "Database error: " + ex.getMessage()
                                    + "\nPlease check that MySQL is running in XAMPP.",
                            "Error", JOptionPane.ERROR_MESSAGE);
                }
            }
        });
        
    }

    private static String formatCooldown(int seconds) {
        int minutes = (seconds + 59) / 60;
        if (minutes > 0) return minutes + (minutes == 1 ? " minute" : " minutes");
        return seconds + (seconds == 1 ? " second" : " seconds");
    }

    private static boolean isMissingLoginCooldownSchema(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            String message = cause.getMessage();
            if (message != null && message.contains("Unknown column")
                    && (message.contains("login_failed_attempts") || message.contains("login_locked_until"))) {
                return true;
            }
        }
        return false;
    }

    void forgotPassword(String prefill) {
        Object[] methods = {"Email reset code", "Offline recovery questions", "Cancel"};
        int method = JOptionPane.showOptionDialog(this,
                "Choose how to verify your account. Recovery questions need no internet, but still require a connection to the MySQL server.",
                "Forgot password", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
                null, methods, methods[0]);
        if (method == 0) requestEmailReset(prefill);
        else if (method == 1) recoverWithQuestions(prefill);
    }

    /** Emails a code in the background so the login window remains responsive. */
    void requestEmailReset(String prefill) {
        JTextField u = new JTextField(prefill);
        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.add(new JLabel("<html>Enter your username and we'll email a 6-digit<br>code to the address on file.</html>"), BorderLayout.NORTH);
        p.add(u, BorderLayout.CENTER);
        p.setPreferredSize(new Dimension(360, 90));
        if (JOptionPane.showConfirmDialog(this, p, "Forgot password", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        final String name = u.getText().trim();
        if (name.isEmpty()) { JOptionPane.showMessageDialog(this, "Please enter your username.", "Forgot password", JOptionPane.WARNING_MESSAGE); return; }
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new Thread(() -> {
            String err = null;
            try { PasswordReset.start(name); } catch (Exception ex) { err = ex.getMessage(); }
            final String fe = err;
            SwingUtilities.invokeLater(() -> {
                setCursor(Cursor.getDefaultCursor());
                if (fe != null) JOptionPane.showMessageDialog(this, fe, "Forgot password", JOptionPane.WARNING_MESSAGE);
                else enterCode(name);
            });
        }).start();
    }

    void recoverWithQuestions(String prefill) {
        String entered = JOptionPane.showInputDialog(this, "Username for offline recovery:", prefill);
        if (entered == null) return;
        String username = entered.trim();
        if (username.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Please enter your username.", "Offline recovery", JOptionPane.WARNING_MESSAGE);
            return;
        }

        java.util.List<String> questions;
        try {
            questions = Dao.recoveryQuestions(username);
        } catch (RuntimeException e) {
            JOptionPane.showMessageDialog(this, "Could not load recovery questions: " + e.getMessage(),
                    "Offline recovery", JOptionPane.ERROR_MESSAGE);
            return;
        }
        if (questions.size() != 3) {
            JOptionPane.showMessageDialog(this,
                    "No recovery questions are configured for this account. If you can sign in, set them in Recovery Settings.",
                    "Offline recovery", JOptionPane.WARNING_MESSAGE);
            return;
        }

        JPasswordField[] answers = {new JPasswordField(), new JPasswordField(), new JPasswordField()};
        JPasswordField newPassword = new JPasswordField(), confirmPassword = new JPasswordField();
        JPanel grid = new JPanel(new GridLayout(5, 2, 10, 10));
        for (int i = 0; i < 3; i++) {
            grid.add(new JLabel("<html><body style='width:230px'>" + escapeHtml(questions.get(i)) + "</body></html>"));
            grid.add(answers[i]);
        }
        grid.add(new JLabel("New password"));
        grid.add(newPassword);
        grid.add(new JLabel("Confirm new password"));
        grid.add(confirmPassword);
        grid.setPreferredSize(new Dimension(520, 240));

        while (JOptionPane.showConfirmDialog(this, grid, "Offline password recovery",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                String np = new String(newPassword.getPassword());
                if (np.length() < 8) throw new Exception("Password must be at least 8 characters.");
                if (!np.equals(new String(confirmPassword.getPassword()))) throw new Exception("The new passwords do not match.");
                String[] responses = new String[3];
                for (int i = 0; i < 3; i++) responses[i] = new String(answers[i].getPassword());
                if (!Dao.resetPasswordWithRecovery(username, responses, np)) {
                    throw new Exception("The answers did not match. All three answers are required. Five failed attempts lock recovery for 15 minutes.");
                }
                JOptionPane.showMessageDialog(this, "Password changed. You can now log in.",
                        "Offline recovery", JOptionPane.INFORMATION_MESSAGE);
                return;
            } catch (IllegalStateException e) {
                JOptionPane.showMessageDialog(this, e.getMessage(), "Offline recovery", JOptionPane.WARNING_MESSAGE);
                return;
            } catch (Exception e) {
                JOptionPane.showMessageDialog(this, e.getMessage(), "Offline recovery", JOptionPane.WARNING_MESSAGE);
            }
        }
    }

    private static String escapeHtml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

/** Step 2: code + new password. */
    void enterCode(String name) {
        JTextField code = new JTextField();
        JPasswordField a = new JPasswordField(), b = new JPasswordField();
        JPanel grid = new JPanel(new GridLayout(3, 2, 10, 10));
        grid.add(new JLabel("6-digit code"));
        grid.add(code);
        grid.add(new JLabel("New password"));
        grid.add(a);
        grid.add(new JLabel("Confirm new password"));
        grid.add(b);
        JPanel p = new JPanel(new BorderLayout(0, 12));
        p.add(new JLabel("<html>A code was sent to " + PasswordReset.sentTo() + ".<br>It expires in 10 minutes.</html>"), BorderLayout.NORTH);
        p.add(grid, BorderLayout.CENTER);
        p.setPreferredSize(new Dimension(420, 170));
        while (JOptionPane.showConfirmDialog(this, p, "Reset password", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                String np = new String(a.getPassword());
                if (np.length() < 8) throw new Exception("Password must be at least 8 characters.");
                if (!np.equals(new String(b.getPassword()))) throw new Exception("The new passwords do not match.");
                PasswordReset.reset(name, code.getText(), np);
                JOptionPane.showMessageDialog(this, "Password changed. You can now log in.", "Reset password", JOptionPane.INFORMATION_MESSAGE);
                return;
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), "Reset password", JOptionPane.WARNING_MESSAGE);
                if (!PasswordReset.pending()) return;   // code expired / too many tries: start over
            }
        }
    }
}
