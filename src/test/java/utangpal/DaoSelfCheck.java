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
        Dao.addLoan(first, 1000, due, "");
        refused(() -> Dao.addLoan(first, 1_000_000, due, ""), "loan above the available fund");
        check(audit(0).contains("NEW LOAN") && audit(0).contains("FAILED"), "refused loan is logged as failed");
        check(audit(1).contains("Loan #" + id(Dao.loans().get(0))) && audit(1).contains("SUCCESS"), "loan entry names the loan");
        Object[] loan = Dao.loans().get(0);
        check(loan[1].toString().matches("\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d"), "loan has date and time");
        Dao.addPayment(id(loan), 200, "CASH", "", true, Dao.actor, null);
        check(audit(0).contains("Loan balance: PHP 1,000.00") && audit(0).contains("Loan balance: PHP 800.00"), "payment shows the balance change");
        check(audit(0).contains("RECORD PAYMENT") && audit(0).contains(name), "payment is audited");
        refused(() -> Dao.addPayment(id(loan), 801, "CASH", "", true, Dao.actor, null), "payment above the balance");
        check(loan[11].equals("ACTIVE") && Dao.loans().get(0)[11].equals("PARTIAL"), "a partly paid loan shows as PARTIAL");
        Dao.deletePayment(id(Dao.payments().get(0)), "wrong loan");
        check(Dao.loans().get(0)[11].equals("ACTIVE"), "ACTIVE again without the payment");
        check(audit(0).contains("DELETE PAYMENT") && audit(0).contains("200.00") && audit(0).contains("wrong loan"), "payment deletion is audited");
        Dao.addToFund(fund, 1234.5);
        Dao.recordFundExpense("Event" + tag, "", 50, java.sql.Date.valueOf(LocalDate.now()), Dao.actor);
        String[] types = {"Event expense", "Funds added", "Payment deleted", "Payment", "Loan released", "Fund source added"};
        double[] amounts = {50, 1234.5, 200, 200, 1000, 5000};
        List<Object[]> log = Dao.transactions();
        for (int i = 0; i < types.length; i++)
            check(types[i].equals(log.get(i)[2]) && ((Number) log.get(i)[3]).doubleValue() == amounts[i], "transaction log: " + types[i]);
        corrections(first, third, fund, due);
        approvals(first, due, tag);
        check(!Dao.login("admin", "wrong") && audit(0).contains("Wrong password"), "failed login is audited");
        check(!Dao.login("hunter2-" + tag, "x") && audit(0).contains("(unknown account)") && !audit(0).contains("hunter2"), "unknown username is not stored");
        String[] answers = {"1", "2", "3"};
        Dao.saveRecoverySettings("admin", "admin123", "", new String[]{"a", "b", "c"}, answers);
        for (int i = 0; i < 5; i++) Dao.login("admin", "wrong");
        check(Dao.loginWithCooldown("admin", "admin123").status() == Dao.LoginStatus.LOCKED, "five wrong passwords lock the account");
        check(Dao.resetPasswordWithRecovery("admin", answers, "admin123") && Dao.login("admin", "admin123"), "recovery questions end the lockout");
        System.out.println("All checks passed.");
    }

    /** Unverified payments, and correcting loans, event expenses and fund amounts. */
    static void corrections(int first, int third, int fund, String due) {
        java.sql.Date today = java.sql.Date.valueOf(LocalDate.now());
        double free = available();
        Dao.addLoan(first, 1000, due, "");
        int loan = id(Dao.loans().get(0));
        Dao.addPayment(loan, 400, "CASH", "", false, Dao.actor, null);
        int cash = id(Dao.payments().get(0));
        check(balance(loan) == 1000 && available() == free - 1000, "unverified cash does not count");
        refused(() -> Dao.addPayment(loan, 601, "CASH", "", true, Dao.actor, null), "payment above what the unverified one leaves");
        Dao.verifyPayment(cash);
        check(balance(loan) == 600 && available() == free - 600, "verified cash counts");
        check(audit(0).contains("Verified: No; Loan balance: PHP 1,000.00") && audit(0).contains("Verified: Yes; Loan balance: PHP 600.00"), "verification is audited");
        check(Dao.transactions().get(0)[2].equals("Payment verified"), "verification is in the transaction log");
        refused(() -> Dao.verifyPayment(cash), "verifying twice");

        // Two months charged on 600: 30.00, then 31.50. At 900 they should have been 45.00 and 47.25.
        Dao.exec("UPDATE loans SET date_lent=CURDATE()-INTERVAL 70 DAY,next_interest_date=CURDATE()-INTERVAL 40 DAY WHERE id=?", loan);
        for (double[] m : new double[][]{{30, 600}, {31.5, 630}})
            check(Dao.chargeInterest(loan, java.sql.Date.valueOf(Dao.rows("SELECT next_interest_date FROM loans WHERE id=?", loan).get(0)[0].toString()), m[0], 5, m[1]), "interest");
        Dao.updateLoan(loan, first, 1300, due, "", "typed 1000");
        check(balance(loan) == 992.25 && available() == free - 900, "a new amount recalculates interest and funds");
        check(audit(0).contains("Principal: PHP 1,000.00; Loan balance: PHP 661.50") && audit(0).contains("Principal: PHP 1,300.00; Loan balance: PHP 992.25")
                && audit(0).contains("typed 1000"), "loan edit is audited");
        check(((Number) Dao.transactions().get(0)[3]).doubleValue() == 1300, "corrected amount is in the transaction log");
        Dao.updateLoan(loan, first, 1000, due, "", "back");
        check(balance(loan) == 661.5, "correcting back gives the first balance again");
        refused(() -> Dao.updateLoan(loan, first, 300, due, "", "x"), "loan below its payments");
        check(balance(loan) == 661.5, "a refused edit changes nothing");
        refused(() -> Dao.updateLoan(loan, first, 9_000_000, due, "", "x"), "loan edit above the available fund");
        refused(() -> Dao.updateLoan(loan, first, 1000, "2020-01-01", "", "x"), "due date before the date lent");
        refused(() -> Dao.updateLoan(loan, first, 1000, due, "", "x"), "edit without a change");
        Dao.updateLoan(loan, third, 1000, due, "Books", "wrong person");
        check(audit(0).contains("Borrower: Third") && audit(0).contains("Purpose: Books") && !audit(0).contains("Principal:"), "only changed fields are logged");
        refused(() -> Dao.deleteLoan(loan, "x"), "deleting a loan with payments");
        Dao.deletePayment(cash, "x");
        Dao.deleteLoan(loan, "entered twice");
        check(available() == free && audit(0).contains("DELETE LOAN") && audit(0).contains("entered twice"), "deleting a loan returns its money");

        Dao.recordFundExpense("Party", "", 100, today, Dao.actor);
        int expense = id(Dao.fundExpenses().get(0));
        double all = Dao.totalFundAvailable().doubleValue();
        Dao.updateFundExpense(expense, "Party", "", 10, today, "typed 100");
        check(Dao.totalFundAvailable().doubleValue() == all + 90 && audit(0).contains("Amount: PHP 100.00") && audit(0).contains("Amount: PHP 10.00"), "expense correction");
        refused(() -> Dao.updateFundExpense(expense, "Party", "", all + 101, today, "x"), "expense above the available funds");
        Dao.updateFundExpense(expense, "Party", "", all + 100, today, "uses every fund to the last centavo");
        check(Dao.totalFundAvailable().signum() == 0, "expense may use everything");
        Dao.deleteFundExpense(expense, "cancelled");
        check(Dao.totalFundAvailable().doubleValue() == all + 100, "deleting an expense returns its money");

        double total = ((Number) Dao.rows("SELECT total_amount FROM fund_sources WHERE id=?", fund).get(0)[0]).doubleValue();
        Dao.correctFund(fund, total - 1, "typed 1 too much");
        check(available() == free - 1 && audit(0).contains("CORRECT FUND AMOUNT"), "fund amount goes down");
        Dao.addFund("Second", "", 500);
        int second = id(Dao.funds().get(0));
        Dao.addLoan(first, available(), due, "");
        check(available() == 0, "one loan may use every fund source");
        refused(() -> Dao.addLoan(first, 0.01, due, ""), "loan above all the funds together");
        refused(() -> Dao.correctFund(fund, 1, "x"), "fund below what is already lent");
        refused(() -> Dao.deleteFund(second, "x"), "deleting a fund that is lent out");
        Dao.deleteLoan(id(Dao.loans().get(0)), "x");
        Dao.deleteFund(second, "x");
        Dao.correctFund(fund, total, "back");
    }
    /** Staff and treasurer entries wait for the admin. */
    static void approvals(int first, String due, String tag) {
        byte[] photo = {1, 2, 3};
        String staff = "vp" + tag;
        Dao.addStaff(staff, "Vice President", "password1");
        refused(() -> Dao.addStaff(staff, "Copy", "password1"), "double username");
        double free = available();
        int loansBefore = Dao.loans().size();

        check(Dao.login(staff, "password1") && !Dao.admin && !Dao.treasurer, "staff logs in");
        refused(() -> Dao.addLoan(first, 500, due, ""), "staff releasing a loan directly");
        refused(() -> Dao.submitLoan(first, 500, due, "", null), "request without a receipt");
        Dao.submitLoan(first, 500, due, "Books", photo);
        int request = id(Dao.requests().get(0));
        check(audit(0).contains("SUBMIT LOAN") && audit(0).contains("Request #" + request) && audit(0).contains(staff), "submission is audited");
        check(Dao.loans().size() == loansBefore && available() == free, "a waiting loan does not count");
        refused(() -> Dao.submitLoan(first, free - 499, due, "", photo), "waiting loans above the available fund");
        refused(() -> Dao.approveRequest(request), "staff approving");
        check(java.util.Arrays.equals(Dao.receipt(request), photo), "receipt is kept");

        check(Dao.login("treasurer", "treasurer123") && Dao.requests().stream().noneMatch(r -> id(r) == request), "staff see only their own requests");
        refused(() -> Dao.receipt(request), "opening another person's receipt");
        check(Dao.login("admin", "admin123"), "admin");
        Dao.exec("UPDATE approval_requests SET submitted_at=NOW()-INTERVAL 3 DAY WHERE id=?", request);
        Dao.approveRequest(request);
        int loan = id(Dao.loans().get(0));
        check(balance(loan) == 500 && available() == free - 500, "an approved loan counts");
        check(Dao.loan(loan)[4].toString().equals(Dao.rows("SELECT CURDATE()-INTERVAL 3 DAY").get(0)[0].toString()), "lent on the day it was submitted");
        check(audit(0).contains("APPROVE REQUEST") && audit(0).contains("Status: Approved") && audit(1).contains("NEW LOAN") && audit(1).contains("Loan #" + loan), "approval is audited");
        check(Dao.transactions().get(0)[2].equals("Loan released") && ((Number) Dao.transactions().get(0)[3]).doubleValue() == 500, "approved loan is in the transaction log");
        refused(() -> Dao.approveRequest(request), "approving twice");

        check(Dao.login("treasurer", "treasurer123"), "treasurer");
        refused(() -> Dao.addPayment(loan, 1, "CASH", "", true, Dao.actor, null), "treasurer recording a payment directly");
        int paid = Dao.submitPayment(loan, 300, "GCASH", "777", null);
        check(paid == id(Dao.requests().get(0)) && Dao.receipt(paid).length == 0, "a payment needs no photo");
        refused(() -> Dao.requestSlip(request + 1000), "receipt of a missing request");
        refused(() -> Dao.submitPayment(loan, 201, "CASH", "", null), "waiting payments above the balance");
        Dao.submitPayment(loan, 200, "CASH", "", null);
        int wrong = id(Dao.requests().get(0));
        check(balance(loan) == 500, "a waiting payment does not count");
        Dao.login("admin", "admin123");
        Dao.approveRequest(paid);
        check(balance(loan) == 200 && Dao.payments().get(0)[6].equals("treasurer") && Dao.payments().get(0)[5].equals("YES"), "an approved payment counts");
        refused(() -> Dao.rejectRequest(wrong, " "), "rejecting without a reason");
        Dao.rejectRequest(wrong, "blurred receipt");
        check(balance(loan) == 200 && audit(0).contains("REJECT REQUEST") && audit(0).contains("blurred receipt"), "a rejected payment does not count");
        refused(() -> Dao.approveRequest(wrong), "approving a rejected request");

        Dao.login(staff, "password1");
        refused(() -> Dao.submitPayment(loan, 200, "CASH", "", new java.math.BigDecimal("199.99")), "cash below the amount");
        int orphan = Dao.submitPayment(loan, 200, "CASH", "", new java.math.BigDecimal(1000));
        Dao.login("admin", "admin123");
        Dao.deletePayment(id(Dao.payments().get(0)), "x");
        Dao.deleteLoan(loan, "x");
        refused(() -> Dao.approveRequest(orphan), "payment for a deleted loan");
        ReceiptSlip slip = Dao.requestSlip(orphan);
        check(slip.cash().intValue() == 1000 && slip.amount().intValue() == 200 && slip.from().equals(Dao.rows("SELECT full_name FROM borrowers WHERE id=?", first).get(0)[0])
                && slip.purpose().equals("Loan #" + loan) && slip.note().startsWith("Waiting"), "receipt of a waiting payment");
        Dao.rejectRequest(orphan, "loan deleted");
        check(available() == free, "funds are back");
        change(first, due);
        photoFits();
    }
    /** Paying with a bigger bill: only the amount counts, and the change is on record. */
    static void change(int borrower, String due) {
        Dao.addLoan(borrower, 500, due, "");
        int loan = id(Dao.loans().get(0));
        java.math.BigDecimal bill = new java.math.BigDecimal(1000);
        refused(() -> Dao.addPayment(loan, 500, "CASH", "", true, Dao.actor, new java.math.BigDecimal(499)), "cash below the amount");
        int id = Dao.addPayment(loan, 350.5, "CASH", "", true, Dao.actor, bill);
        check(balance(loan) == 149.5 && audit(0).contains("cash received PHP 1,000.00, change PHP 649.50"), "only the amount counts");
        check(((Number) Dao.transactions().get(0)[3]).doubleValue() == 350.5, "the transaction log shows the amount, not the bill");
        ReceiptSlip slip = Dao.paymentSlip(id, bill);
        check(slip.no().equals(String.format("P-%06d", id)) && slip.amount().doubleValue() == 350.5 && slip.note().isEmpty(), "receipt of a payment");
        String[][] sums = {{"0.50", "Zero Pesos and 50/100"}, {"1.00", "One Peso"}, {"125.00", "One Hundred Twenty Five Pesos"},
            {"1000.00", "One Thousand Pesos"}, {"99013419.05", "Ninety Nine Million Thirteen Thousand Four Hundred Nineteen Pesos and 05/100"}};
        for (String[] w : sums) check(ReceiptSlip.words(new java.math.BigDecimal(w[0])).equals(w[1]), "amount in words: " + w[0]);
        try { check(new String(slip.pdf(), java.nio.charset.StandardCharsets.ISO_8859_1).startsWith("%PDF-"), "PDF receipt"); }
        catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        Dao.deletePayment(id, "x");
        Dao.deleteLoan(loan, "x");
    }
    /** A large, noisy photo still fits MySQL's packet limit. */
    static void photoFits() {
        try {
            java.awt.image.BufferedImage big = new java.awt.image.BufferedImage(3000, 2000, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.util.Random rnd = new java.util.Random(1);
            for (int x = 0; x < 3000; x++) for (int y = 0; y < 2000; y++) big.setRGB(x, y, rnd.nextInt());
            byte[] captured = Receipt.encode(big);
            check(captured.length <= Receipt.MAX_BYTES
                    && javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(captured)) != null,
                    "captured photo is compressed to a readable JPEG");
            java.io.File f = java.io.File.createTempFile("receipt", ".png");
            javax.imageio.ImageIO.write(big, "png", f);
            check(Receipt.read(f).length <= Receipt.MAX_BYTES, "photo is shrunk");
            java.nio.file.Files.writeString(f.toPath(), "not a photo");
            try { Receipt.read(f); check(false, "text accepted as a photo"); } catch (java.io.IOException expected) { }
            f.delete();
        } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
    }
    static double balance(int loan) { return ((Number) Dao.loanInfo(loan).get(0)[2]).doubleValue(); }
    static double available() { return Dao.totalFundAvailable().doubleValue(); }

    static int id(Object[] row) { return ((Number) row[0]).intValue(); }
    static String audit(int i) { List<Object[]> a = Dao.auditLog(); return java.util.Arrays.toString(a.get(i)); }
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    static void refused(Runnable r, String what) {
        try { r.run(); } catch (RuntimeException e) { return; }
        throw new AssertionError("Not refused: " + what);
    }
}
