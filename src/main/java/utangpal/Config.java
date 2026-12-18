package utangpal;

import java.io.FileInputStream;
import java.util.Properties;

public class Config {
    private static final Properties P = new Properties();
    static {
        try (FileInputStream f = new FileInputStream("config.properties")) { P.load(f); }
        catch (Exception e) { System.err.println("config.properties not found: " + e.getMessage()); }
    }
    public static String get(String key) { return P.getProperty(key, "").trim(); }
    public static double num(String key, double def) {
        try { return Double.parseDouble(get(key)); } catch (Exception e) { return def; }
    }
}
