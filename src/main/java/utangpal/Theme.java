package utangpal;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.font.TextAttribute;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;

public class Theme {

    public static final Color NAVY = new Color(0x064E3B), INDIGO = new Color(0x065F46), GREEN = new Color(0x16A34A),
            RED = new Color(0xDC2626), AMBER = new Color(0xD97706), BG = new Color(0xF3F5F4), CARD = Color.WHITE,
            GOLD = new Color(0xF2B01E), MINT = new Color(0x6EE7B7), INK = new Color(0x111827),
            MUTED = new Color(0x6B7280), LINE = new Color(0xE5E7EB), STRIP = new Color(0xF9FAF8);

    /**
     * INDIGO = solid primary. RED = red outline. GREEN = green outline.
     * Anything else = neutral outline.
     */
    public static JButton btn(String text, Color c) {
        JButton b = new JButton(text);
        b.setFont(sans(Font.BOLD, 13f));
        b.setFocusPainted(false);
        b.setMargin(new Insets(8, 16, 8, 16));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        String style;
        if (c.equals(INDIGO)) {
            style = "background:#065F46; foreground:#FFFFFF; borderWidth:0; hoverBackground:#047857; pressedBackground:#064E3B; arc:12";
        } else if (c.equals(RED)) {
            style = "background:#FFFFFF; foreground:#B91C1C; borderColor:#FCA5A5; borderWidth:1; hoverBackground:#FEF2F2; pressedBackground:#FEE2E2; arc:12";
        } else if (c.equals(GREEN)) {
            style = "background:#FFFFFF; foreground:#047857; borderColor:#6EE7B7; borderWidth:1; hoverBackground:#ECFDF5; pressedBackground:#D1FAE5; arc:12";
        } else {
            style = "background:#FFFFFF; foreground:#374151; borderColor:#D1D5DB; borderWidth:1; hoverBackground:#F3F4F6; pressedBackground:#E5E7EB; arc:12";
        }
        b.putClientProperty("FlatLaf.style", style);
        return b;
    }

    /**
     * Buttons that sit on the green sidebar. strong = white solid, otherwise
     * translucent.
     */
    public static JButton sideBtn(String text, boolean strong) {
        JButton b = new JButton(text);
        b.setFont(sans(Font.BOLD, 13f));
        b.setFocusPainted(false);
        b.setMargin(new Insets(8, 16, 8, 16));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.putClientProperty("FlatLaf.style", strong
                ? "background:#FFFFFF; foreground:#064E3B; borderWidth:0; hoverBackground:#ECFDF5; pressedBackground:#D1FAE5; arc:12"
                : "background:#FFFFFF24; foreground:#FFFFFF; borderColor:#FFFFFF40; borderWidth:1; hoverBackground:#FFFFFF38; pressedBackground:#FFFFFF4D; arc:12");
        return b;
    }

