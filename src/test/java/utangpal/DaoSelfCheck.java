package utangpal;

import java.time.LocalDate;
import java.util.List;

/**
 * Checks the treasurer login, duplicate rule, ordering and audit log against a throwaway database.
 * Writes records, so it only runs when db.url in config.properties names a database containing "test".
 */
public class DaoSelfCheck {
    public static void main(String[] args) {
        if (!Config.get("db.url").contains("test")) throw new IllegalStateException("Point db.url at a test database first.");

        check(Dao.loginWithCooldown("TREASURER", "treasurer123").status() == Dao.LoginStatus.SUCCESS, "treasurer logs in");
        check(Dao.treasurer && Dao.actor.equals("treasurer"), "treasurer role and stored username");
        Dao.addFund("Fees", "", 5000);
        check(Dao.login("admin", "admin123") && !Dao.treasurer, "existing account stays an officer");

        String tag = Long.toString(System.nanoTime(), 36);
        String no = "2021-" + tag, name = "Check" + tag + ", Ana M.";
        Dao.addBorrower(no, name, "3B", "");
        Dao.addBorrower("", "Other" + tag + ", Ben", "1A", "");
        Dao.addBorrower("", "Third" + tag + ", Cy", "1A", "");   // a blank ID is not a double
        int third = id(Dao.borrowers().get(0)), first = id(Dao.borrowers().get(2));
        check(third > first, "newest borrower first");
        refused(() -> Dao.addBorrower("", name.toUpperCase().replace(" ", "  "), "1A", ""), "double name");
        refused(() -> Dao.addBorrower(no.replace("-", " "), "New" + tag + ", Di", "1A", ""), "double ID");
        refused(() -> Dao.updateBorrower(third, no, "Third" + tag + ", Cy", "1A", "", "typo"), "double ID on edit");
        check(audit(0).contains("FAILED") && audit(0).contains("Borrower #" + third) && audit(0).contains("typo"), "refused edit is logged as failed");
        Dao.updateBorrower(first, no, name, "4A", "a@b.co", "new email");     // keeping your own name and ID is fine
        Object[] edit = Dao.auditLog().get(0);
        check(edit[8].equals("Yr & Section: 3B; Email: none") && edit[9].equals("Yr & Section: 4A; Email: a@b.co"), "old and new values, changed fields only");
        check(edit[3].toString().matches("admin \\(ID \\d+\\)") && edit[4].equals("OFFICER") && edit[5].equals("EDIT BORROWER")
                && edit[6].equals("Borrower #" + first) && edit[7].equals("SUCCESS") && edit[10].equals("new email"), "who, action, record, result, reason");
        check(edit[2].toString().matches(".* [+-]\\d\\d:\\d\\d") && !edit[12].equals("") && !edit[13].equals(""), "time zone, IP address and device");

        int fund = id(Dao.funds().get(0));
        String due = LocalDate.now().plusDays(30).toString();
        Dao.addLoan(first, fund, 1000, due, "");
        refused(() -> Dao.addLoan(first, fund, 1_000_000, due, ""), "loan above the available fund");
        check(audit(0).contains("NEW LOAN") && audit(0).contains("FAILED"), "refused loan is logged as failed");
        check(audit(1).contains("Loan #" + id(Dao.loans().get(0))) && audit(1).contains("SUCCESS"), "loan entry names the loan");
        Object[] loan = Dao.loans().get(0);
        check(loan[1].toString().matches("\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d"), "loan has date and time");
        Dao.addPayment(id(loan), 200, "CASH", "", true, Dao.actor);
        check(audit(0).contains("Loan balance: PHP 1,000.00") && audit(0).contains("Loan balance: PHP 800.00"), "payment shows the balance change");
        check(audit(0).contains("RECORD PAYMENT") && audit(0).contains(name), "payment is audited");
        refused(() -> Dao.addPayment(id(loan), 801, "CASH", "", true, Dao.actor), "payment above the balance");
        Dao.deletePayment(id(Dao.payments().get(0)), "wrong loan");
        check(audit(0).contains("DELETE PAYMENT") && audit(0).contains("200.00") && audit(0).contains("wrong loan"), "payment deletion is audited");
        Dao.addToFund(fund, 1234.5);
        Dao.recordFundExpense("Event" + tag, "", 50, java.sql.Date.valueOf(LocalDate.now()), Dao.actor);
        String[] types = {"Event expense", "Funds added", "Payment deleted", "Payment", "Loan released", "Fund source added"};
        double[] amounts = {50, 1234.5, 200, 200, 1000, 5000};
        List<Object[]> log = Dao.transactions();
        for (int i = 0; i < types.length; i++)
            check(types[i].equals(log.get(i)[2]) && ((Number) log.get(i)[3]).doubleValue() == amounts[i], "transaction log: " + types[i]);
        check(!Dao.login("admin", "wrong") && audit(0).contains("Wrong password"), "failed login is audited");
        check(!Dao.login("hunter2-" + tag, "x") && audit(0).contains("(unknown account)") && !audit(0).contains("hunter2"), "unknown username is not stored");
        System.out.println("All checks passed.");
    }

    static int id(Object[] row) { return ((Number) row[0]).intValue(); }
    static String audit(int i) { List<Object[]> a = Dao.auditLog(); return java.util.Arrays.toString(a.get(i)); }
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    static void refused(Runnable r, String what) {
        try { r.run(); } catch (RuntimeException e) { return; }
        throw new AssertionError("Not refused: " + what);
    }
}
