package utangpal;

import java.util.Locale;
import java.util.function.UnaryOperator;

import javax.swing.JTextField;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;

/** Rewrites a text field into its proper format while the user types or pastes. */
class AutoFormat extends DocumentFilter {
    private final JTextField field;
    private final UnaryOperator<String> format;

    private AutoFormat(JTextField field, UnaryOperator<String> format) { this.field = field; this.format = format; }

    /** Text already in the field is left alone until the user changes it, so old records still open as saved. */
    static void on(JTextField field, UnaryOperator<String> format) {
        ((AbstractDocument) field.getDocument()).setDocumentFilter(new AutoFormat(field, format));
    }

    /** "202433424" -> "2024-33424"; anything past 4 + 5 digits is dropped. */
    static String studentNo(String s) {
        String d = s.replaceAll("[^0-9]", "");
        if (d.length() > 9) d = d.substring(0, 9);
        return d.length() <= 4 ? d : d.substring(0, 4) + "-" + d.substring(4);
    }
    /** Only the first letter, capitalized. */
    static String initial(String s) {
        String l = s.replaceAll("[^\\p{L}]", "");
        return l.isEmpty() ? "" : l.substring(0, 1).toUpperCase(Locale.ROOT);
    }
    /** Year and section from "3B" or an older "BSIT 3B"; two nulls if there is no such ending. */
    static String[] yearSection(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?<!\\d)([1-4])[ -]*([A-D])$").matcher(s.trim().toUpperCase(Locale.ROOT));
        return m.find() ? new String[]{m.group(1), m.group(2)} : new String[2];
    }
    /** Capitalizes the first letter of each word; other letters stay as typed ("McArthur"). */
    static String name(String s) {
        StringBuilder sb = new StringBuilder(s);
        for (int i = 0; i < s.length(); i++)
            if (i == 0 || s.charAt(i - 1) == ' ' || s.charAt(i - 1) == '-') sb.setCharAt(i, Character.toUpperCase(s.charAt(i)));
        return sb.toString();
    }

    @Override
    public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet a) throws BadLocationException {
        String old = fb.getDocument().getText(0, fb.getDocument().getLength());
        String before = old.substring(0, offset) + (text == null ? "" : text);
        String now = format.apply(before + old.substring(offset + length));
        fb.replace(0, old.length(), now, a);
        field.setCaretPosition(Math.min(format.apply(before).length(), now.length()));
    }
    @Override
    public void insertString(FilterBypass fb, int offset, String text, AttributeSet a) throws BadLocationException {
        replace(fb, offset, 0, text, a);
    }
    @Override
    public void remove(FilterBypass fb, int offset, int length) throws BadLocationException {
        replace(fb, offset, length, "", null);
    }
}
