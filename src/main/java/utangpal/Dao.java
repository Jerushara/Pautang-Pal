package utangpal;

import java.sql.*;
import java.util.*;

public class Dao {
    /** Fixed monthly interest rate (%) for every loan. */
    public static final double MONTHLY_RATE = 5.0;

    public static List<Object[]> rows(String sql, Object... a) {
        try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < a.length; i++) ps.setObject(i + 1, a[i]);
            try (ResultSet rs = ps.executeQuery()) {
                int n = rs.getMetaData().getColumnCount();
                List<Object[]> out = new ArrayList<>();
                while (rs.next()) {
                    Object[] r = new Object[n];
                    for (int i = 0; i < n; i++) r[i] = rs.getObject(i + 1);
                    out.add(r);
                }
                return out;
            }
        } catch (SQLException e) { throw new RuntimeException(e.getMessage(), e); }
    }

    static int exec(String sql, Object... a) {
        try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < a.length; i++) ps.setObject(i + 1, a[i]);
            return ps.executeUpdate();
        } catch (SQLException e) { throw new RuntimeException(e.getMessage(), e); }
    }

    private static String hash(String p) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(p.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new RuntimeException(e); }
    }
    public static boolean login(String u, String p) {
        return !rows("SELECT id FROM users WHERE username=? AND password_hash=?", u, hash(p)).isEmpty();
    }
    /** Returns false if the old password is wrong. */
    public static boolean changePassword(String u, String oldPass, String newPass) {
        return exec("UPDATE users SET password_hash=? WHERE username=? AND password_hash=?", hash(newPass), u, hash(oldPass)) == 1;
    }

    // ---- borrowers ----
    public static List<Object[]> borrowers() {
        return rows("SELECT id,student_no,full_name,course_year,email FROM borrowers ORDER BY full_name");
    }
    public static void addBorrower(String no, String name, String ys, String email) {
        exec("INSERT INTO borrowers(student_no,full_name,course_year,email) VALUES(?,?,?,?)", no, name, ys, email);
    }
    public static void updateBorrower(int id, String no, String name, String ys, String email) {
        exec("UPDATE borrowers SET student_no=?,full_name=?,course_year=?,email=? WHERE id=?", no, name, ys, email, id);
    }
    public static boolean hasLoans(int borrowerId) {
        return !rows("SELECT id FROM loans WHERE borrower_id=? LIMIT 1", borrowerId).isEmpty();
    }
    public static void deleteBorrower(int id) {
        exec("DELETE FROM borrowers WHERE id=? AND NOT EXISTS (SELECT 1 FROM loans WHERE borrower_id=?)", id, id);
    }

    // ---- fund sources ----
    /** id, name, description, total fund, lent out, collected, available */
    public static List<Object[]> funds() {
        return rows("SELECT id,name,description,total_amount,lent,collected,(total_amount-lent+collected) AS available FROM (" +
                "SELECT f.id,f.name,f.description,f.total_amount," +
                "IFNULL((SELECT SUM(l.amount) FROM loans l WHERE l.fund_id=f.id),0) AS lent," +
                "IFNULL((SELECT SUM(p.amount) FROM payments p JOIN loans l ON l.id=p.loan_id WHERE l.fund_id=f.id),0) AS collected " +
                "FROM fund_sources f) t ORDER BY name");
    }
    public static double fundAvailable(int id) {
        for (Object[] r : funds()) if (((Number) r[0]).intValue() == id) return ((Number) r[6]).doubleValue();
        return 0;
    }
    public static void addFund(String name, String desc, double amount) {
        exec("INSERT INTO fund_sources(name,description,total_amount) VALUES(?,?,?)", name, desc, amount);
    }
    public static void addToFund(int id, double amount) { exec("UPDATE fund_sources SET total_amount=total_amount+? WHERE id=?", amount, id); }
    public static void deleteFund(int id) { exec("DELETE FROM fund_sources WHERE id=?", id); }

    // ---- loans ----
    public static List<Object[]> loans() {
        return rows("SELECT id,full_name,fund_name,principal,interest,total,paid,balance,due_date,next_interest_date,status FROM v_loans ORDER BY due_date");
    }
    public static List<Object[]> loansFor(int borrowerId) {
        return rows("SELECT id,full_name,fund_name,principal,interest,total,paid,balance,due_date,next_interest_date,status FROM v_loans WHERE borrower_id=? ORDER BY due_date", borrowerId);
    }
    public static void addLoan(int borrowerId, int fundId, double amount, String due, String purpose) {
        exec("INSERT INTO loans(borrower_id,fund_id,amount,monthly_rate,date_lent,due_date,next_interest_date,purpose) " +
             "VALUES(?,?,?,?,CURDATE(),?,DATE_ADD(CURDATE(),INTERVAL 1 MONTH),?)",
             borrowerId, fundId, amount, MONTHLY_RATE, java.sql.Date.valueOf(due), purpose);
    }
    /** name, email, balance, due_date, status */
    public static List<Object[]> loanInfo(int id) {
        return rows("SELECT full_name,email,balance,due_date,status FROM v_loans WHERE id=?", id);
    }
    /** Loans due within N days (or overdue): not yet reminded today and fewer than 3 failed tries today */
    public static List<Object[]> remindable(int days) {
        return rows("SELECT id FROM v_loans WHERE balance>0 AND due_date<=DATE_ADD(CURDATE(),INTERVAL ? DAY) " +
                    "AND id NOT IN (SELECT loan_id FROM notifications WHERE type='DUE_REMINDER' AND status='SENT' AND DATE(sent_at)=CURDATE()) " +
                    "AND (SELECT COUNT(*) FROM notifications f WHERE f.loan_id=v_loans.id AND f.type='DUE_REMINDER' AND f.status='FAILED' AND DATE(f.sent_at)=CURDATE())<3", days);
    }

    /** id, borrower, balance, due, days left: unpaid loans nga due karon hangtod N ka adlaw */
    public static List<Object[]> dueSoon(int days) {
        return rows("SELECT id,full_name,balance,due_date,DATEDIFF(due_date,CURDATE()) FROM v_loans " +
                    "WHERE balance>0 AND due_date>=CURDATE() AND due_date<=DATE_ADD(CURDATE(),INTERVAL ? DAY) ORDER BY due_date", days);
    }

    // ---- interest ----
    public static List<Object[]> dueInterest() {
        return rows("SELECT id FROM v_loans WHERE balance>0 AND next_interest_date<=CURDATE()");
    }
    /**
     * Moves next_interest_date forward and records the charge in ONE transaction, so a month is never lost.
     * Returns false if another PC already applied it (prevents double interest on LAN).
     */
    public static boolean chargeInterest(int loanId, java.sql.Date expected, double amount, double rate, double before) {
        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try (PreparedStatement up = c.prepareStatement(
                         "UPDATE loans SET next_interest_date=DATE_ADD(next_interest_date,INTERVAL 1 MONTH) WHERE id=? AND next_interest_date=?");
                 PreparedStatement in = c.prepareStatement(
                         "INSERT INTO interest_charges(loan_id,amount,rate,balance_before,applied_on) VALUES(?,?,?,?,?)")) {
                up.setInt(1, loanId);
                up.setDate(2, expected);
                if (up.executeUpdate() != 1) { c.rollback(); return false; }
                in.setInt(1, loanId);
                in.setDouble(2, amount);
                in.setDouble(3, rate);
                in.setDouble(4, before);
                in.setDate(5, expected);
                in.executeUpdate();
                c.commit();
                return true;
            } catch (SQLException e) { c.rollback(); throw e; }
        } catch (SQLException e) { throw new RuntimeException(e.getMessage(), e); }
    }
    public static List<Object[]> interestLog() {
        return rows("SELECT c.id,b.full_name,c.applied_on,c.balance_before,c.rate,c.amount FROM interest_charges c " +
                    "JOIN loans l ON l.id=c.loan_id JOIN borrowers b ON b.id=l.borrower_id ORDER BY c.id DESC");
    }

    // ---- payments ----
    public static List<Object[]> payments() {
        return rows("SELECT p.id,b.full_name,p.amount,p.method,p.reference,IF(p.verified,'YES','NO'),p.recorded_by,p.paid_at FROM payments p " +
                    "JOIN loans l ON l.id=p.loan_id JOIN borrowers b ON b.id=l.borrower_id ORDER BY p.id DESC");
    }
    public static void addPayment(int loanId, double amt, String method, String ref, boolean verified, String by) {
        exec("INSERT INTO payments(loan_id,amount,method,reference,verified,recorded_by) VALUES(?,?,?,?,?,?)", loanId, amt, method, ref, verified, by);
    }
    public static void deletePayment(int id) { exec("DELETE FROM payments WHERE id=?", id); }

    // ---- notifications / stats ----
    public static void logNotif(int loanId, String type, String channel, String status) {
        exec("INSERT INTO notifications(loan_id,type,channel,status) VALUES(?,?,?,?)", loanId, type, channel, status);
    }
    public static List<Object[]> notifications() {
        return rows("SELECT n.id,b.full_name,n.type,n.channel,n.status,n.sent_at FROM notifications n " +
                    "JOIN loans l ON l.id=n.loan_id JOIN borrowers b ON b.id=l.borrower_id ORDER BY n.id DESC LIMIT 300");
    }
    /** total fund, lent out, collected, outstanding, overdue */
    public static Object[] stats() {
        return rows("SELECT (SELECT IFNULL(SUM(total_amount),0) FROM fund_sources)," +
                    "(SELECT IFNULL(SUM(amount),0) FROM loans)," +
                    "(SELECT IFNULL(SUM(amount),0) FROM payments)," +
                    "IFNULL(SUM(CASE WHEN balance>0 THEN balance ELSE 0 END),0)," +
                    "IFNULL(SUM(CASE WHEN status='OVERDUE' THEN balance ELSE 0 END),0) FROM v_loans").get(0);
    }
}
