package utangpal;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;

import javax.imageio.ImageIO;

/** Turns a receipt photo into a JPEG small enough for the database. */
class Receipt {
    static final int MAX_BYTES = 400_000;   // XAMPP's MySQL refuses statements over 1 MB
    private static final double MAX_SIDE = 1600;

    // shortcut: ignores the phone's rotation tag, so some photos show sideways; read EXIF if that becomes a nuisance
    static byte[] read(File f) throws IOException {
        BufferedImage in = ImageIO.read(f);
        if (in == null) throw new IOException("This file is not a JPG or PNG photo.");
        return encode(in);
    }

    static byte[] encode(BufferedImage in) throws IOException {
        if (in == null) throw new IOException("The camera did not return a photo.");
        double scale = Math.min(1, MAX_SIDE / Math.max(in.getWidth(), in.getHeight()));
        while (true) {
            int w = Math.max(1, (int) (in.getWidth() * scale)), h = Math.max(1, (int) (in.getHeight() * scale));
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(in, 0, 0, w, h, Color.WHITE, null);
            g.dispose();
            ByteArrayOutputStream jpg = new ByteArrayOutputStream();
            if (!ImageIO.write(out, "jpg", jpg)) throw new IOException("Could not encode the receipt photo.");
            if (jpg.size() <= MAX_BYTES) return jpg.toByteArray();
            scale *= 0.8;
        }
    }
}