    /**
     * Gradient + humok nga mga lingin: gigamit sa login (wala) ug sa sidebar,
     * aron parehas ang design.
     */
    public static void paintBrandBg(Graphics g, int w, int h, boolean goldRing) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setPaint(new GradientPaint(0, 0, NAVY, w, h, new Color(0x047857)));
        g2.fillRect(0, 0, w, h);
        g2.setColor(new Color(255, 255, 255, 13));
        g2.fillOval(-110, -110, 340, 340);
        g2.fillOval(w - 190, h - 200, 380, 380);
        if (goldRing) {
            g2.setStroke(new BasicStroke(2f));
            g2.setColor(new Color(0xF2, 0xB0, 0x1E, 70));
            g2.drawOval(w - 120, 36, 150, 150);
        }
        g2.dispose();
    }

    // ---------------- fonts ----------------
    private static Set<String> families;

    private static String pick(String... names) {
        if (families == null) {
            families = new HashSet<>(Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        }
        for (String n : names) {
            if (families.contains(n)) {
                return n;
            }
        }
        return null;
    }

    /** Clean sans for titles, tables, buttons. Poppins if installed, else Inter, else Segoe UI. */
    public static Font sans(int style, float size) {
        String n = pick("Poppins", "Inter", "Segoe UI", "Helvetica Neue", "Arial");
        return new Font(n != null ? n : Font.SANS_SERIF, style, 1).deriveFont(size);
    }

    /**
     * Elegant serif for titles and the brand name (Georgia sa Windows).
     */
    public static Font serif(int style, float size) {
        String n = pick("Georgia", "Palatino Linotype", "Cambria", "Book Antiqua", "Gelasio", "Caladea");
        return new Font(n != null ? n : Font.SERIF, style, 1).deriveFont(size);
    }

    /**
     * Calligraphy / handwriting font (Segoe Script sa Windows 10/11); balik sa
     * italic serif kung wala.
     */
    public static Font script(float size) {
        String n = pick("Segoe Script", "Lucida Handwriting", "Monotype Corsiva", "Brush Script MT", "Z003", "URW Chancery L");
        return n != null ? new Font(n, Font.PLAIN, 1).deriveFont(size) : serif(Font.ITALIC, size);
    }

    /**
     * Letter-spaced text, e.g. tracked(font, 0.15f) for small uppercase
     * captions.
     */
    public static Font tracked(Font f, float tracking) {
        Map<TextAttribute, Object> m = new HashMap<>();
        m.put(TextAttribute.TRACKING, tracking);
        return f.deriveFont(m);
    }

    // ---------------- logo ----------------
    /**
     * JPCS logo (src/main/resources/jpcs_logo.png) scaled to size x size; null
     * kung wala makit-i.
     */
    public static ImageIcon logo(int size) {
        java.net.URL u = Theme.class.getResource("/jpcs_logo.png");
        if (u == null) {
            return null;
        }
        return new ImageIcon(new ImageIcon(u).getImage().getScaledInstance(size, size, Image.SCALE_SMOOTH));
    }

    private static java.awt.image.BufferedImage logoSrc;

    private static java.awt.image.BufferedImage logoSource() {
        if (logoSrc == null) {
            try (java.io.InputStream in = Theme.class.getResourceAsStream("/jpcs_logo.png")) {
                if (in != null) {
                    logoSrc = javax.imageio.ImageIO.read(in);
                }
            } catch (java.io.IOException ignored) {
            }
        }
        return logoSrc;
    }

    /**
     * Klaro nga logo: gi-resize sa mga lakang para sa tinuod nga pixels sa
     * screen (okay pud sa 125%/150% Windows scaling).
     */
    public static Icon logoIcon(int size) {
        final java.awt.image.BufferedImage src = logoSource();
        if (src == null) {
            return null;
        }
        return new Icon() {
            java.awt.image.BufferedImage cache;
            int cachePx;

            public int getIconWidth() {
                return size;
            }

            public int getIconHeight() {
                return size;
            }

            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                int px = Math.max(1, (int) Math.round(size * g2.getTransform().getScaleX()));
                if (cache == null || cachePx != px) {
                    java.awt.image.BufferedImage cur = src;
                    int w = src.getWidth();
                    while (w / 2 >= px) {
                        w /= 2;
                        cur = scaleStep(cur, w);
                    }
                    cache = scaleStep(cur, px);
                    cachePx = px;
                }
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g2.drawImage(cache, x, y, size, size, null);
                g2.dispose();
            }
        };
    }

    private static java.awt.image.BufferedImage scaleStep(java.awt.image.BufferedImage in, int s) {
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(s, s, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.drawImage(in, 0, 0, s, s, null);
        g.dispose();
        return out;
    }

    public static String peso(Object o) {
        return "₱" + String.format("%,.2f", o == null ? 0 : ((Number) o).doubleValue());
    }

    public static String php(Object o) {
        return "PHP " + String.format("%,.2f", o == null ? 0 : ((Number) o).doubleValue());
    }
}
