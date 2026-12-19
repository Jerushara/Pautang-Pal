package utangpal;

import java.util.List;

public class Reminder {
    private static final String SENT = "Gmail OK";
    
    /** "Reyes, Angela M." -> "Angela M. Reyes" (old names without a comma stay as they are) */
static String nice(Object n) {
    String s = String.valueOf(n);
    int c = s.indexOf(',');
    return c < 0 ? s : s.substring(c + 1).trim() + " " + s.substring(0, c).trim();
}

    /** Reminder for every loan due within remind.days (or overdue). Once per day. */
    public static int runAll() {
        int days = (int) Config.num("remind.days", 3), n = 0;
        for (Object[] r : Dao.remindable(days)) {
            if (notifyLoan(((Number) r[0]).intValue(), "DUE_REMINDER").endsWith(SENT)) n++;   // only successful sends are counted
        }
        return n;
    }

    /** Reminder text; null if the loan is missing or fully paid. Used by Notify and Copy Message. */
    public static String draft(int loanId) {
        List<Object[]> li = Dao.loanInfo(loanId);
        if (li.isEmpty()) return null;
        Object[] r = li.get(0);
        if (((Number) r[2]).doubleValue() <= 0) return null;
        String when = "OVERDUE".equals(r[4]) ? "is now overdue (due date: " + r[3] + ")" : "is due on " + r[3];
        return "Dear " + r[0] + ",\n\n"
                + "This is a reminder from PautangPal (JPCS-OCC) that your outstanding loan balance of "
                + Theme.php(r[2]) + " " + when + ".\n\n"
                + "Please settle your payment with a JPCS-OCC officer. Thank you.\n\n"
                + "Regards,\nPautangPal - JPCS-OCC";
    }

    public static String notifyLoan(int loanId, String type) {
        List<Object[]> li = Dao.loanInfo(loanId);
        if (li.isEmpty()) return "Loan not found.";
        Object[] r = li.get(0);
        String msg = draft(loanId);
        if (msg == null) return r[0] + ": loan is fully paid.";
        return send(loanId, type, (String) r[0], (String) r[1], "PautangPal - Payment Reminder", msg);
    }

    public static void interestApplied(int loanId, double amount, int months, double rate) {
        List<Object[]> li = Dao.loanInfo(loanId);
        if (li.isEmpty()) return;
        Object[] r = li.get(0);
        String pct = rate == Math.rint(rate) ? String.valueOf((int) rate) : String.valueOf(rate);
        String msg = "Dear " + r[0] + ",\n\n"
                + "A " + pct + "% monthly interest charge of " + Theme.php(amount)
                + (months > 1 ? " (covering " + months + " months)" : "")
                + " has been applied to your loan with JPCS-OCC. Your new balance is " + Theme.php(r[2]) + ".\n\n"
                + "Please settle your payment as soon as possible to avoid further interest.\n\n"
                + "Regards,\nPautangPal - JPCS-OCC";
        send(loanId, "INTEREST", (String) r[0], (String) r[1], "PautangPal - Interest Applied", msg);
    }

    private static String send(int loanId, String type, String name, String email, String subject, String msg) {
        if (email == null || email.isBlank()) return name + ": no email address on file.";
        try {
            Notifier.email(email, subject, msg);
            Dao.logNotif(loanId, type, "EMAIL", "SENT");
            return name + ": " + SENT;
        } catch (Exception e) {
            Dao.logNotif(loanId, type, "EMAIL", "FAILED");
            return name + ": Gmail FAILED (" + e.getMessage() + ")";
        }
    }
}
