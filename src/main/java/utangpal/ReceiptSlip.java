package utangpal;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.print.Printable;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.zip.DeflaterOutputStream;

import javax.swing.Icon;

/**
 * A receipt laid out like the paper one. The screen, the printer and the PDF all use the same drawing.
 * receivedBy got the money: staff for a payment, the borrower for a loan. releasedBy = who handed out a loan, null for a payment.
 */
record ReceiptSlip(String no, String date, String from, BigDecimal amount, String purpose, String method, BigDecimal cash,
        String receivedBy, String releasedBy, String note) {
    static final int W = 420, H = 298;   // A6 landscape, in points
    private static final int LEFT = 26, RIGHT = W - 26;

    void paint(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, W, H);
        g.setColor(Color.GRAY);
        g.setStroke(new BasicStroke(0.7f));
        g.drawRect(8, 8, W - 16, H - 16);
        Icon logo = Theme.logoIcon(38);
        if (logo != null) logo.paintIcon(null, g, LEFT, 17);
        g.setColor(Color.BLACK);
        g.setFont(Theme.tracked(Theme.sans(Font.BOLD, 20), 0.3f));
        g.drawString("RECEIPT", (W - g.getFontMetrics().stringWidth("RECEIPT")) / 2, 44);

        line(g, "No.", no, LEFT, 80, 190);
        line(g, "Date", date, 220, 80, RIGHT);
        line(g, "Received from", from, LEFT, 108, RIGHT);
        line(g, "the sum of", words(amount), LEFT, 136, RIGHT);
        line(g, releasedBy == null ? "as payment for" : "for", purpose, LEFT, 164, RIGHT);
        line(g, releasedBy == null ? "paid by" : "released by", releasedBy == null ? method : releasedBy, LEFT, 192, RIGHT);
        g.setFont(Theme.sans(Font.BOLD, 20));
        g.drawString(Theme.peso(amount), LEFT, 230);
        if (cash != null) {
            g.setFont(Theme.sans(Font.PLAIN, 9));
            g.drawString("Cash received " + Theme.peso(cash) + "     Change " + Theme.peso(cash.subtract(amount)), LEFT, 248);
        }
        line(g, "", receivedBy, 270, 236, RIGHT);
        g.setFont(Theme.sans(Font.PLAIN, 9));
        g.drawString("Received by / Signature", 270, 249);
        if (!note.isEmpty()) {
            g.setColor(Theme.RED);
            g.setFont(Theme.sans(Font.BOLD, 10));
            g.drawString(note, LEFT, 275);
        }
    }

    /** A label and an underlined value; a long value is made smaller so that it fits. */
    private static void line(Graphics2D g, String label, String value, int x, int y, int right) {
        g.setFont(Theme.sans(Font.PLAIN, 11));
        g.drawString(label, x, y);
        int start = label.isEmpty() ? x : x + g.getFontMetrics().stringWidth(label) + 8;
        g.drawLine(start, y + 3, right, y + 3);
        Font f = Theme.sans(Font.BOLD, 11);
        double wide = f.getStringBounds(value, g.getFontRenderContext()).getWidth(), room = right - start - 6;
        g.setFont(wide > room ? f.deriveFont((float) (11 * room / wide)) : f);
        g.drawString(value, start + 3, y);
    }

    /** scale 1 = 72 dots per inch */
    BufferedImage image(double scale) {
        BufferedImage out = new BufferedImage((int) (W * scale), (int) (H * scale), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.scale(scale, scale);
        paint(g);
        g.dispose();
        return out;
    }

    /** One-page PDF that holds the receipt as a sharp (288 dpi) picture. */
    byte[] pdf() throws IOException {
        BufferedImage im = image(4);
        ByteArrayOutputStream pixels = new ByteArrayOutputStream();
        try (DeflaterOutputStream z = new DeflaterOutputStream(pixels)) {
            byte[] row = new byte[im.getWidth() * 3];
            for (int y = 0; y < im.getHeight(); y++) {
                for (int x = 0; x < im.getWidth(); x++) {
                    int rgb = im.getRGB(x, y);
                    row[x * 3] = (byte) (rgb >> 16);
                    row[x * 3 + 1] = (byte) (rgb >> 8);
                    row[x * 3 + 2] = (byte) rgb;
                }
                z.write(row);
            }
        }
        byte[] draw = ascii("q " + W + " 0 0 " + H + " 0 0 cm /R Do Q");
        byte[][] objects = {
            ascii("<</Type/Catalog/Pages 2 0 R>>"),
            ascii("<</Type/Pages/Kids[3 0 R]/Count 1>>"),
            ascii("<</Type/Page/Parent 2 0 R/MediaBox[0 0 " + W + " " + H + "]/Contents 4 0 R/Resources<</XObject<</R 5 0 R>>>>>>"),
            stream("", draw),
            stream("/Type/XObject/Subtype/Image/ColorSpace/DeviceRGB/BitsPerComponent 8/Filter/FlateDecode/Width "
                    + im.getWidth() + "/Height " + im.getHeight(), pixels.toByteArray())};
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(ascii("%PDF-1.4\n"));
        StringBuilder xref = new StringBuilder("xref\n0 " + (objects.length + 1) + "\n0000000000 65535 f \n");
        for (int i = 0; i < objects.length; i++) {
            xref.append(String.format("%010d 00000 n \n", out.size()));
            out.write(ascii((i + 1) + " 0 obj\n"));
            out.write(objects[i]);
            out.write(ascii("\nendobj\n"));
        }
        int start = out.size();
        out.write(ascii(xref + "trailer<</Size " + (objects.length + 1) + "/Root 1 0 R>>\nstartxref\n" + start + "\n%%EOF\n"));
        return out.toByteArray();
    }
    private static byte[] ascii(String s) { return s.getBytes(StandardCharsets.US_ASCII); }
    private static byte[] stream(String entries, byte[] data) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(ascii("<<" + entries + "/Length " + data.length + ">>stream\n"));
        out.write(data);
        out.write(ascii("\nendstream"));
        return out.toByteArray();
    }

    void save(File f) throws IOException { java.nio.file.Files.write(f.toPath(), pdf()); }

    /** Lets the user choose a printer; false if cancelled. */
    boolean print() throws PrinterException {
        PrinterJob job = PrinterJob.getPrinterJob();
        job.setJobName("Receipt " + no);
        job.setPrintable((g, page, i) -> {
            if (i > 0) return Printable.NO_SUCH_PAGE;
            Graphics2D g2 = (Graphics2D) g;
            g2.translate(page.getImageableX(), page.getImageableY());
            double fit = Math.min(1, Math.min(page.getImageableWidth() / W, page.getImageableHeight() / H));
            g2.scale(fit, fit);
            paint(g2);
            return Printable.PAGE_EXISTS;
        });
        if (!job.printDialog()) return false;
        job.print();
        return true;
    }

    private static final String[] ONES = {"", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten", "Eleven", "Twelve",
        "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen"},
            TENS = {"", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"};

    /** 1250.50 = One Thousand Two Hundred Fifty Pesos and 50/100 */
    static String words(BigDecimal amount) {
        int pesos = amount.intValue(), cents = (int) (amount.movePointRight(2).longValue() % 100);   // amounts are DECIMAL(10,2)
        return (pesos == 0 ? "Zero" : spell(pesos)) + (pesos == 1 ? " Peso" : " Pesos") + (cents == 0 ? "" : String.format(" and %02d/100", cents));
    }
    private static String spell(int n) {
        String s = n >= 1_000_000 ? spell(n / 1_000_000) + " Million " + spell(n % 1_000_000)
                : n >= 1000 ? spell(n / 1000) + " Thousand " + spell(n % 1000)
                : n >= 100 ? ONES[n / 100] + " Hundred " + spell(n % 100)
                : n >= 20 ? TENS[n / 10] + " " + ONES[n % 10] : ONES[n];
        return s.trim();
    }
}
