package utangpal;

import javax.swing.JTextField;

/** Checks the borrower form's typing rules. Needs no database. */
public class AutoFormatCheck {
    public static void main(String[] args) throws Exception {
        JTextField no = new JTextField("21-007");
        AutoFormat.on(no, AutoFormat::studentNo);
        same("21-007", no.getText());                       // an old ID stays as saved until edited
        no.setText("");
        type(no, "2024-33424999abc");
        same("2024-33424", no.getText());
        no.getDocument().remove(9, 1);
        same("2024-3342", no.getText());
        no.setCaretPosition(0);
        no.getDocument().remove(0, 1);
        same("0243-342", no.getText());
        no.getDocument().insertString(0, "2", null);        // editing in the middle keeps the caret there
        same("2024-3342", no.getText());
        same("1", "" + no.getCaretPosition());

        JTextField mi = new JTextField();
        AutoFormat.on(mi, AutoFormat::initial);
        type(mi, "1ab.");
        same("A", mi.getText());

        JTextField name = new JTextField();
        AutoFormat.on(name, AutoFormat::name);
        type(name, "dela cruz-ñino McArthur");
        same("Dela Cruz-Ñino McArthur", name.getText());
        System.out.println("All checks passed.");
    }

    static void type(JTextField f, String s) { for (char c : s.toCharArray()) f.replaceSelection(String.valueOf(c)); }
    static void same(String want, String got) { if (!want.equals(got)) throw new AssertionError("Wanted " + want + ", got " + got); }
}
