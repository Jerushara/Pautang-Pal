package utangpal;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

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
            try {
                if (Dao.login(user.getText().trim(), new String(pass.getPassword()))) {
                    dispose();
                    new MainFrame(user.getText().trim()).setVisible(true);
                } else JOptionPane.showMessageDialog(this, "Incorrect username or password.", "Login", JOptionPane.WARNING_MESSAGE);
            } catch (RuntimeException ex) {
                JOptionPane.showMessageDialog(this, "Database error: " + ex.getMessage() + "\nPlease check that MySQL is running in XAMPP.",
                        "Error", JOptionPane.ERROR_MESSAGE);
            }
        });
    }
}
