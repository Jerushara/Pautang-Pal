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

        same("3B", String.join("", AutoFormat.yearSection("BSIT 3B")));
        same("4A", String.join("", AutoFormat.yearSection("4a")));
        if (AutoFormat.yearSection("BSIT")[0] != null || AutoFormat.yearSection("")[0] != null) throw new AssertionError("no year and section to find");

        DataPage page = new DataPage("Sort", new String[]{"ID", "Amount"}, () -> java.util.List.of(new Object[]{1, new java.math.BigDecimal("1000.00")},
                new Object[]{2, new java.math.BigDecimal("50.00")}, new Object[]{3, null}, new Object[]{4, new java.math.BigDecimal("200.00")}));
        page.t.getRowSorter().toggleSortOrder(1);
        same("null 50.00 200.00 1000.00", page.t.getValueAt(0, 0) + " " + page.t.getValueAt(1, 0) + " " + page.t.getValueAt(2, 0) + " " + page.t.getValueAt(3, 0));
        System.out.println("All checks passed.");
    }

    static void type(JTextField f, String s) { for (char c : s.toCharArray()) f.replaceSelection(String.valueOf(c)); }
    static void same(String want, String got) { if (!want.equals(got)) throw new AssertionError("Wanted " + want + ", got " + got); }
}
