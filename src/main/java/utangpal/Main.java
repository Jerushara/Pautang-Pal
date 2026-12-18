package utangpal;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;

public class Main {
    public static void main(String[] args) {
        FlatLaf.setGlobalExtraDefaults(java.util.Collections.singletonMap("@accentColor", "#059669"));
        FlatLightLaf.setup();
        UIManager.put("Component.arc", 12);
        UIManager.put("Button.arc", 14);
        UIManager.put("TextComponent.arc", 10);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.thumbInsets", new java.awt.Insets(2, 2, 2, 2));
        UIManager.put("ScrollBar.width", 12);
        UIManager.put("ScrollBar.showButtons", false);
        UIManager.put("Table.selectionInactiveBackground", new java.awt.Color(0xECFDF5));
        UIManager.put("Table.selectionInactiveForeground", Theme.INK);
        UIManager.put("TableHeader.separatorColor", java.awt.Color.WHITE);
        UIManager.put("TableHeader.bottomSeparatorColor", Theme.LINE);
        SwingUtilities.invokeLater(() -> new LoginFrame().setVisible(true));
    }
}
